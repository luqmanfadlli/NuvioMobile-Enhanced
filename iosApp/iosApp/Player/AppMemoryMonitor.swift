import Foundation
import UIKit
import ComposeApp
import os

final class AppMemoryMonitor {
    static let shared = AppMemoryMonitor()

    private static let sampleInterval: TimeInterval = 5
    private static let growthThresholdMB = 75.0
    private static let lowRemainingMB = 500
    private static let lowRepeatInterval: TimeInterval = 15

    private var timer: Timer?
    private var started = false
    private var referenceFootprintMB = 0.0
    private var lastLowLogAt = Date.distantPast

    func start() {
        guard !started else { return }
        started = true
        AppMemoryDiagnostics.shared.registerSink { [weak self] message in
            self?.write(message)
        }
        let center = NotificationCenter.default
        center.addObserver(forName: UIApplication.didReceiveMemoryWarningNotification, object: nil, queue: .main) { [weak self] _ in
            self?.write("event=memory-warning")
        }
        center.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
            self?.write("event=app-background")
        }
        center.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
            self?.write("event=app-foreground")
        }
        write("event=app-start")
        let timer = Timer(timeInterval: Self.sampleInterval, repeats: true) { [weak self] _ in
            self?.sample()
        }
        RunLoop.main.add(timer, forMode: .common)
        self.timer = timer
    }

    private func sample() {
        let footprint = MPVPlayerViewController.appFootprintMB()
        guard footprint > 0 else { return }
        let remainingMB = Int(os_proc_available_memory() / 1_048_576)
        if footprint < referenceFootprintMB {
            referenceFootprintMB = footprint
        }
        let grew = footprint - referenceFootprintMB >= Self.growthThresholdMB
        let low = remainingMB < Self.lowRemainingMB &&
            Date().timeIntervalSince(lastLowLogAt) >= Self.lowRepeatInterval
        guard grew || low else { return }
        if low { lastLowLogAt = Date() }
        let growth = Int(footprint - referenceFootprintMB)
        write("event=\(low ? "app-low" : "app-grow") growth=\(growth)MB")
    }

    private func write(_ message: String) {
        let footprint = MPVPlayerViewController.appFootprintMB()
        referenceFootprintMB = footprint
        let line = "\(message) live=\(MPVPlayerViewController.livePlayerCount) " +
            String(format: "footprint=%.0fMB ", footprint) +
            MPVPlayerViewController.memoryBreakdown()
        MPVPlayerViewController.writeMemoryLog(line, synchronously: true)
    }
}
