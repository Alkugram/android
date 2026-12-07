import Foundation
import UIKit
import SwiftSignalKit
import Postbox
import TelegramCore
import TelegramUIPreferences
import AccountContext
import FetchManagerImpl
import AlkuGramLiveActivityAttributes
#if canImport(ActivityKit)
import ActivityKit
#endif

/// AlkuGram: drives the Live Activity (Dynamic Island / lock screen): collects uploads, downloads, kept-alive
/// chat activities, quick toggles, connection state and unread count, starts the activity when there is
/// something to show, updates it, ends it, and handles the `tg://alkugram/…` links of its buttons.
final class AlkuGramLiveActivityController {
    static let shared = AlkuGramLiveActivityController()

    private struct Inputs {
        var context: AccountContext?
        var inForeground: Bool = true
        var settings: AlkuGramSettings = AlkuGramSettingsStore.shared.current
        var uploads: [EngineMessage.Id: (progress: Float, size: Int64)] = [:]
        var downloads: [(progress: Float, size: Int64)] = []
        var activities: [AlkuGramFakeActivityManager.Entry] = []
        var activityTitle: String = ""
        var connection: ConnectionStatus?
        var unreadCount: Int = 0
    }

    private var inputs = Inputs()
    private var backgroundSince: Date?
    private var disposables = DisposableSet()
    private var contextDisposables = DisposableSet()
    private var currentContextId: AccountRecordId?
    private var updateTimer: SwiftSignalKit.Timer?
    private var lastState: AlkuGramActivityContentState?
    private var activityObject: AnyObject?

    private var uploadSample: (time: Double, bytes: Int64)?
    private var uploadSpeed: Double = 0.0
    private var downloadSample: (time: Double, bytes: Int64)?
    private var downloadSpeed: Double = 0.0

    private init() {
    }

    func setup(primaryContext: Signal<AccountContext?, NoError>, inForeground: Signal<Bool, NoError>) {
        guard #available(iOS 16.2, *) else {
            return
        }
        // Activities left over from a previous run are stale.
        for activity in Activity<AlkuGramActivityAttributes>.activities {
            Task {
                await activity.end(nil, dismissalPolicy: .immediate)
            }
        }

        self.disposables.add((inForeground |> deliverOnMainQueue).start(next: { [weak self] value in
            guard let self else {
                return
            }
            self.inputs.inForeground = value
            if value {
                self.backgroundSince = nil
            } else if self.backgroundSince == nil {
                self.backgroundSince = Date()
            }
            self.scheduleUpdate()
        }))
        self.disposables.add((AlkuGramSettingsStore.shared.settings |> deliverOnMainQueue).start(next: { [weak self] settings in
            self?.inputs.settings = settings
            self?.scheduleUpdate()
        }))
        self.disposables.add((AlkuGramFakeActivityManager.shared.entries.get() |> deliverOnMainQueue).start(next: { [weak self] entries in
            self?.inputs.activities = entries
            self?.updateActivityTitle()
            self?.scheduleUpdate()
        }))
        self.disposables.add((primaryContext |> deliverOnMainQueue).start(next: { [weak self] context in
            self?.attach(context: context)
        }))
    }

    private func attach(context: AccountContext?) {
        if context?.account.id == self.currentContextId {
            return
        }
        self.currentContextId = context?.account.id
        self.contextDisposables.dispose()
        self.contextDisposables = DisposableSet()
        self.inputs.context = context
        self.inputs.uploads = [:]
        self.inputs.downloads = []
        guard let context else {
            self.scheduleUpdate()
            return
        }

        // Uploads: progress per message, with file sizes for speed and remaining time.
        let uploads = context.account.pendingMessageManager.pendingMediaUploads
        |> mapToSignal { progressById -> Signal<[EngineMessage.Id: (progress: Float, size: Int64)], NoError> in
            if progressById.isEmpty {
                return .single([:])
            }
            let ids = Array(progressById.keys)
            return context.engine.data.get(EngineDataMap(ids.map(TelegramEngine.EngineData.Item.Messages.Message.init)))
            |> map { messages -> [EngineMessage.Id: (progress: Float, size: Int64)] in
                var result: [EngineMessage.Id: (progress: Float, size: Int64)] = [:]
                for (id, progress) in progressById {
                    var size: Int64 = 0
                    if let message = messages[id] ?? nil {
                        for media in message.media {
                            if let file = media as? TelegramMediaFile {
                                size += file.size ?? 0
                            } else if let image = media as? TelegramMediaImage, let largest = image.representations.last {
                                size += largest.resource.size ?? 0
                            }
                        }
                    }
                    result[id] = (progress, size)
                }
                return result
            }
        }
        self.contextDisposables.add((uploads |> deliverOnMainQueue).start(next: { [weak self] uploads in
            self?.inputs.uploads = uploads
            self?.scheduleUpdate()
        }))

        // Downloads from chats (the Downloads list).
        if let fetchManager = context.fetchManager as? FetchManagerImpl {
            let postbox = context.account.postbox
            let downloads = fetchManager.entriesSummary
            |> mapToSignal { entries -> Signal<[(progress: Float, size: Int64)], NoError> in
                let active = entries.filter { !$0.isPaused }.prefix(12)
                if active.isEmpty {
                    return .single([])
                }
                return combineLatest(active.map { entry -> Signal<(progress: Float, size: Int64), NoError> in
                    let resource = entry.resourceReference.resource
                    return postbox.mediaBox.resourceStatus(resource)
                    |> map { status -> (progress: Float, size: Int64) in
                        let progress: Float
                        switch status {
                        case let .Fetching(_, value), let .Remote(value):
                            progress = value
                        case .Local:
                            progress = 1.0
                        default:
                            progress = 0.0
                        }
                        return (progress, resource.size ?? 0)
                    }
                })
                |> map { values in
                    return values.filter { $0.progress < 1.0 }
                }
            }
            self.contextDisposables.add((downloads |> deliverOnMainQueue).start(next: { [weak self] downloads in
                self?.inputs.downloads = downloads
                self?.scheduleUpdate()
            }))
        }

        self.contextDisposables.add((context.account.network.connectionStatus |> deliverOnMainQueue).start(next: { [weak self] status in
            self?.inputs.connection = status
            self?.scheduleUpdate()
        }))
        self.contextDisposables.add((context.engine.data.subscribe(TelegramEngine.EngineData.Item.Messages.TotalReadCounters()) |> deliverOnMainQueue).start(next: { [weak self] counters in
            self?.inputs.unreadCount = Int(counters.count(for: .filtered, in: .messages, with: .all))
            self?.scheduleUpdate()
        }))
        self.updateActivityTitle()
        self.scheduleUpdate()
    }

    private func updateActivityTitle() {
        guard let context = self.inputs.context, let first = self.inputs.activities.first else {
            self.inputs.activityTitle = ""
            return
        }
        let _ = (context.engine.data.get(TelegramEngine.EngineData.Item.Peer.Peer(id: first.peerId))
        |> deliverOnMainQueue).start(next: { [weak self] peer in
            guard let self else {
                return
            }
            self.inputs.activityTitle = peer?.compactDisplayTitle ?? ""
            self.scheduleUpdate()
        })
    }

    private func scheduleUpdate() {
        if self.updateTimer != nil {
            return
        }
        // Coalesce bursts of changes; ActivityKit throttles frequent updates anyway.
        let timer = SwiftSignalKit.Timer(timeout: 1.0, repeat: false, completion: { [weak self] in
            guard let self else {
                return
            }
            self.updateTimer = nil
            self.update()
        }, queue: .mainQueue())
        self.updateTimer = timer
        timer.start()
    }

    private func transfer(_ items: [(progress: Float, size: Int64)], sample: inout (time: Double, bytes: Int64)?, speed: inout Double) -> AlkuGramActivityTransfer? {
        if items.isEmpty {
            sample = nil
            speed = 0.0
            return nil
        }
        let total = items.reduce(Int64(0)) { $0 + $1.size }
        let done = items.reduce(Int64(0)) { $0 + Int64(Double($1.size) * Double($1.progress)) }
        let progress: Double
        if total > 0 {
            progress = Double(done) / Double(total)
        } else {
            progress = Double(items.reduce(Float(0.0)) { $0 + $1.progress }) / Double(items.count)
        }
        let now = CACurrentMediaTime()
        if let previous = sample, now > previous.time, done >= previous.bytes {
            let instant = Double(done - previous.bytes) / (now - previous.time)
            speed = speed == 0.0 ? instant : speed * 0.7 + instant * 0.3
        }
        sample = (now, done)
        var secondsLeft: Int?
        if speed > 1.0 && total > done {
            secondsLeft = Int(Double(total - done) / speed)
        }
        return AlkuGramActivityTransfer(count: items.count, progress: progress, bytesPerSecond: speed > 0.0 ? Int64(speed) : nil, secondsLeft: secondsLeft)
    }

    private func update() {
        guard #available(iOS 16.2, *) else {
            return
        }
        let settings = self.inputs.settings

        let uploads = self.transfer(Array(self.inputs.uploads.values), sample: &self.uploadSample, speed: &self.uploadSpeed)
        let downloads = self.transfer(self.inputs.downloads, sample: &self.downloadSample, speed: &self.downloadSpeed)
        var chatActivity: AlkuGramActivityChat?
        if let first = self.inputs.activities.first {
            chatActivity = AlkuGramActivityChat(text: first.activity.title + "…", chatTitle: self.inputs.activityTitle, since: first.since, additionalCount: self.inputs.activities.count - 1)
        }
        let hasWork = uploads != nil || downloads != nil || chatActivity != nil

        var connection: String?
        if settings.liveActivityConnection, let status = self.inputs.connection {
            switch status {
            case .waitingForNetwork:
                connection = "Нет сети"
            case .connecting:
                connection = "Подключение"
            case .updating:
                connection = "Обновление"
            case .online:
                connection = "В сети"
            }
        }

        let state = AlkuGramActivityContentState(
            uploads: settings.liveActivityUploads ? uploads : nil,
            downloads: settings.liveActivityDownloads ? downloads : nil,
            chatActivity: settings.liveActivityChatActivity ? chatActivity : nil,
            spyMode: settings.liveActivityToggles ? settings.spyMode : nil,
            ghostMode: settings.liveActivityToggles ? settings.ghostMode : nil,
            alwaysOnline: settings.liveActivityToggles ? settings.alwaysOnline : nil,
            connection: connection,
            backgroundSince: self.backgroundSince,
            unreadCount: settings.liveActivityUnread ? self.inputs.unreadCount : nil
        )

        let shouldExist = self.inputs.context != nil && settings.backgroundActivityEnabled && settings.liveActivityEnabled && ActivityAuthorizationInfo().areActivitiesEnabled && (settings.liveActivityAlways || hasWork)

        if !shouldExist {
            if let activity = self.activityObject as? Activity<AlkuGramActivityAttributes> {
                self.activityObject = nil
                self.lastState = nil
                Task {
                    await activity.end(ActivityContent(state: state, staleDate: nil), dismissalPolicy: .immediate)
                }
            }
            return
        }

        if let activity = self.activityObject as? Activity<AlkuGramActivityAttributes>, activity.activityState == .active {
            if self.lastState != state {
                self.lastState = state
                Task {
                    await activity.update(ActivityContent(state: state, staleDate: Date().addingTimeInterval(15.0 * 60.0)))
                }
            }
        } else {
            // Starting is only allowed while the app is in the foreground; in the background this fails and
            // is retried on the next change.
            do {
                let activity = try Activity.request(attributes: AlkuGramActivityAttributes(), content: ActivityContent(state: state, staleDate: Date().addingTimeInterval(15.0 * 60.0)), pushType: nil)
                self.activityObject = activity
                self.lastState = state
            } catch let e {
                Logger.shared.log("AlkuGram", "Live Activity request failed: \(e)")
            }
        }
    }

    /// Handles `tg://alkugram/…` links from the Live Activity; returns true when the URL was consumed.
    func handle(url: URL) -> Bool {
        guard let link = AlkuGramActivityLink(url: url) else {
            return false
        }
        Queue.mainQueue().async {
            switch link {
            case .open:
                break
            case .cancelUploads:
                if let context = self.inputs.context, !self.inputs.uploads.isEmpty {
                    let _ = context.engine.messages.deleteMessagesInteractively(messageIds: Array(self.inputs.uploads.keys), type: .forLocalPeer).startStandalone()
                }
            case .stopActivity:
                AlkuGramFakeActivityManager.shared.stopAll()
            case .toggleSpy:
                AlkuGramSettingsStore.shared.update { settings in
                    var settings = settings
                    settings.spyMode = !settings.spyMode
                    return settings
                }
            case .toggleGhost:
                AlkuGramSettingsStore.shared.update { settings in
                    var settings = settings
                    settings.ghostMode = !settings.ghostMode
                    return settings
                }
            case .toggleOnline:
                AlkuGramSettingsStore.shared.update { settings in
                    var settings = settings
                    settings.alwaysOnline = !settings.alwaysOnline
                    return settings
                }
            }
        }
        return true
    }
}
