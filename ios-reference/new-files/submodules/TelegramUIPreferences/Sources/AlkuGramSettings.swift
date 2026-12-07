import Foundation
import SwiftSignalKit
import TelegramCore

/// Client-only toggles of the AlkuGram build. Persisted in UserDefaults (they are per-device and
/// never synced), exposed as a signal so the chat screen and the presence manager react live.
public struct AlkuGramSettings: Equatable {
    /// Open chats without marking incoming messages as read.
    public var spyMode: Bool
    /// Never report "online" to the server, so others keep seeing "last seen … ago".
    public var ghostMode: Bool
    /// Keep reporting "online" while the app is running, even in the background (ignored in ghost mode).
    public var alwaysOnline: Bool
    /// In group chats, show a badge on the sender's avatar with the number of unread messages in our private chat with them.
    public var unreadCountOnAvatars: Bool

    /// Message times include seconds.
    public var showSecondsInTime: Bool
    /// Messages deleted by the other side (kept locally) get a 🗑 mark next to the time.
    public var showDeletedMark: Bool
    /// Messages deleted by the other side are drawn with a translucent bubble.
    public var dimDeletedMessages: Bool
    /// Edited messages get a ✏️ mark before the "edited" label.
    public var showEditedMark: Bool
    /// Earlier versions of edited messages are shown struck through below the current text.
    public var showEditHistory: Bool
    /// Group chats show no sender avatars next to incoming messages.
    public var hideGroupAvatars: Bool
    /// The chat list shows no stories (header avatars and archive story rings).
    public var hideStories: Bool
    /// Long-pressing an inline button opens a context menu (value, copy, open) instead of the classic action sheet.
    public var buttonContextMenu: Bool
    /// Hide sponsored content: channel ads, ads in media viewer and sponsored results in search.
    public var hideAds: Bool
    /// Dynamic Island decoration: 0 off, 1 picture, 2 black, 3 neon, 4 gradient.
    public var islandStyle: Int
    /// Also show an "AlkuGram" caption strip below the island (visible live, not only in screenshots).
    public var islandCaption: Bool
    /// Keep the app running in the background while messages are being sent, a chat activity is kept
    /// alive, or "always online" is on.
    public var keepAliveInBackground: Bool
    /// Hide the @wallet mini app entry from the main Settings list.
    public var hideWallet: Bool
    /// Triple tap on a message sets `tripleTapReactions` (encoded with `alkuGramEncodeReaction`).
    public var tripleTapEnabled: Bool
    public var tripleTapReactions: [String]
    /// How many recent inline bots are suggested for a bare "@" in the message field.
    public var mentionInlineBotsLimit: Int
    /// Keep edit history and deleted messages for bots too (bots edit their messages all the time).
    public var trackBotMessages: Bool
    /// LARP (visual only, own profile on this device): official Telegram badge.
    public var larpOfficialBadge: Bool
    /// LARP: custom-emoji file id of a bot/organization verification badge (0 = none) and its footer text.
    public var larpBotBadgeFileId: Int64
    public var larpBotBadgeOrganization: String
    /// LARP: phone number display — 0 real, 1 hidden, 2 custom (`larpPhone`).
    public var larpPhoneMode: Int
    public var larpPhone: String
    /// Master switch for everything AlkuGram and Telegram do in the background (uploads, keep-alive, Live Activity).
    public var backgroundActivityEnabled: Bool
    /// Show the Live Activity (Dynamic Island / lock screen) with the blocks below.
    public var liveActivityEnabled: Bool
    /// Show the Live Activity whenever the app is in the background, not only during uploads or activities.
    public var liveActivityAlways: Bool
    /// Live Activity block: sending files (progress, speed, remaining time).
    public var liveActivityUploads: Bool
    /// Live Activity block: kept-alive chat activity.
    public var liveActivityChatActivity: Bool
    /// Live Activity block: quick toggles (spy, ghost, always online).
    public var liveActivityToggles: Bool
    /// Live Activity block: connection state and time in background.
    public var liveActivityConnection: Bool
    /// Live Activity block: unread messages.
    public var liveActivityUnread: Bool
    /// Live Activity block: downloading files.
    public var liveActivityDownloads: Bool

    /// Last values used in the "send several times" dialog.
    public var repeatSendCount: Int
    /// Interval between repeated sends, in milliseconds.
    public var repeatSendIntervalMs: Int
    /// Whether the repeat interval is entered in milliseconds (otherwise seconds).
    public var repeatSendIntervalInMs: Bool
}

public final class AlkuGramSettingsStore {
    public static let shared = AlkuGramSettingsStore()

    private enum Key: String, CaseIterable {
        case spyMode = "alkugram.spyMode"
        case ghostMode = "alkugram.ghostMode"
        case alwaysOnline = "alkugram.alwaysOnline"
        case unreadCountOnAvatars = "alkugram.unreadCountOnAvatars"
        case showSecondsInTime = "alkugram.showSecondsInTime"
        case showDeletedMark = "alkugram.showDeletedMark"
        case dimDeletedMessages = "alkugram.dimDeletedMessages"
        case showEditedMark = "alkugram.showEditedMark"
        case showEditHistory = "alkugram.showEditHistory"
        case hideGroupAvatars = "alkugram.hideGroupAvatars"
        case hideStories = "alkugram.hideStories"
        case buttonContextMenu = "alkugram.buttonContextMenu"
        case hideAds = "alkugram.hideAds"
        case islandStyle = "alkugram.islandStyle"
        case islandCaption = "alkugram.islandCaption"
        case keepAliveInBackground = "alkugram.keepAliveInBackground"
        case hideWallet = "alkugram.hideWallet"
        case tripleTapEnabled = "alkugram.tripleTapEnabled"
        case tripleTapReactions = "alkugram.tripleTapReactions"
        case mentionInlineBotsLimit = "alkugram.mentionInlineBotsLimit"
        case trackBotMessages = "alkugram.trackBotMessages"
        case larpOfficialBadge = "alkugram.larpOfficialBadge"
        case larpBotBadgeFileId = "alkugram.larpBotBadgeFileId"
        case larpBotBadgeOrganization = "alkugram.larpBotBadgeOrganization"
        case larpPhoneMode = "alkugram.larpPhoneMode"
        case larpPhone = "alkugram.larpPhone"
        case backgroundActivityEnabled = "alkugram.backgroundActivityEnabled"
        case liveActivityEnabled = "alkugram.liveActivityEnabled"
        case liveActivityAlways = "alkugram.liveActivityAlways"
        case liveActivityUploads = "alkugram.liveActivityUploads"
        case liveActivityChatActivity = "alkugram.liveActivityChatActivity"
        case liveActivityToggles = "alkugram.liveActivityToggles"
        case liveActivityConnection = "alkugram.liveActivityConnection"
        case liveActivityUnread = "alkugram.liveActivityUnread"
        case liveActivityDownloads = "alkugram.liveActivityDownloads"
        case repeatSendCount = "alkugram.repeatSendCount"
        case repeatSendIntervalMs = "alkugram.repeatSendIntervalMs"
        case repeatSendIntervalInMs = "alkugram.repeatSendIntervalInMs"
    }

    private let defaults = UserDefaults.standard
    private let cached: Atomic<AlkuGramSettings>
    private let valuePromise: ValuePromise<AlkuGramSettings>

    private init() {
        self.defaults.register(defaults: [
            Key.unreadCountOnAvatars.rawValue: true,
            Key.showSecondsInTime.rawValue: true,
            Key.showDeletedMark.rawValue: true,
            Key.dimDeletedMessages.rawValue: true,
            Key.showEditedMark.rawValue: true,
            Key.showEditHistory.rawValue: true,
            Key.buttonContextMenu.rawValue: true,
            Key.hideAds.rawValue: true,
            Key.islandStyle.rawValue: 1,
            Key.keepAliveInBackground.rawValue: true,
            Key.hideWallet.rawValue: true,
            Key.tripleTapEnabled.rawValue: true,
            Key.tripleTapReactions.rawValue: ["b:👍", "b:❤", "b:🔥"],
            Key.mentionInlineBotsLimit.rawValue: 3,
            Key.backgroundActivityEnabled.rawValue: true,
            Key.liveActivityEnabled.rawValue: true,
            Key.liveActivityUploads.rawValue: true,
            Key.liveActivityChatActivity.rawValue: true,
            Key.liveActivityToggles.rawValue: true,
            Key.liveActivityConnection.rawValue: true,
            Key.liveActivityUnread.rawValue: true,
            Key.liveActivityDownloads.rawValue: true,
            Key.repeatSendCount.rawValue: 5,
            Key.repeatSendIntervalMs.rawValue: 1000
        ])
        let initial = AlkuGramSettingsStore.read(self.defaults)
        self.cached = Atomic(value: initial)
        self.valuePromise = ValuePromise(initial, ignoreRepeated: true)
    }

    private static func read(_ defaults: UserDefaults) -> AlkuGramSettings {
        func bool(_ key: Key) -> Bool {
            return defaults.bool(forKey: key.rawValue)
        }
        func int(_ key: Key) -> Int {
            return defaults.integer(forKey: key.rawValue)
        }
        return AlkuGramSettings(
            spyMode: bool(.spyMode),
            ghostMode: bool(.ghostMode),
            alwaysOnline: bool(.alwaysOnline),
            unreadCountOnAvatars: bool(.unreadCountOnAvatars),
            showSecondsInTime: bool(.showSecondsInTime),
            showDeletedMark: bool(.showDeletedMark),
            dimDeletedMessages: bool(.dimDeletedMessages),
            showEditedMark: bool(.showEditedMark),
            showEditHistory: bool(.showEditHistory),
            hideGroupAvatars: bool(.hideGroupAvatars),
            hideStories: bool(.hideStories),
            buttonContextMenu: bool(.buttonContextMenu),
            hideAds: bool(.hideAds),
            islandStyle: int(.islandStyle),
            islandCaption: bool(.islandCaption),
            keepAliveInBackground: bool(.keepAliveInBackground),
            hideWallet: bool(.hideWallet),
            tripleTapEnabled: bool(.tripleTapEnabled),
            tripleTapReactions: defaults.stringArray(forKey: Key.tripleTapReactions.rawValue) ?? [],
            mentionInlineBotsLimit: int(.mentionInlineBotsLimit),
            trackBotMessages: bool(.trackBotMessages),
            larpOfficialBadge: bool(.larpOfficialBadge),
            larpBotBadgeFileId: (defaults.object(forKey: Key.larpBotBadgeFileId.rawValue) as? NSNumber)?.int64Value ?? 0,
            larpBotBadgeOrganization: defaults.string(forKey: Key.larpBotBadgeOrganization.rawValue) ?? "",
            larpPhoneMode: int(.larpPhoneMode),
            larpPhone: defaults.string(forKey: Key.larpPhone.rawValue) ?? "",
            backgroundActivityEnabled: bool(.backgroundActivityEnabled),
            liveActivityEnabled: bool(.liveActivityEnabled),
            liveActivityAlways: bool(.liveActivityAlways),
            liveActivityUploads: bool(.liveActivityUploads),
            liveActivityChatActivity: bool(.liveActivityChatActivity),
            liveActivityToggles: bool(.liveActivityToggles),
            liveActivityConnection: bool(.liveActivityConnection),
            liveActivityUnread: bool(.liveActivityUnread),
            liveActivityDownloads: bool(.liveActivityDownloads),
            repeatSendCount: int(.repeatSendCount),
            repeatSendIntervalMs: int(.repeatSendIntervalMs),
            repeatSendIntervalInMs: bool(.repeatSendIntervalInMs)
        )
    }

    /// Cached in memory: safe to read from message layout on any thread.
    public var current: AlkuGramSettings {
        return self.cached.with { $0 }
    }

    public var settings: Signal<AlkuGramSettings, NoError> {
        return self.valuePromise.get()
    }

    public func update(_ f: (AlkuGramSettings) -> AlkuGramSettings) {
        let updated = f(self.current)
        let _ = self.cached.swap(updated)
        let defaults = self.defaults
        defaults.set(updated.spyMode, forKey: Key.spyMode.rawValue)
        defaults.set(updated.ghostMode, forKey: Key.ghostMode.rawValue)
        defaults.set(updated.alwaysOnline, forKey: Key.alwaysOnline.rawValue)
        defaults.set(updated.unreadCountOnAvatars, forKey: Key.unreadCountOnAvatars.rawValue)
        defaults.set(updated.showSecondsInTime, forKey: Key.showSecondsInTime.rawValue)
        defaults.set(updated.showDeletedMark, forKey: Key.showDeletedMark.rawValue)
        defaults.set(updated.dimDeletedMessages, forKey: Key.dimDeletedMessages.rawValue)
        defaults.set(updated.showEditedMark, forKey: Key.showEditedMark.rawValue)
        defaults.set(updated.showEditHistory, forKey: Key.showEditHistory.rawValue)
        defaults.set(updated.hideGroupAvatars, forKey: Key.hideGroupAvatars.rawValue)
        defaults.set(updated.hideStories, forKey: Key.hideStories.rawValue)
        defaults.set(updated.buttonContextMenu, forKey: Key.buttonContextMenu.rawValue)
        defaults.set(updated.hideAds, forKey: Key.hideAds.rawValue)
        defaults.set(updated.islandStyle, forKey: Key.islandStyle.rawValue)
        defaults.set(updated.islandCaption, forKey: Key.islandCaption.rawValue)
        defaults.set(updated.keepAliveInBackground, forKey: Key.keepAliveInBackground.rawValue)
        defaults.set(updated.hideWallet, forKey: Key.hideWallet.rawValue)
        defaults.set(updated.tripleTapEnabled, forKey: Key.tripleTapEnabled.rawValue)
        defaults.set(updated.tripleTapReactions, forKey: Key.tripleTapReactions.rawValue)
        defaults.set(updated.mentionInlineBotsLimit, forKey: Key.mentionInlineBotsLimit.rawValue)
        defaults.set(updated.trackBotMessages, forKey: Key.trackBotMessages.rawValue)
        defaults.set(updated.larpOfficialBadge, forKey: Key.larpOfficialBadge.rawValue)
        defaults.set(NSNumber(value: updated.larpBotBadgeFileId), forKey: Key.larpBotBadgeFileId.rawValue)
        defaults.set(updated.larpBotBadgeOrganization, forKey: Key.larpBotBadgeOrganization.rawValue)
        defaults.set(updated.larpPhoneMode, forKey: Key.larpPhoneMode.rawValue)
        defaults.set(updated.larpPhone, forKey: Key.larpPhone.rawValue)
        defaults.set(updated.backgroundActivityEnabled, forKey: Key.backgroundActivityEnabled.rawValue)
        defaults.set(updated.liveActivityEnabled, forKey: Key.liveActivityEnabled.rawValue)
        defaults.set(updated.liveActivityAlways, forKey: Key.liveActivityAlways.rawValue)
        defaults.set(updated.liveActivityUploads, forKey: Key.liveActivityUploads.rawValue)
        defaults.set(updated.liveActivityChatActivity, forKey: Key.liveActivityChatActivity.rawValue)
        defaults.set(updated.liveActivityToggles, forKey: Key.liveActivityToggles.rawValue)
        defaults.set(updated.liveActivityConnection, forKey: Key.liveActivityConnection.rawValue)
        defaults.set(updated.liveActivityUnread, forKey: Key.liveActivityUnread.rawValue)
        defaults.set(updated.liveActivityDownloads, forKey: Key.liveActivityDownloads.rawValue)
        defaults.set(updated.repeatSendCount, forKey: Key.repeatSendCount.rawValue)
        defaults.set(updated.repeatSendIntervalMs, forKey: Key.repeatSendIntervalMs.rawValue)
        defaults.set(updated.repeatSendIntervalInMs, forKey: Key.repeatSendIntervalInMs.rawValue)
        self.valuePromise.set(updated)
    }
}

/// AlkuGram: reactions are stored as "b:<emoji>" (built-in), "c:<file id>" (custom emoji) or "s" (stars).
public func alkuGramEncodeReaction(_ reaction: MessageReaction.Reaction) -> String {
    switch reaction {
    case let .builtin(value):
        return "b:" + value
    case let .custom(fileId):
        return "c:\(fileId)"
    case .stars:
        return "s"
    }
}

public func alkuGramDecodeReaction(_ string: String) -> MessageReaction.Reaction? {
    if string == "s" {
        return .stars
    } else if string.hasPrefix("b:") {
        return .builtin(String(string.dropFirst(2)))
    } else if string.hasPrefix("c:"), let fileId = Int64(string.dropFirst(2)) {
        return .custom(fileId)
    }
    return nil
}
