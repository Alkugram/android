import Foundation
#if canImport(ActivityKit)
import ActivityKit
#endif

/// AlkuGram: data shared between the app (which starts and updates the Live Activity) and the
/// Live Activity widget extension (which draws it in the Dynamic Island and on the lock screen).
public struct AlkuGramActivityTransfer: Codable, Hashable {
    public var count: Int
    /// 0...1
    public var progress: Double
    public var bytesPerSecond: Int64?
    public var secondsLeft: Int?

    public init(count: Int, progress: Double, bytesPerSecond: Int64?, secondsLeft: Int?) {
        self.count = count
        self.progress = progress
        self.bytesPerSecond = bytesPerSecond
        self.secondsLeft = secondsLeft
    }
}

public struct AlkuGramActivityChat: Codable, Hashable {
    /// "печатает…", "выбирает стикер…"
    public var text: String
    public var chatTitle: String
    public var since: Date
    /// More than one chat has a kept-alive activity.
    public var additionalCount: Int

    public init(text: String, chatTitle: String, since: Date, additionalCount: Int) {
        self.text = text
        self.chatTitle = chatTitle
        self.since = since
        self.additionalCount = additionalCount
    }
}

public struct AlkuGramActivityContentState: Codable, Hashable {
    public var uploads: AlkuGramActivityTransfer?
    public var downloads: AlkuGramActivityTransfer?
    public var chatActivity: AlkuGramActivityChat?
    /// nil when the toggles block is hidden.
    public var spyMode: Bool?
    public var ghostMode: Bool?
    public var alwaysOnline: Bool?
    /// nil when the connection block is hidden.
    public var connection: String?
    public var backgroundSince: Date?
    /// nil when the unread block is hidden.
    public var unreadCount: Int?

    public init(uploads: AlkuGramActivityTransfer?, downloads: AlkuGramActivityTransfer?, chatActivity: AlkuGramActivityChat?, spyMode: Bool?, ghostMode: Bool?, alwaysOnline: Bool?, connection: String?, backgroundSince: Date?, unreadCount: Int?) {
        self.uploads = uploads
        self.downloads = downloads
        self.chatActivity = chatActivity
        self.spyMode = spyMode
        self.ghostMode = ghostMode
        self.alwaysOnline = alwaysOnline
        self.connection = connection
        self.backgroundSince = backgroundSince
        self.unreadCount = unreadCount
    }
}

/// Deep links used by the Live Activity buttons (handled by the app before Telegram's own URL handling).
public enum AlkuGramActivityLink: String {
    case open
    case cancelUploads = "cancel-uploads"
    case stopActivity = "stop-activity"
    case toggleSpy = "toggle-spy"
    case toggleGhost = "toggle-ghost"
    case toggleOnline = "toggle-online"

    public var url: URL {
        return URL(string: "tg://alkugram/\(self.rawValue)")!
    }

    public init?(url: URL) {
        guard url.scheme == "tg", url.host == "alkugram" else {
            return nil
        }
        let path = url.path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        self.init(rawValue: path)
    }
}

#if canImport(ActivityKit)
@available(iOS 16.1, *)
public struct AlkuGramActivityAttributes: ActivityAttributes {
    public typealias ContentState = AlkuGramActivityContentState

    public init() {
    }
}
#endif
