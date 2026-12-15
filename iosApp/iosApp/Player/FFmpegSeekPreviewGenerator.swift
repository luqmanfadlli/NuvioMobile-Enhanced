import ComposeApp
import CoreGraphics
import Foundation
import Libavcodec
import Libavformat
import Libavutil
import Libswscale
import UIKit

// MARK: - Seek-bar preview frames (FFmpeg)

final class FFmpegSeekPreviewGenerator: NSObject, NuvioSeekPreviewGenerator {
    private let url: String
    private let headers: [String: String]
    private let abortFlag = SeekPreviewAbortFlag()
    private let lock = NSLock()

    private var formatContext: UnsafeMutablePointer<AVFormatContext>?
    private var codecContext: UnsafeMutablePointer<AVCodecContext>?
    private var videoStreamIndex: Int32 = -1
    private var didAttemptOpen = false
    private var openErrorMessage: String?
    private var lastErrorMessage: String?

    private static let maxVideoPacketsPerFrame = 120
    private static let packetsBeforeIgnoringKeyFlag = 8
    private static let ioTimeoutMicroseconds = "10000000"
    private static let swsBilinear: Int32 = 2
    private static let swsColorspaceItu709: Int32 = 1
    private static let swsColorspaceItu601: Int32 = 5
    private static let swsColorspaceBt2020: Int32 = 9
    private var videoDescription: String?
    /// "video chip" when frames come out of VideoToolbox, "software" otherwise (set on the first picture).
    private var decoderKind: String?
    private var hardwareDecoderTried = false
    private var usingHardware = false
    private var hardwareStartError: String?
    private var hdrLogged = false
    private static let noPtsValue = Int64.min

    init(url: String, headers: [String: String]) {
        self.url = url
        self.headers = headers
        super.init()
    }

    deinit {
        releaseResources()
    }

    func frameJpeg(positionMs: Int64, maxWidth: Int32) -> Data? {
        lock.lock()
        defer { lock.unlock() }
        lastErrorMessage = nil
        lastTimingNote = nil
        guard !abortFlag.isSet else {
            lastErrorMessage = "cancelled"
            return nil
        }
        let callStart = Date()
        let opensNow = formatContext == nil
        guard openIfNeeded(), let formatContext, let codecContext else {
            lastErrorMessage = openErrorMessage ?? "stream could not be opened"
            return nil
        }
        let afterOpen = Date()
        let bytesBefore = formatContext.pointee.pb?.pointee.bytes_read ?? 0
        let result = makeJpeg(
            formatContext: formatContext,
            codecContext: codecContext,
            positionMs: positionMs,
            maxWidth: maxWidth
        )
        // Per-picture timings for the debug log (connect only when it happened in this call).
        let bytesAfter = self.formatContext?.pointee.pb?.pointee.bytes_read ?? bytesBefore
        var parts: [String] = []
        if opensNow { parts.append("connect \(Self.ms(callStart, afterOpen)) ms") }
        parts.append(contentsOf: stepTimings)
        parts.append("\(max(0, bytesAfter - bytesBefore) / 1024) KB downloaded")
        parts.append(usingDirectLink ? "direct link" : "normal link")
        lastTimingNote = parts.joined(separator: ", ")
        stepTimings = []
        // A direct link can expire (signed CDN address); forget it so the next picture
        // reopens and looks it up again instead of failing over and over.
        if result == nil, usingDirectLink, let error = lastErrorMessage,
           error.contains("403") || error.contains("404") || error.contains("410") {
            InAppLogBridge.shared.warn(
                tag: "Player/SeekPreview/Link",
                message: "direct link stopped working (\(error)); will look it up again"
            )
            SeekPreviewLinkResolver.shared.forget(url)
            releaseResources()
            didAttemptOpen = false
        }
        return result
    }

    private var stepTimings: [String] = []
    private var lastTimingNote: String?
    /// The address actually opened (the direct server one when the link redirects there).
    private var inputURL: String?
    private var usingDirectLink = false
    /// At most this much per request (instead of "the rest of the file").
    private static let requestSizeBytes = "1048576"

    private static func ms(_ from: Date, _ to: Date) -> Int {
        Int((to.timeIntervalSince(from) * 1000).rounded())
    }

    func lastTimings() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return lastTimingNote
    }

    private func makeJpeg(
        formatContext: UnsafeMutablePointer<AVFormatContext>,
        codecContext: UnsafeMutablePointer<AVCodecContext>,
        positionMs: Int64,
        maxWidth: Int32
    ) -> Data? {
        let decodeStart = Date()
        var decoded = decodeKeyframe(
            formatContext: formatContext,
            codecContext: codecContext,
            positionMs: max(0, positionMs)
        )
        // If the video chip can't decode this file, switch this picture-maker to software once.
        if decoded == nil, decoderKind == nil, usingHardware, !abortFlag.isSet {
            let reason = lastErrorMessage ?? "no frame"
            if openDecoder(hardware: false), let softwareContext = self.codecContext {
                decoderKind = "software (video chip failed: \(reason))"
                decoded = decodeKeyframe(
                    formatContext: formatContext,
                    codecContext: softwareContext,
                    positionMs: max(0, positionMs)
                )
            }
        }
        let afterDecode = Date()
        stepTimings.append("jump+read+decode \(Self.ms(decodeStart, afterDecode)) ms")
        guard let decodedFrame = decoded else { return nil }
        // Video-chip frames live in GPU memory; copy them out (small) before shrinking.
        guard let frame = softwareCopy(of: decodedFrame) else {
            var failed: UnsafeMutablePointer<AVFrame>? = decodedFrame
            av_frame_free(&failed)
            lastErrorMessage = lastErrorMessage ?? "video chip frame could not be copied"
            return nil
        }
        let afterCopy = Date()
        if usingHardware { stepTimings.append("copy \(Self.ms(afterDecode, afterCopy)) ms") }
        var framePointer: UnsafeMutablePointer<AVFrame>? = frame
        defer { av_frame_free(&framePointer) }
        let encoded = autoreleasepool { jpegData(from: frame, maxWidth: max(16, Int(maxWidth))) }
        stepTimings.append("shrink+jpeg \(Self.ms(afterCopy, Date())) ms")
        guard let data = encoded else {
            lastErrorMessage = lastErrorMessage ?? "frame conversion failed"
            return nil
        }
        return data
    }

    func describe() -> String? {
        lock.lock()
        defer { lock.unlock() }
        guard let videoDescription else { return nil }
        return videoDescription + "; decoding on " + (decoderKind ?? "unknown")
    }

    func lastError() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return lastErrorMessage
    }

    func cancel() {
        abortFlag.set()
    }

    func close() {
        abortFlag.set()
        lock.lock()
        defer { lock.unlock() }
        releaseResources()
    }

    // MARK: Opening

    private func openIfNeeded() -> Bool {
        if formatContext != nil, codecContext != nil { return true }
        if didAttemptOpen { return false }
        didAttemptOpen = true

        // FFmpeg goes back to the original addon link on every jump and gets
        // forwarded again. Ask once where the file lives and open that directly.
        let direct = SeekPreviewLinkResolver.shared.directURL(for: url, headers: headers)
        inputURL = direct ?? url
        usingDirectLink = direct != nil

        var openResult: Int32 = 0
        var openedContext = openInput(format: nil, result: &openResult)
        if openedContext == nil, usingDirectLink, !abortFlag.isSet {
            InAppLogBridge.shared.warn(
                tag: "Player/SeekPreview/Link",
                message: "direct link didn't open (\(Self.describe(openResult))); using the normal link"
            )
            SeekPreviewLinkResolver.shared.forget(url)
            inputURL = url
            usingDirectLink = false
            openedContext = openInput(format: nil, result: &openResult)
        }
        if openedContext == nil, !abortFlag.isSet, let hls = av_find_input_format("hls") {
            openedContext = openInput(format: hls, result: &openResult)
        }
        guard let context = openedContext else {
            openErrorMessage = "open failed: \(Self.describe(openResult))"
            return false
        }
        var contextPointer: UnsafeMutablePointer<AVFormatContext>? = context

        var streamIndex = av_find_best_stream(context, AVMEDIA_TYPE_VIDEO, -1, -1, nil, 0)
        if streamIndex < 0 || !hasDecodableParameters(context, streamIndex) {
            _ = avformat_find_stream_info(context, nil)
            streamIndex = av_find_best_stream(context, AVMEDIA_TYPE_VIDEO, -1, -1, nil, 0)
        }
        guard streamIndex >= 0, let stream = context.pointee.streams[Int(streamIndex)],
              let parameters = stream.pointee.codecpar else {
            openErrorMessage = "no decodable video stream"
            contextPointer = context
            avformat_close_input(&contextPointer)
            return false
        }

        for index in 0..<Int(context.pointee.nb_streams) where index != Int(streamIndex) {
            context.pointee.streams[index]?.pointee.discard = AVDISCARD_ALL
        }

        formatContext = context
        videoStreamIndex = streamIndex
        // Decode on the phone's video chip (VideoToolbox) — far less heat than the main
        // processor, especially for 4K HEVC. Falls back to software if that can't be set up.
        guard openDecoder(hardware: true) || openDecoder(hardware: false) else {
            formatContext = nil
            videoStreamIndex = -1
            contextPointer = context
            avformat_close_input(&contextPointer)
            return false
        }
        let codecName = String(cString: avcodec_get_name(parameters.pointee.codec_id))
        let transfer = parameters.pointee.color_trc
        let hdr = transfer == AVCOL_TRC_SMPTE2084 ? "HDR10/PQ (tone-mapped)"
            : transfer == AVCOL_TRC_ARIB_STD_B67 ? "HLG (tone-mapped)" : "SDR"
        let dolbyVision = parameters.pointee.codec_tag == Self.fourCC("dvh1") || parameters.pointee.codec_tag == Self.fourCC("dvhe")
        videoDescription = "\(parameters.pointee.width)x\(parameters.pointee.height) \(codecName), \(hdr)" +
            (dolbyVision ? ", Dolby Vision (colours may be a little off)" : "") +
            ", colour space \(parameters.pointee.color_space.rawValue)"
        return true
    }

    /// (re)creates the video decoder, on the video chip when [hardware] is true.
    private func openDecoder(hardware: Bool) -> Bool {
        if codecContext != nil {
            avcodec_free_context(&codecContext)
            codecContext = nil
        }
        guard let context = formatContext,
              let parameters = context.pointee.streams[Int(videoStreamIndex)]?.pointee.codecpar,
              let decoder = avcodec_find_decoder(parameters.pointee.codec_id),
              let decoderContext = avcodec_alloc_context3(decoder) else {
            openErrorMessage = "no decodable video stream"
            return false
        }
        var decoderPointer: UnsafeMutablePointer<AVCodecContext>? = decoderContext
        guard avcodec_parameters_to_context(decoderContext, parameters) >= 0 else {
            openErrorMessage = "decoder parameters rejected"
            avcodec_free_context(&decoderPointer)
            return false
        }
        if hardware {
            hardwareDecoderTried = true
            var device: UnsafeMutablePointer<AVBufferRef>?
            let created = av_hwdevice_ctx_create(&device, AV_HWDEVICE_TYPE_VIDEOTOOLBOX, nil, nil, 0)
            guard created >= 0, device != nil else {
                openErrorMessage = "video chip not available: \(Self.describe(created))"
                hardwareStartError = openErrorMessage
                avcodec_free_context(&decoderPointer)
                return false
            }
            decoderContext.pointee.hw_device_ctx = av_buffer_ref(device)
            av_buffer_unref(&device)
            decoderContext.pointee.thread_count = 1
        } else {
            decoderContext.pointee.thread_count = 2
            decoderContext.pointee.thread_type = FF_THREAD_SLICE
        }
        let codecOpenResult = avcodec_open2(decoderContext, decoder, nil)
        guard codecOpenResult >= 0 else {
            openErrorMessage = "decoder could not be opened: \(Self.describe(codecOpenResult))"
            avcodec_free_context(&decoderPointer)
            return false
        }
        codecContext = decoderContext
        usingHardware = hardware
        return true
    }

    /// A CPU-memory copy of [frame] when it came from the video chip (the original is freed),
    /// otherwise [frame] itself. Also records which decoder produced the first picture.
    private func softwareCopy(of frame: UnsafeMutablePointer<AVFrame>) -> UnsafeMutablePointer<AVFrame>? {
        let isHardware = frame.pointee.format == AV_PIX_FMT_VIDEOTOOLBOX.rawValue
        if decoderKind == nil {
            if isHardware {
                decoderKind = "video chip"
            } else if usingHardware {
                decoderKind = "software (video chip passed it back)"
            } else if let hardwareStartError {
                decoderKind = "software (\(hardwareStartError))"
            } else {
                decoderKind = "software"
            }
        }
        guard isHardware else { return frame }
        guard let copy = av_frame_alloc() else { return nil }
        var copyPointer: UnsafeMutablePointer<AVFrame>? = copy
        let result = av_hwframe_transfer_data(copy, frame, 0)
        guard result >= 0 else {
            lastErrorMessage = "video chip copy failed: \(Self.describe(result))"
            av_frame_free(&copyPointer)
            return nil
        }
        _ = av_frame_copy_props(copy, frame)
        var original: UnsafeMutablePointer<AVFrame>? = frame
        av_frame_free(&original)
        return copy
    }

    private func openInput(
        format: UnsafePointer<AVInputFormat>?,
        result: inout Int32
    ) -> UnsafeMutablePointer<AVFormatContext>? {
        guard let context = avformat_alloc_context() else {
            result = -12
            return nil
        }
        context.pointee.interrupt_callback.callback = { opaque in
            guard let opaque else { return 0 }
            return Unmanaged<SeekPreviewAbortFlag>.fromOpaque(opaque).takeUnretainedValue().isSet ? 1 : 0
        }
        context.pointee.interrupt_callback.opaque = Unmanaged.passUnretained(abortFlag).toOpaque()

        var options: OpaquePointer?
        defer { av_dict_free(&options) }
        _ = av_dict_set(&options, "rw_timeout", Self.ioTimeoutMicroseconds, 0)
        // Ask for 1 MB at a time instead of "the rest of the file" (a picture needs a few
        // hundred KB; the rest used to be streamed and thrown away), on one kept-open connection.
        _ = av_dict_set(&options, "request_size", Self.requestSizeBytes, 0)
        _ = av_dict_set(&options, "multiple_requests", "1", 0)
        _ = av_dict_set(&options, "extension_picky", "0", 0)
        _ = av_dict_set(&options, "allowed_extensions", "ALL", 0)
        _ = av_dict_set(&options, "allowed_segment_extensions", "ALL", 0)
        var headerLines = ""
        for (name, value) in headers {
            if name.caseInsensitiveCompare("User-Agent") == .orderedSame {
                _ = av_dict_set(&options, "user_agent", value, 0)
            } else {
                headerLines += "\(name): \(value)\r\n"
            }
        }
        if !headerLines.isEmpty {
            _ = av_dict_set(&options, "headers", headerLines, 0)
        }

        var contextPointer: UnsafeMutablePointer<AVFormatContext>? = context
        result = avformat_open_input(&contextPointer, inputPath(), format, &options)
        return result >= 0 ? contextPointer : nil
    }

    private func inputPath() -> String {
        let address = inputURL ?? url
        if let parsed = URL(string: address), parsed.isFileURL {
            return parsed.path
        }
        return address
    }

    private func hasDecodableParameters(
        _ context: UnsafeMutablePointer<AVFormatContext>,
        _ streamIndex: Int32
    ) -> Bool {
        guard let parameters = context.pointee.streams[Int(streamIndex)]?.pointee.codecpar else { return false }
        return parameters.pointee.codec_id != AV_CODEC_ID_NONE && parameters.pointee.width > 0
    }

    // MARK: Decoding

    private func decodeKeyframe(
        formatContext: UnsafeMutablePointer<AVFormatContext>,
        codecContext: UnsafeMutablePointer<AVCodecContext>,
        positionMs: Int64
    ) -> UnsafeMutablePointer<AVFrame>? {
        guard let stream = formatContext.pointee.streams[Int(videoStreamIndex)] else { return nil }

        let timeBase = stream.pointee.time_base
        var target = av_rescale_q(positionMs, AVRational(num: 1, den: 1000), timeBase)
        if stream.pointee.start_time != Self.noPtsValue {
            target += stream.pointee.start_time
        }
        if av_seek_frame(formatContext, videoStreamIndex, target, AVSEEK_FLAG_BACKWARD) < 0 {
            var globalTarget = positionMs * 1000
            if formatContext.pointee.start_time != Self.noPtsValue {
                globalTarget += formatContext.pointee.start_time
            }
            let globalResult = av_seek_frame(formatContext, -1, globalTarget, AVSEEK_FLAG_BACKWARD)
            guard globalResult >= 0 else {
                lastErrorMessage = "seek failed: \(Self.describe(globalResult))"
                return nil
            }
        }
        avcodec_flush_buffers(codecContext)

        guard let packet = av_packet_alloc() else { return nil }
        var packetPointer: UnsafeMutablePointer<AVPacket>? = packet
        defer { av_packet_free(&packetPointer) }
        guard let frame = av_frame_alloc() else { return nil }
        var framePointer: UnsafeMutablePointer<AVFrame>? = frame

        var videoPackets = 0
        while videoPackets < Self.maxVideoPacketsPerFrame, !abortFlag.isSet {
            let readResult = av_read_frame(formatContext, packet)
            if readResult < 0 {
                lastErrorMessage = "read failed: \(Self.describe(readResult))"
                break
            }
            defer { av_packet_unref(packet) }
            guard packet.pointee.stream_index == videoStreamIndex else { continue }
            videoPackets += 1
            let isKeyframe = packet.pointee.flags & AV_PKT_FLAG_KEY != 0
            if !isKeyframe, videoPackets < Self.packetsBeforeIgnoringKeyFlag { continue }

            _ = avcodec_send_packet(codecContext, packet)
            if avcodec_receive_frame(codecContext, frame) >= 0 {
                return frame
            }
            _ = avcodec_send_packet(codecContext, nil)
            let drainResult = avcodec_receive_frame(codecContext, frame)
            if drainResult >= 0 {
                return frame
            }
            lastErrorMessage = "decoder produced no frame: \(Self.describe(drainResult))"
            break
        }
        if abortFlag.isSet {
            lastErrorMessage = "cancelled"
        } else if videoPackets >= Self.maxVideoPacketsPerFrame {
            lastErrorMessage = "no keyframe within \(videoPackets) packets"
        }
        av_frame_free(&framePointer)
        return nil
    }

    private static func describe(_ code: Int32) -> String {
        var buffer = [CChar](repeating: 0, count: 128)
        _ = av_strerror(code, &buffer, buffer.count)
        return "\(String(cString: buffer)) (\(code))"
    }

    // MARK: Conversion

    private func jpegData(from frame: UnsafeMutablePointer<AVFrame>, maxWidth: Int) -> Data? {
        let sourceWidth = frame.pointee.width
        let sourceHeight = frame.pointee.height
        guard sourceWidth > 0, sourceHeight > 0 else { return nil }

        var displayWidth = Double(sourceWidth)
        let sampleAspect = frame.pointee.sample_aspect_ratio
        if sampleAspect.num > 0, sampleAspect.den > 0 {
            displayWidth *= Double(sampleAspect.num) / Double(sampleAspect.den)
        }
        let scale = min(1.0, Double(maxWidth) / displayWidth)
        let targetWidth = max(2, Int32((displayWidth * scale).rounded()) & ~1)
        let targetHeight = max(2, Int32((Double(sourceHeight) * scale).rounded()) & ~1)

        guard let scaler = sws_getContext(
            sourceWidth,
            sourceHeight,
            AVPixelFormat(rawValue: frame.pointee.format),
            targetWidth,
            targetHeight,
            AV_PIX_FMT_BGRA,
            Self.swsBilinear,
            nil,
            nil,
            nil
        ) else {
            lastErrorMessage = "unsupported pixel format \(frame.pointee.format)"
            return nil
        }
        defer { sws_freeContext(scaler) }

        let wideGamut = frame.pointee.colorspace == AVCOL_SPC_BT2020_NCL || frame.pointee.colorspace == AVCOL_SPC_BT2020_CL
        let colorspace = wideGamut ? Self.swsColorspaceBt2020
            : (sourceHeight >= 720 ? Self.swsColorspaceItu709 : Self.swsColorspaceItu601)
        if let coefficients = sws_getCoefficients(colorspace) {
            let fullRange: Int32 = frame.pointee.color_range == AVCOL_RANGE_JPEG ? 1 : 0
            _ = sws_setColorspaceDetails(scaler, coefficients, fullRange, coefficients, 1, 0, 1 << 16, 1 << 16)
        }

        guard let output = av_frame_alloc() else { return nil }
        var outputPointer: UnsafeMutablePointer<AVFrame>? = output
        defer { av_frame_free(&outputPointer) }
        output.pointee.width = targetWidth
        output.pointee.height = targetHeight
        output.pointee.format = AV_PIX_FMT_BGRA.rawValue
        guard av_frame_get_buffer(output, 0) >= 0 else { return nil }
        let scaleResult = sws_scale_frame(scaler, output, frame)
        guard scaleResult >= 0, let pixels = output.pointee.data.0 else {
            lastErrorMessage = "scaling failed: \(Self.describe(scaleResult))"
            return nil
        }

        // HDR (PQ / HLG) frames look grey and washed out as plain 8-bit; map them to normal
        // brightness and contrast, like the picture on screen.
        let transfer = frame.pointee.color_trc
        if transfer == AVCOL_TRC_SMPTE2084 || transfer == AVCOL_TRC_ARIB_STD_B67 {
            Self.applyTable(
                pixels,
                width: Int(targetWidth),
                height: Int(targetHeight),
                stride: Int(output.pointee.linesize.0),
                table: transfer == AVCOL_TRC_SMPTE2084 ? Self.pqTable : Self.hlgTable
            )
        }

        let bitmapInfo = CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.noneSkipFirst.rawValue
        guard let bitmapContext = CGContext(
            data: pixels,
            width: Int(targetWidth),
            height: Int(targetHeight),
            bitsPerComponent: 8,
            bytesPerRow: Int(output.pointee.linesize.0),
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: bitmapInfo
        ), let image = bitmapContext.makeImage() else { return nil }
        return UIImage(cgImage: image).jpegData(compressionQuality: 0.82)
    }

    // MARK: HDR to normal

    private static func fourCC(_ code: String) -> UInt32 {
        var value: UInt32 = 0
        for (index, byte) in code.utf8.prefix(4).enumerated() {
            value |= UInt32(byte) << (8 * UInt32(index))
        }
        return value
    }

    /// Per-channel table: HDR signal (0-255) -> light -> tone-mapped -> normal gamma (0-255).
    private static func makeTable(_ toLight: (Double) -> Double) -> [UInt8] {
        let peak = 1000.0 / 203.0 // 1000-nit highlights, 203-nit reference white
        return (0..<256).map { level in
            let light = max(0, toLight(Double(level) / 255.0))
            let mapped = light * (1 + light / (peak * peak)) / (1 + light) // extended Reinhard
            let encoded = pow(min(1, max(0, mapped)), 1 / 2.2)
            return UInt8(min(255, max(0, (encoded * 255).rounded())))
        }
    }

    private static let pqTable: [UInt8] = makeTable { signal in
        let m1 = 2610.0 / 16384.0, m2 = 2523.0 / 4096.0 * 128.0
        let c1 = 3424.0 / 4096.0, c2 = 2413.0 / 4096.0 * 32.0, c3 = 2392.0 / 4096.0 * 32.0
        let p = pow(signal, 1 / m2)
        let nits = pow(max(p - c1, 0) / (c2 - c3 * p), 1 / m1) * 10000
        return nits / 203
    }

    private static let hlgTable: [UInt8] = makeTable { signal in
        let a = 0.17883277, b = 0.28466892, c = 0.55991073
        let scene = signal <= 0.5 ? signal * signal / 3 : (exp((signal - c) / a) + b) / 12
        return pow(scene, 1.2) * 1000 / 203
    }

    private static func applyTable(
        _ base: UnsafeMutablePointer<UInt8>,
        width: Int,
        height: Int,
        stride: Int,
        table: [UInt8]
    ) {
        table.withUnsafeBufferPointer { lookup in
            for row in 0..<height {
                let line = base + row * stride
                for column in 0..<width {
                    let pixel = line + column * 4
                    pixel[0] = lookup[Int(pixel[0])]
                    pixel[1] = lookup[Int(pixel[1])]
                    pixel[2] = lookup[Int(pixel[2])]
                }
            }
        }
    }

    // MARK: Teardown

    private func releaseResources() {
        if codecContext != nil {
            avcodec_free_context(&codecContext)
        }
        if formatContext != nil {
            avformat_close_input(&formatContext)
        }
        videoStreamIndex = -1
    }
}

private final class SeekPreviewAbortFlag {
    private let lock = NSLock()
    private var value = false

    var isSet: Bool {
        lock.lock()
        defer { lock.unlock() }
        return value
    }

    func set() {
        lock.lock()
        value = true
        lock.unlock()
    }
}

// MARK: - Resolve the addon link once

/// Many addon links forward ("302") to a debrid or CDN server. FFmpeg goes back to the original link on
/// every jump, so each seek-bar picture paid for two connections. This asks once where the file
/// really is (headers only, the body is cancelled) and shares the answer between picture-makers for
/// 30 minutes. Only server names are logged: the links can contain account keys.
final class SeekPreviewLinkResolver {
    static let shared = SeekPreviewLinkResolver()
    private static let lifetime: TimeInterval = 30 * 60
    private let lock = NSLock()
    private var cache: [String: (direct: String?, at: Date)] = [:]

    /// The direct address [original] forwards to, or nil when it doesn't forward (or the check failed).
    func directURL(for original: String, headers: [String: String]) -> String? {
        guard let originalURL = URL(string: original),
              let scheme = originalURL.scheme?.lowercased(), scheme == "http" || scheme == "https" else {
            return nil
        }
        // One check at a time: the other picture-makers wait here and reuse the answer.
        lock.lock()
        defer { lock.unlock() }
        if let hit = cache[original], Date().timeIntervalSince(hit.at) < Self.lifetime {
            return hit.direct
        }
        let started = Date()
        let (finalURL, status) = Self.lookUp(originalURL, headers: headers)
        let took = Int((Date().timeIntervalSince(started) * 1000).rounded())
        let from = originalURL.host ?? "?"
        var direct: String?
        if let finalURL, finalURL.absoluteString != original, finalURL.host != nil {
            direct = finalURL.absoluteString
        }
        cache[original] = (direct, Date())
        if let direct, let to = URL(string: direct)?.host {
            InAppLogBridge.shared.info(
                tag: "Player/SeekPreview/Link",
                message: "link resolved once in \(took) ms: \(from) -> \(to) direct (every picture skips \(from))"
            )
        } else if finalURL != nil {
            InAppLogBridge.shared.info(
                tag: "Player/SeekPreview/Link",
                message: "link checked in \(took) ms: \(from) serves the file itself (nothing to skip)"
            )
        } else {
            InAppLogBridge.shared.warn(
                tag: "Player/SeekPreview/Link",
                message: "link check failed after \(took) ms (\(status)); using the normal link"
            )
        }
        return direct
    }

    func forget(_ original: String) {
        lock.lock()
        cache[original] = nil
        lock.unlock()
    }

    private static func lookUp(_ url: URL, headers: [String: String]) -> (URL?, String) {
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 8)
        request.httpMethod = "GET"
        for (name, value) in headers {
            request.setValue(value, forHTTPHeaderField: name)
        }
        request.setValue("bytes=0-0", forHTTPHeaderField: "Range")
        let catcher = SeekPreviewResponseCatcher()
        let session = URLSession(configuration: .ephemeral, delegate: catcher, delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        session.dataTask(with: request).resume()
        guard catcher.done.wait(timeout: .now() + 9) == .success else { return (nil, "timed out") }
        guard let response = catcher.response as? HTTPURLResponse else {
            return (nil, catcher.errorText ?? "no answer")
        }
        guard (200..<300).contains(response.statusCode) else { return (nil, "HTTP \(response.statusCode)") }
        return (response.url, "HTTP \(response.statusCode)")
    }
}

/// Takes the first response's headers (after any forwarding) and cancels the body.
private final class SeekPreviewResponseCatcher: NSObject, URLSessionDataDelegate {
    let done = DispatchSemaphore(value: 0)
    private let stateLock = NSLock()
    private var signalled = false
    private var caughtResponse: URLResponse?
    private var caughtError: String?

    var response: URLResponse? {
        stateLock.lock()
        defer { stateLock.unlock() }
        return caughtResponse
    }

    var errorText: String? {
        stateLock.lock()
        defer { stateLock.unlock() }
        return caughtError
    }

    func urlSession(
        _ session: URLSession,
        dataTask: URLSessionDataTask,
        didReceive response: URLResponse,
        completionHandler: @escaping (URLSession.ResponseDisposition) -> Void
    ) {
        stateLock.lock()
        caughtResponse = response
        stateLock.unlock()
        completionHandler(.cancel)
        finish()
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        if let error {
            stateLock.lock()
            if caughtResponse == nil { caughtError = error.localizedDescription }
            stateLock.unlock()
        }
        finish()
    }

    private func finish() {
        stateLock.lock()
        defer { stateLock.unlock() }
        guard !signalled else { return }
        signalled = true
        done.signal()
    }
}

final class FFmpegSeekPreviewGeneratorCreator: NSObject, NuvioSeekPreviewGeneratorCreator {
    func createGenerator(url: String, headers: [String: String]) -> (any NuvioSeekPreviewGenerator)? {
        FFmpegSeekPreviewGenerator(url: url, headers: headers)
    }
}
