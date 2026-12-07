import Foundation
import UIKit
import SwiftSignalKit
import Display
import TelegramCore
import TelegramUIPreferences
import ContextUI
import MoreHeaderButton

/// AlkuGram: a chat activity ("typing", "choosing a sticker", …) that is kept alive until switched off,
/// so the other side keeps seeing it. Lives per account and chat, independently of the open chat screen.
enum AlkuGramFakeActivity: Int, CaseIterable {
    case typing
    case choosingSticker
    case recordingVoice
    case recordingInstantVideo
    case uploadingPhoto
    case uploadingVideo
    case uploadingFile
    case playingGame

    var title: String {
        switch self {
        case .typing: return "Печатает"
        case .choosingSticker: return "Выбирает стикер"
        case .recordingVoice: return "Записывает голосовое"
        case .recordingInstantVideo: return "Записывает кружок"
        case .uploadingPhoto: return "Отправляет фото"
        case .uploadingVideo: return "Отправляет видео"
        case .uploadingFile: return "Отправляет файл"
        case .playingGame: return "Играет"
        }
    }

    var systemIconName: String {
        switch self {
        case .typing: return "keyboard"
        case .choosingSticker: return "face.smiling"
        case .recordingVoice: return "mic"
        case .recordingInstantVideo: return "video.circle"
        case .uploadingPhoto: return "photo"
        case .uploadingVideo: return "video"
        case .uploadingFile: return "doc"
        case .playingGame: return "gamecontroller"
        }
    }

    var inputActivity: PeerInputActivity {
        switch self {
        case .typing: return .typingText
        case .choosingSticker: return .choosingSticker
        case .recordingVoice: return .recordingVoice
        case .recordingInstantVideo: return .recordingInstantVideo
        case .uploadingPhoto: return .uploadingPhoto(progress: 0)
        case .uploadingVideo: return .uploadingVideo(progress: 0)
        case .uploadingFile: return .uploadingFile(progress: 0)
        case .playingGame: return .playingGame
        }
    }
}

final class AlkuGramFakeActivityManager {
    static let shared = AlkuGramFakeActivityManager()

    private struct Key: Hashable {
        let accountId: AccountRecordId
        let space: PeerActivitySpace
    }

    struct Entry: Equatable {
        let accountId: AccountRecordId
        let peerId: EnginePeer.Id
        let activity: AlkuGramFakeActivity
        let since: Date
    }

    private var active: [Key: (activity: AlkuGramFakeActivity, since: Date, disposable: Disposable)] = [:] {
        didSet {
            self.activeCount.set(self.active.count)
            self.entries.set(self.active.map { key, value in
                return Entry(accountId: key.accountId, peerId: key.space.peerId, activity: value.activity, since: value.since)
            }.sorted(by: { $0.since < $1.since }))
        }
    }
    /// Number of kept-alive activities, for the background keep-alive.
    let activeCount = ValuePromise<Int>(0, ignoreRepeated: true)
    /// Kept-alive activities, oldest first, for the Live Activity.
    let entries = ValuePromise<[Entry]>([], ignoreRepeated: true)

    func activity(account: Account, space: PeerActivitySpace) -> AlkuGramFakeActivity? {
        assert(Queue.mainQueue().isCurrent())
        return self.active[Key(accountId: account.id, space: space)]?.activity
    }

    /// Pass nil to switch the activity off.
    func setActivity(_ activity: AlkuGramFakeActivity?, account: Account, space: PeerActivitySpace) {
        assert(Queue.mainQueue().isCurrent())
        let key = Key(accountId: account.id, space: space)
        if let current = self.active.removeValue(forKey: key) {
            current.disposable.dispose()
        }
        if let activity {
            let disposable = account.acquireLocalInputActivity(peerId: space, activity: activity.inputActivity)
            self.active[key] = (activity, Date(), disposable)
        }
    }

    func stopAll() {
        assert(Queue.mainQueue().isCurrent())
        let current = self.active
        self.active = [:]
        for (_, value) in current {
            value.disposable.dispose()
        }
    }
}

extension ChatControllerImpl {
    /// Activity space of the open chat (the thread for topic/reply-thread chats).
    var alkuGramActivitySpace: PeerActivitySpace? {
        switch self.chatLocation {
        case let .peer(peerId):
            return PeerActivitySpace(peerId: peerId, category: .global)
        case let .replyThread(replyThreadMessage):
            return PeerActivitySpace(peerId: replyThreadMessage.peerId, category: .thread(replyThreadMessage.threadId))
        default:
            return nil
        }
    }

    static func alkuGramActivityButtonImage(isActive: Bool, color: UIColor) -> UIImage? {
        let image = UIImage(systemName: isActive ? "ellipsis.bubble.fill" : "ellipsis.bubble", withConfiguration: UIImage.SymbolConfiguration(pointSize: 17.0, weight: .medium))
        return generateTintedImage(image: image, color: color)
    }

    func updateAlkuGramActivityButton() {
        guard let space = self.alkuGramActivitySpace else {
            return
        }
        let isActive = AlkuGramFakeActivityManager.shared.activity(account: self.context.account, space: space) != nil
        self.alkuActivityBarButton.setContent(.image(ChatControllerImpl.alkuGramActivityButtonImage(isActive: isActive, color: self.presentationData.theme.rootController.navigationBar.buttonColor)))
    }

    @objc func alkuActivityButtonPressed() {
        self.alkuActivityBarButton.contextAction?(self.alkuActivityBarButton.containerNode, nil)
    }

    func openAlkuGramActivityMenu(sourceView: UIView, gesture: ContextGesture?) {
        guard let space = self.alkuGramActivitySpace else {
            return
        }
        let account = self.context.account
        let current = AlkuGramFakeActivityManager.shared.activity(account: account, space: space)
        let settings = AlkuGramSettingsStore.shared.current

        var items: [ContextMenuItem] = []
        for activity in AlkuGramFakeActivity.allCases {
            let isSelected = activity == current
            items.append(.action(ContextMenuActionItem(text: activity.title, icon: { theme in
                if isSelected {
                    return generateTintedImage(image: UIImage(bundleImageName: "Chat/Context Menu/Check"), color: theme.contextMenu.primaryColor)
                }
                return generateTintedImage(image: UIImage(systemName: activity.systemIconName), color: theme.contextMenu.primaryColor)
            }, action: { [weak self] _, f in
                f(.default)
                AlkuGramFakeActivityManager.shared.setActivity(isSelected ? nil : activity, account: account, space: space)
                self?.updateAlkuGramActivityButton()
            })))
        }
        if current != nil {
            items.append(.separator)
            items.append(.action(ContextMenuActionItem(text: "Остановить активность", textColor: .destructive, icon: { theme in
                return generateTintedImage(image: UIImage(systemName: "stop.circle"), color: theme.contextMenu.destructiveColor)
            }, action: { [weak self] _, f in
                f(.default)
                AlkuGramFakeActivityManager.shared.setActivity(nil, account: account, space: space)
                self?.updateAlkuGramActivityButton()
            })))
        }
        items.append(.separator)
        let alwaysOnline = settings.alwaysOnline
        items.append(.action(ContextMenuActionItem(text: "Всегда в сети", textLayout: .secondLineWithValue(settings.ghostMode ? "Не работает в режиме невидимки" : "Для всех чатов"), icon: { theme in
            if alwaysOnline {
                return generateTintedImage(image: UIImage(bundleImageName: "Chat/Context Menu/Check"), color: theme.contextMenu.primaryColor)
            }
            return generateTintedImage(image: UIImage(systemName: "circle.fill"), color: theme.contextMenu.primaryColor)
        }, action: { _, f in
            f(.default)
            AlkuGramSettingsStore.shared.update { settings in
                var settings = settings
                settings.alwaysOnline = !alwaysOnline
                return settings
            }
        })))

        let contextController = makeContextController(presentationData: self.presentationData, source: .reference(AlkuGramHeaderContextReferenceContentSource(sourceView: sourceView)), items: .single(ContextController.Items(content: .list(items))), gesture: gesture)
        self.presentInGlobalOverlay(contextController)
    }
}

private final class AlkuGramHeaderContextReferenceContentSource: ContextReferenceContentSource {
    private let sourceView: UIView

    init(sourceView: UIView) {
        self.sourceView = sourceView
    }

    func transitionInfo() -> ContextControllerReferenceViewInfo? {
        return ContextControllerReferenceViewInfo(referenceView: self.sourceView, contentAreaInScreenSpace: UIScreen.main.bounds)
    }
}
