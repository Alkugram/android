import Foundation
import AVFoundation
import SwiftSignalKit
import TelegramCore
import TelegramUIPreferences

/// AlkuGram: keeps the app running in the background while something needs it — messages still being
/// sent (file uploads), a kept-alive chat activity ("typing…"), or "always online" — by playing silence
/// through a mixable audio session (the app has the `audio` background mode). iOS otherwise suspends the
/// app within seconds to minutes, stopping uploads and activities.
final class AlkuGramBackgroundKeepAlive {
    static let shared = AlkuGramBackgroundKeepAlive()

    /// True while the silent player keeps the app alive; the wakeup manager treats it like active audio
    /// and keeps the network connection running.
    let isActive = ValuePromise<Bool>(false, ignoreRepeated: true)

    private var neededDisposable: Disposable?
    private var isNeeded = false
    private var engine: AVAudioEngine?
    private var player: AVAudioPlayerNode?
    private var observers: [NSObjectProtocol] = []

    private init() {
    }

    func setup(accounts: Signal<[Account], NoError>, inForeground: Signal<Bool, NoError>, hasTelegramAudio: Signal<Bool, NoError>) {
        let pendingMessages: Signal<Int, NoError> = accounts
        |> mapToSignal { accounts -> Signal<Int, NoError> in
            if accounts.isEmpty {
                return .single(0)
            }
            return combineLatest(accounts.map { account in
                return account.pendingMessageManager.pendingMessageCount
                |> map { counts -> Int in
                    return counts.values.reduce(0, +)
                }
            })
            |> map { counts -> Int in
                return counts.reduce(0, +)
            }
        }

        let needed = combineLatest(queue: .mainQueue(),
            inForeground,
            hasTelegramAudio,
            pendingMessages,
            AlkuGramFakeActivityManager.shared.activeCount.get(),
            AlkuGramSettingsStore.shared.settings
        )
        |> map { inForeground, hasTelegramAudio, pendingMessages, activityCount, settings -> Bool in
            if inForeground || hasTelegramAudio || !settings.backgroundActivityEnabled || !settings.keepAliveInBackground {
                return false
            }
            let alwaysOnline = settings.alwaysOnline && !settings.ghostMode
            return pendingMessages > 0 || activityCount > 0 || alwaysOnline
        }
        |> distinctUntilChanged

        self.neededDisposable?.dispose()
        self.neededDisposable = (needed
        |> deliverOnMainQueue).start(next: { [weak self] needed in
            guard let self else {
                return
            }
            self.isNeeded = needed
            if needed {
                self.start()
            } else {
                self.stop()
            }
        })

        let center = NotificationCenter.default
        self.observers.append(center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main, using: { [weak self] notification in
            guard let self, let rawType = notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt, let type = AVAudioSession.InterruptionType(rawValue: rawType) else {
                return
            }
            if type == .ended && self.isNeeded {
                self.stop()
                self.start()
            }
        }))
        self.observers.append(center.addObserver(forName: .AVAudioEngineConfigurationChange, object: nil, queue: .main, using: { [weak self] _ in
            guard let self, self.isNeeded else {
                return
            }
            self.stop()
            self.start()
        }))
    }

    private func start() {
        if self.engine != nil {
            return
        }
        do {
            let session = AVAudioSession.sharedInstance()
            // Mixable, so music and other apps keep playing normally.
            try session.setCategory(.playback, mode: .default, options: [.mixWithOthers])
            try session.setActive(true)

            let engine = AVAudioEngine()
            let player = AVAudioPlayerNode()
            engine.attach(player)
            guard let format = AVAudioFormat(standardFormatWithSampleRate: 22050.0, channels: 1), let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 22050) else {
                return
            }
            buffer.frameLength = buffer.frameCapacity // zero-filled: silence
            engine.connect(player, to: engine.mainMixerNode, format: format)
            engine.mainMixerNode.outputVolume = 0.0
            try engine.start()
            player.scheduleBuffer(buffer, at: nil, options: .loops, completionHandler: nil)
            player.play()

            self.engine = engine
            self.player = player
            self.isActive.set(true)
            Logger.shared.log("AlkuGram", "Background keep-alive started")
        } catch let e {
            Logger.shared.log("AlkuGram", "Background keep-alive failed: \(e)")
            self.stop()
        }
    }

    private func stop() {
        guard let engine = self.engine else {
            return
        }
        self.player?.stop()
        engine.stop()
        self.engine = nil
        self.player = nil
        // The session is left active on purpose: deactivating it here could cut off Telegram's own playback,
        // which is exactly one of the moments the keep-alive steps aside.
        self.isActive.set(false)
        Logger.shared.log("AlkuGram", "Background keep-alive stopped")
    }
}
