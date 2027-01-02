import ComposeApp
import SwiftUI
import UIKit

@available(iOS 16.0, *)
@MainActor
final class PosterZoomTransition {
    static let shared = PosterZoomTransition()

    private struct Origin {
        let route: AppRoute
        let frame: CGRect
        let cornerRadius: CGFloat
        let windowSize: CGSize
        let artwork: UIView
    }

    private static let liftDuration: TimeInterval = 0.34
    private static let revealDuration: TimeInterval = 0.3
    private static let closeDuration: TimeInterval = 0.4
    private static let maximumHold: TimeInterval = 1.2
    private static let maximumTargetWait: TimeInterval = 0.4

    private var origins: [UUID: Origin] = [:]
    private var overlay: UIView?

    func canClose(_ id: UUID) -> Bool {
        origins[id] != nil
    }

    func discard(_ ids: [UUID]) {
        ids.forEach { origins[$0] = nil }
    }

    func push(_ wrapper: RouteWrapper, perform: @escaping () -> Void) {
        guard let source = NativeZoomTransition.shared.consume(route: wrapper.route),
              overlay == nil,
              !UIAccessibility.isReduceMotionEnabled,
              let window = Self.activeWindow
        else {
            perform()
            return
        }

        let frame = CGRect(x: source.x, y: source.y, width: source.width, height: source.height)
        guard let page = window.snapshotView(afterScreenUpdates: false),
              let artwork = window.resizableSnapshotView(
                  from: frame,
                  afterScreenUpdates: false,
                  withCapInsets: .zero
              )
        else {
            perform()
            return
        }

        let cornerRadius = CGFloat(source.cornerRadius)
        origins[wrapper.id] = Origin(
            route: wrapper.route,
            frame: frame,
            cornerRadius: cornerRadius,
            windowSize: window.bounds.size,
            artwork: artwork
        )

        let container = UIView(frame: window.bounds)
        let dim = UIView(frame: container.bounds)
        let hole = UIView(frame: frame)
        let card = Self.makeCard(frame: frame, cornerRadius: cornerRadius, artwork: artwork)
        dim.backgroundColor = .black
        dim.alpha = 0
        hole.backgroundColor = .black
        hole.alpha = 0
        hole.layer.cornerRadius = cornerRadius
        hole.layer.cornerCurve = .continuous
        [page, hole, dim, card].forEach { container.addSubview($0) }
        window.addSubview(container)
        overlay = container

        Self.withoutNavigationAnimation(perform)

        if NativeZoomTransition.shared.usesTarget(route: wrapper.route) {
            openTarget(route: wrapper.route, container: container, backdrop: [page, hole, dim], card: card)
        } else {
            openPoster(route: wrapper.route, container: container, dim: dim, hole: hole, card: card)
        }
    }

    func pop(_ id: UUID, perform: @escaping () -> Void) {
        guard let origin = origins[id],
              overlay == nil,
              !UIAccessibility.isReduceMotionEnabled,
              let window = Self.activeWindow,
              window.bounds.size == origin.windowSize,
              let page = window.snapshotView(afterScreenUpdates: false)
        else {
            perform()
            return
        }

        let usesTarget = NativeZoomTransition.shared.usesTarget(route: origin.route)
        let target = usesTarget ? Self.targetFrame(for: origin.route, in: window) : nil
        let container = UIView(frame: window.bounds)
        window.addSubview(container)
        overlay = container
        if usesTarget {
            closeTarget(container: container, page: page, origin: origin, target: target)
        } else {
            closePoster(container: container, page: page, origin: origin)
        }
        Self.withoutNavigationAnimation(perform)
    }

    private func openPoster(route: AppRoute, container: UIView, dim: UIView, hole: UIView, card: UIView) {
        let bounds = container.bounds
        let scale = min(bounds.width * 0.62 / card.bounds.width, bounds.height * 0.5 / card.bounds.height)
        let lift = UIViewPropertyAnimator(duration: Self.liftDuration, controlPoint1: CGPoint(x: 0.2, y: 0), controlPoint2: CGPoint(x: 0, y: 1)) {
            card.center = CGPoint(x: bounds.midX, y: bounds.midY)
            card.transform = CGAffineTransform(scaleX: scale, y: scale)
            dim.alpha = 0.72
            hole.alpha = 0.6
        }
        lift.startAnimation()

        Task { @MainActor in
            await Self.wait(minimum: Self.liftDuration, maximum: Self.maximumHold) {
                NativeZoomTransition.shared.isContentReady(route: route)
            }
            try? await Task.sleep(nanoseconds: 100_000_000)
            UIView.animate(withDuration: Self.revealDuration, delay: 0, options: [.curveEaseInOut]) {
                container.alpha = 0
                card.transform = CGAffineTransform(scaleX: scale * 1.08, y: scale * 1.08)
            } completion: { _ in
                self.finish(container)
            }
        }
    }

    private func openTarget(route: AppRoute, container: UIView, backdrop: [UIView], card: UIView) {
        Task { @MainActor in
            await Self.wait(minimum: 0.05, maximum: Self.maximumTargetWait) {
                NativeZoomTransition.shared.isContentReady(route: route)
            }
            let target = Self.targetFrame(for: route, in: container)
            UIView.animate(withDuration: 0.38, delay: 0, options: [.curveEaseInOut]) {
                backdrop.forEach { $0.alpha = 0 }
                if let target {
                    Self.place(card, over: target)
                } else {
                    card.alpha = 0
                }
            } completion: { _ in
                UIView.animate(withDuration: 0.12) {
                    container.alpha = 0
                } completion: { _ in
                    self.finish(container)
                }
            }
        }
    }

    private func closePoster(container: UIView, page: UIView, origin: Origin) {
        let bounds = container.bounds
        let dim = UIView(frame: bounds)
        dim.backgroundColor = .black
        dim.alpha = 0.55

        let card = UIView(frame: bounds)
        card.clipsToBounds = true
        card.layer.cornerCurve = .continuous
        page.layer.anchorPoint = .zero
        page.layer.position = .zero
        let artwork = origin.artwork
        artwork.removeFromSuperview()
        artwork.transform = .identity
        artwork.autoresizingMask = []
        artwork.frame = bounds
        artwork.alpha = 0
        card.addSubview(page)
        card.addSubview(artwork)
        container.addSubview(dim)
        container.addSubview(card)

        let pageScale = origin.frame.width / max(bounds.width, 1)
        let close = UIViewPropertyAnimator(duration: Self.closeDuration, controlPoint1: CGPoint(x: 0.3, y: 0), controlPoint2: CGPoint(x: 0, y: 1)) {
            card.frame = origin.frame
            card.layer.cornerRadius = origin.cornerRadius
            page.transform = CGAffineTransform(scaleX: pageScale, y: pageScale)
            artwork.frame = CGRect(origin: .zero, size: origin.frame.size)
            dim.alpha = 0
        }
        let blend = UIViewPropertyAnimator(duration: Self.closeDuration * 0.5, curve: .easeInOut) {
            artwork.alpha = 1
        }
        close.addCompletion { _ in
            UIView.animate(withDuration: 0.12) {
                container.alpha = 0
            } completion: { _ in
                self.finish(container)
            }
        }
        close.startAnimation(afterDelay: 0.03)
        blend.startAnimation(afterDelay: 0.08)
    }

    private func closeTarget(container: UIView, page: UIView, origin: Origin, target: CGRect?) {
        container.addSubview(page)
        guard let target else {
            UIView.animate(withDuration: 0.28) {
                container.alpha = 0
            } completion: { _ in
                self.finish(container)
            }
            return
        }

        let artwork = origin.artwork
        artwork.removeFromSuperview()
        let card = Self.makeCard(frame: origin.frame, cornerRadius: origin.cornerRadius, artwork: artwork)
        container.addSubview(card)
        Self.place(card, over: target)
        UIView.animate(withDuration: 0.38, delay: 0.03, options: [.curveEaseInOut]) {
            page.alpha = 0
            Self.place(card, over: origin.frame)
        } completion: { _ in
            UIView.animate(withDuration: 0.12) {
                container.alpha = 0
            } completion: { _ in
                self.finish(container)
            }
        }
    }

    private func finish(_ container: UIView) {
        container.removeFromSuperview()
        if overlay === container {
            overlay = nil
        }
    }

    private static func makeCard(frame: CGRect, cornerRadius: CGFloat, artwork: UIView) -> UIView {
        let card = UIView(frame: frame)
        card.clipsToBounds = true
        card.layer.cornerRadius = cornerRadius
        card.layer.cornerCurve = .continuous
        artwork.transform = .identity
        artwork.alpha = 1
        artwork.frame = card.bounds
        card.addSubview(artwork)
        return card
    }

    private static func place(_ card: UIView, over frame: CGRect) {
        let scale = frame.width / max(card.bounds.width, 1)
        card.center = CGPoint(x: frame.midX, y: frame.midY)
        card.transform = CGAffineTransform(scaleX: scale, y: scale)
    }

    private static func targetFrame(for route: AppRoute, in view: UIView) -> CGRect? {
        guard let target = NativeZoomTransition.shared.target(route: route) else { return nil }
        let frame = CGRect(x: target.x, y: target.y, width: target.width, height: target.height)
        return frame.intersects(view.bounds) ? frame : nil
    }

    private static func wait(
        minimum: TimeInterval,
        maximum: TimeInterval,
        until isReady: () -> Bool
    ) async {
        let start = CACurrentMediaTime()
        while true {
            let elapsed = CACurrentMediaTime() - start
            if elapsed >= maximum || (elapsed >= minimum && isReady()) { return }
            try? await Task.sleep(nanoseconds: 16_000_000)
        }
    }

    private static func withoutNavigationAnimation(_ action: () -> Void) {
        var transaction = Transaction(animation: nil)
        transaction.disablesAnimations = true
        withTransaction(transaction, action)
    }

    private static var activeWindow: UIWindow? {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .filter { $0.activationState == .foregroundActive }
            .flatMap(\.windows)
            .first(where: \.isKeyWindow)
    }
}
