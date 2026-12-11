import Foundation
import UIKit
import QuartzCore
import CoreVideo
import Metal

class MetalLayer: CAMetalLayer {
    weak var pictureInPictureSink: PlayerPictureInPictureController?
    private let pictureInPictureLock = NSLock()
    private var consumesVideo = false
    private var presentationGeneration: UInt = 0
    private var presentationObserver: (generation: UInt, callback: (TimeInterval) -> Void)?

    func observeNextPresentedDrawable(_ callback: @escaping (TimeInterval) -> Void) {
        pictureInPictureLock.lock()
        presentationGeneration &+= 1
        presentationObserver = (presentationGeneration, callback)
        pictureInPictureLock.unlock()
    }

    func cancelPresentationObserver() {
        pictureInPictureLock.lock()
        presentationGeneration &+= 1
        presentationObserver = nil
        pictureInPictureLock.unlock()
    }

    private func attachPresentationObserver(to drawable: CAMetalDrawable, generation: UInt?) {
        guard let generation else { return }
        pictureInPictureLock.lock()
        let observer = presentationObserver?.generation == generation ? presentationObserver : nil
        if observer != nil { presentationObserver = nil }
        pictureInPictureLock.unlock()
        if let observer {
            let notify: (TimeInterval) -> Void = { [weak self] time in
                DispatchQueue.main.async { [weak self] in
                    guard let self else { return }
                    self.pictureInPictureLock.lock()
                    let current = self.presentationGeneration == generation
                    self.pictureInPictureLock.unlock()
                    if current { observer.callback(time) }
                }
            }
#if targetEnvironment(simulator)
            notify(CACurrentMediaTime())
#else
            drawable.addPresentedHandler { notify($0.presentedTime) }
#endif
        }
    }

    @objc var nuvioPiPConsumesVideo: Bool {
        get {
            pictureInPictureLock.lock()
            defer { pictureInPictureLock.unlock() }
            return consumesVideo
        }
        set {
            pictureInPictureLock.lock()
            consumesVideo = newValue
            pictureInPictureLock.unlock()
        }
    }

    @objc func nuvioEnqueuePiPFrame(_ pixelBuffer: CVPixelBuffer, presentationTime: Double, isPictureInPictureFrame: Bool) {
        pictureInPictureSink?.submit(pixelBuffer, pts: presentationTime, isPictureInPictureFrame: isPictureInPictureFrame, doviMetadata: nil)
    }

    @objc func nuvioEnqueuePiPFrame(_ pixelBuffer: CVPixelBuffer, presentationTime: Double, isPictureInPictureFrame: Bool, doviMetadata: Data?) {
        pictureInPictureSink?.submit(pixelBuffer, pts: presentationTime, isPictureInPictureFrame: isPictureInPictureFrame, doviMetadata: doviMetadata)
    }

    var onDrawablePresented: ((CAMetalDrawable) -> Void)?

    var onRenderingSuspensionChanged: ((Bool, String) -> Void)?

    var isDrawableCaptureArmed: Bool {
        get {
            captureLock.lock()
            defer { captureLock.unlock() }
            return storedIsDrawableCaptureArmed
        }
        set {
            captureLock.lock()
            storedIsDrawableCaptureArmed = newValue
            captureLock.unlock()
        }
    }

    var capturesWithoutPresentation: Bool {
        get {
            captureLock.lock()
            defer { captureLock.unlock() }
            return storedCapturesWithoutPresentation
        }
        set {
            captureLock.lock()
            storedCapturesWithoutPresentation = newValue
            captureLock.unlock()
        }
    }

    private(set) var capturedDrawableCount: UInt64 = 0

    private(set) var nextDrawableCallCount: UInt64 = 0

    private var storedIsDrawableCaptureArmed = false
    private var storedCapturesWithoutPresentation = false
    private var pendingDrawable: CAMetalDrawable?
    private let captureLock = NSLock()

    private static let failureThresholdBeforeSuspension = 2
    private static let suspendedRetryInterval: CFTimeInterval = 1.0
    private static let suspendedIdleSleep: TimeInterval = 0.03

    private var isRenderingSuspended = false
    private var isSuspensionLatched = false
    private var consecutiveAcquisitionFailures = 0
    private var lastSuspendedProbeTime: CFTimeInterval = 0

    var isSuspended: Bool {
        captureLock.lock()
        defer { captureLock.unlock() }
        return isRenderingSuspended
    }

    var preferredDrawableSize: CGSize?

    var onPreferredDrawableSizeRestored: ((CGSize, CGSize) -> Void)?

    private func applyOnMain(_ change: @escaping () -> Void) {
        if Thread.isMainThread {
            change()
        } else {
            DispatchQueue.main.async(execute: change)
        }
    }

    override var drawableSize: CGSize {
        get { return super.drawableSize }
        set {
            guard Int(newValue.width) > 1 && Int(newValue.height) > 1 else { return }
            var target = newValue
            if let preferred = preferredDrawableSize,
               newValue.width < preferred.width || newValue.height < preferred.height {
                target = preferred
                onPreferredDrawableSizeRestored?(newValue, preferred)
            }
            if !Thread.isMainThread && super.drawableSize == target { return }
            applyOnMain { super.drawableSize = target }
        }
    }

    override var pixelFormat: MTLPixelFormat {
        get { return super.pixelFormat }
        set {
            if !Thread.isMainThread && super.pixelFormat == newValue { return }
            applyOnMain { super.pixelFormat = newValue }
        }
    }

    override var colorspace: CGColorSpace? {
        get { return super.colorspace }
        set {
            if !Thread.isMainThread && super.colorspace == newValue { return }
            applyOnMain { super.colorspace = newValue }
        }
    }

    override var framebufferOnly: Bool {
        get { return super.framebufferOnly }
        set {
            if !Thread.isMainThread && super.framebufferOnly == newValue { return }
            applyOnMain { super.framebufferOnly = newValue }
        }
    }

    override var maximumDrawableCount: Int {
        get { return super.maximumDrawableCount }
        set {
            if !Thread.isMainThread && super.maximumDrawableCount == newValue { return }
            applyOnMain { super.maximumDrawableCount = newValue }
        }
    }

    override var device: MTLDevice? {
        get { return super.device }
        set {
            if !Thread.isMainThread && super.device === newValue { return }
            applyOnMain { super.device = newValue }
        }
    }

    override var presentsWithTransaction: Bool {
        get { return super.presentsWithTransaction }
        set {
            if !Thread.isMainThread && super.presentsWithTransaction == newValue { return }
            applyOnMain { super.presentsWithTransaction = newValue }
        }
    }

    override var allowsNextDrawableTimeout: Bool {
        get { return super.allowsNextDrawableTimeout }
        set {
            if !Thread.isMainThread && super.allowsNextDrawableTimeout == newValue { return }
            applyOnMain { super.allowsNextDrawableTimeout = newValue }
        }
    }

    override var isOpaque: Bool {
        get { return super.isOpaque }
        set {
            if !Thread.isMainThread && super.isOpaque == newValue { return }
            applyOnMain { super.isOpaque = newValue }
        }
    }

    override var contentsScale: CGFloat {
        get { return super.contentsScale }
        set {
            if !Thread.isMainThread && super.contentsScale == newValue { return }
            applyOnMain { super.contentsScale = newValue }
        }
    }

    override var contentsGravity: CALayerContentsGravity {
        get { return super.contentsGravity }
        set {
            if !Thread.isMainThread && super.contentsGravity == newValue { return }
            applyOnMain { super.contentsGravity = newValue }
        }
    }

    override var magnificationFilter: CALayerContentsFilter {
        get { return super.magnificationFilter }
        set {
            if !Thread.isMainThread && super.magnificationFilter == newValue { return }
            applyOnMain { super.magnificationFilter = newValue }
        }
    }

    override var minificationFilter: CALayerContentsFilter {
        get { return super.minificationFilter }
        set {
            if !Thread.isMainThread && super.minificationFilter == newValue { return }
            applyOnMain { super.minificationFilter = newValue }
        }
    }

    override var edrMetadata: CAEDRMetadata? {
        get { return super.edrMetadata }
        set {
            if !Thread.isMainThread && super.edrMetadata === newValue { return }
            applyOnMain { super.edrMetadata = newValue }
        }
    }

    override var wantsExtendedDynamicRangeContent: Bool {
        get { return super.wantsExtendedDynamicRangeContent }
        set {
            if !Thread.isMainThread && super.wantsExtendedDynamicRangeContent == newValue { return }
            applyOnMain { super.wantsExtendedDynamicRangeContent = newValue }
        }
    }

    func setRenderingSuspended(_ suspended: Bool, reason: String) {
        captureLock.lock()
        let changed = isRenderingSuspended != suspended
        isRenderingSuspended = suspended
        isSuspensionLatched = suspended
        consecutiveAcquisitionFailures = 0
        lastSuspendedProbeTime = suspended ? CACurrentMediaTime() : 0
        let stale = pendingDrawable
        pendingDrawable = nil
        captureLock.unlock()

        withExtendedLifetime(stale) {}

        if changed { onRenderingSuspensionChanged?(suspended, reason) }
    }

    func releasePendingDrawable() {
        captureLock.lock()
        let stale = pendingDrawable
        pendingDrawable = nil
        captureLock.unlock()
        withExtendedLifetime(stale) {}
    }

    override func nextDrawable() -> CAMetalDrawable? {
        captureLock.lock()
        nextDrawableCallCount &+= 1
        if isRenderingSuspended {
            let now = CACurrentMediaTime()
            let shouldProbe = now - lastSuspendedProbeTime >= Self.suspendedRetryInterval
            if shouldProbe {
                lastSuspendedProbeTime = now
            }
            let stale = pendingDrawable
            pendingDrawable = nil
            captureLock.unlock()
            withExtendedLifetime(stale) {}

            guard shouldProbe else {
                Thread.sleep(forTimeInterval: Self.suspendedIdleSleep)
                return nil
            }
        } else {
            captureLock.unlock()
        }

        pictureInPictureLock.lock()
        let observerGeneration = presentationObserver?.generation
        pictureInPictureLock.unlock()
        let drawable = super.nextDrawable()
        if let drawable { attachPresentationObserver(to: drawable, generation: observerGeneration) }
        let acquisitionFailed = drawable == nil

        captureLock.lock()
        var didSuspend = false
        var didResume = false
        if acquisitionFailed {
            consecutiveAcquisitionFailures += 1
            if !isRenderingSuspended &&
                consecutiveAcquisitionFailures >= Self.failureThresholdBeforeSuspension {
                isRenderingSuspended = true
                lastSuspendedProbeTime = CACurrentMediaTime()
                didSuspend = true
            }
        } else {
            consecutiveAcquisitionFailures = 0
            if isRenderingSuspended && !isSuspensionLatched {
                isRenderingSuspended = false
                lastSuspendedProbeTime = 0
                didResume = true
            }
        }

        let suspendedNow = isRenderingSuspended
        let armed = storedIsDrawableCaptureArmed
        let handler = onDrawablePresented
        let deferred = storedCapturesWithoutPresentation && !suspendedNow
        let previous = pendingDrawable
        pendingDrawable = deferred ? drawable : nil
        captureLock.unlock()

        if didSuspend { onRenderingSuspensionChanged?(true, "drawable-acquisition-stalled") }
        if didResume { onRenderingSuspensionChanged?(false, "drawable-acquired") }

        guard !suspendedNow else { return drawable }

        guard armed, let drawable, let handler else { return drawable }

        if deferred {
            if let previous {
                captureLock.lock()
                capturedDrawableCount &+= 1
                captureLock.unlock()
                handler(previous)
            }
            return drawable
        }

#if !targetEnvironment(simulator)
        drawable.addPresentedHandler { [weak self] _ in
            guard let self else { return }
            self.captureLock.lock()
            self.capturedDrawableCount &+= 1
            self.captureLock.unlock()
            handler(drawable)
        }
#endif

        return drawable
    }
}
