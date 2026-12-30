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
    private let drawableSizeLock = NSLock()
    private var drawableSizeWrites: UInt = 0
    private var pendingDrawableSize: (write: UInt, value: CGSize)?
    private let colorspaceLock = NSLock()
    private var colorspaceWrites: UInt = 0
    private var pendingColorspace: (write: UInt, value: CGColorSpace?)?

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

    // MARK: - Layer writes from mpv's video thread

    // MoltenVK configures this layer on mpv's "vo" thread, which has no run loop. A property change
    // there leaves an implicit Core Animation transaction that commits when the thread exits, and
    // that lays out the app's window off the main thread (SIGTRAP). So changes move to the main
    // thread, and values that are already set are skipped. Never use a sync hop: the vo thread can
    // hold mpv's core lock while the main thread waits for it.
    private func applyOnMain(_ change: @escaping () -> Void) {
        if Thread.isMainThread {
            change()
        } else {
            DispatchQueue.main.async {
                CATransaction.begin()
                CATransaction.setDisableActions(true)
                change()
                CATransaction.commit()
            }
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
            drawableSizeLock.lock()
            defer { drawableSizeLock.unlock() }
            if Thread.isMainThread {
                // The player resized the layer (rotation); drop a change that is still waiting.
                pendingDrawableSize = nil
                super.drawableSize = target
                return
            }
            let current = pendingDrawableSize?.value ?? super.drawableSize
            guard target != current else { return }
            drawableSizeWrites &+= 1
            let write = drawableSizeWrites
            pendingDrawableSize = (write, target)
            applyOnMain {
                self.drawableSizeLock.lock()
                defer { self.drawableSizeLock.unlock() }
                // Only the newest change counts, and only if the player hasn't resized the layer since.
                guard self.pendingDrawableSize?.write == write else { return }
                self.pendingDrawableSize = nil
                super.drawableSize = target
            }
        }
    }

    override var device: MTLDevice? {
        get { return super.device }
        set {
            let current = super.device
            if let current, let newValue, current === newValue { return }
            if current == nil {
                // Without a device the next drawable would be nil, so the first one can't wait.
                super.device = newValue
            } else {
                applyOnMain { super.device = newValue }
            }
        }
    }

    // Always off. MoltenVK needs it off, but mpv turns it on first at every video output start:
    // two real changes on the vo thread each time.
    override var framebufferOnly: Bool {
        get { return super.framebufferOnly }
        set {
            if super.framebufferOnly { super.framebufferOnly = false }
        }
    }

    // The next drawable depends on these two, so a real change stays synchronous.
    override var pixelFormat: MTLPixelFormat {
        get { return super.pixelFormat }
        set {
            if super.pixelFormat != newValue { super.pixelFormat = newValue }
        }
    }

    override var maximumDrawableCount: Int {
        get { return super.maximumDrawableCount }
        set {
            if super.maximumDrawableCount != newValue { super.maximumDrawableCount = newValue }
        }
    }

    // mpv reads the color space before a resize and writes it back afterwards. Until the main thread
    // has applied the last write, reads must return it, or mpv would restore an outdated one.
    override var colorspace: CGColorSpace? {
        get {
            colorspaceLock.lock()
            let pending = pendingColorspace
            colorspaceLock.unlock()
            if let pending { return pending.value }
            return super.colorspace
        }
        set {
            if Thread.isMainThread {
                super.colorspace = newValue
                return
            }
            colorspaceLock.lock()
            colorspaceWrites &+= 1
            let write = colorspaceWrites
            pendingColorspace = (write, newValue)
            colorspaceLock.unlock()
            applyOnMain {
                super.colorspace = newValue
                self.colorspaceLock.lock()
                if self.pendingColorspace?.write == write { self.pendingColorspace = nil }
                self.colorspaceLock.unlock()
            }
        }
    }

    override var edrMetadata: CAEDRMetadata? {
        get { return super.edrMetadata }
        set { applyOnMain { super.edrMetadata = newValue } }
    }

    override var wantsExtendedDynamicRangeContent: Bool {
        get { return super.wantsExtendedDynamicRangeContent }
        set { applyOnMain { super.wantsExtendedDynamicRangeContent = newValue } }
    }

    override var minificationFilter: CALayerContentsFilter {
        get { return super.minificationFilter }
        set { applyOnMain { super.minificationFilter = newValue } }
    }

    override var magnificationFilter: CALayerContentsFilter {
        get { return super.magnificationFilter }
        set { applyOnMain { super.magnificationFilter = newValue } }
    }

    override var contentsGravity: CALayerContentsGravity {
        get { return super.contentsGravity }
        set { applyOnMain { super.contentsGravity = newValue } }
    }

    override var isOpaque: Bool {
        get { return super.isOpaque }
        set { applyOnMain { super.isOpaque = newValue } }
    }

    // MoltenVK may request this for every frame. Frames appear through their drawables, so requests
    // from the vo thread are dropped instead of committing on the main thread per frame.
    override func setNeedsDisplay() {
        if Thread.isMainThread { super.setNeedsDisplay() }
    }

    override func setNeedsDisplay(_ rect: CGRect) {
        if Thread.isMainThread { super.setNeedsDisplay(rect) }
    }

    override var presentsWithTransaction: Bool {
        get { return super.presentsWithTransaction }
        set { applyOnMain { super.presentsWithTransaction = newValue } }
    }

    override var allowsNextDrawableTimeout: Bool {
        get { return super.allowsNextDrawableTimeout }
        set { applyOnMain { super.allowsNextDrawableTimeout = newValue } }
    }

    override var contentsScale: CGFloat {
        get { return super.contentsScale }
        set { applyOnMain { super.contentsScale = newValue } }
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
