import Foundation
import UIKit
import JavaScriptCore
import UserNotifications
import SwiftSignalKit
import Postbox
import TelegramCore
import Display
import AccountContext
import UndoUI

/// AlkuGram plugins: JavaScript files run in JavaScriptCore, one isolated context per plugin.
/// A plugin only reaches the app through the `AlkuGram` object defined here: no file system, no keys,
/// no other accounts. Metadata comes from header comments:
///
///     // @name Команды
///     // @id commands
///     // @version 1.0
///     // @description Короткие команды в поле ввода
///     // @author AlkuGram
///
/// API: `AlkuGram.onOutgoing(fn(text, chat) -> string | false)`, `AlkuGram.onIncoming(fn(message))`,
/// `AlkuGram.addMessageAction(title, fn(message))`, `sendMessage(chatId, text, replyToId?)`,
/// `react(chatId, messageId, emoji)`, `notify(title, text)`, `toast(text)`, `copy(text)`,
/// `storage.get(key)` / `storage.set(key, value)`, `console.log(...)`.
struct AlkuGramPluginInfo: Equatable {
    var id: String
    var name: String
    var version: String
    var description: String
    var author: String
    var isEnabled: Bool
    var lastError: String?
}

private final class LoadedPlugin {
    let info: AlkuGramPluginInfo
    let context: JSContext
    var outgoing: [JSValue] = []
    var incoming: [JSValue] = []
    var actions: [(title: String, handler: JSValue)] = []

    init(info: AlkuGramPluginInfo, context: JSContext) {
        self.info = info
        self.context = context
    }
}

final class AlkuGramPluginManager {
    static let shared = AlkuGramPluginManager()

    /// All JavaScript runs here. Native calls made by plugins hop to the main queue asynchronously,
    /// so the synchronous outgoing hook (called from the main queue) can never deadlock.
    private let jsQueue = DispatchQueue(label: "AlkuGramPlugins")
    private var loaded: [String: LoadedPlugin] = [:]
    private var errors: [String: String] = [:]
    private weak var accountContext: AccountContext?
    private var incomingDisposable: Disposable?
    private var contextDisposable: Disposable?

    let pluginsUpdated = ValuePipe<Void>()

    private let enabledKey = "alkugram.plugins.enabled"
    private let storageKeyPrefix = "alkugram.plugins.storage."

    private init() {
    }

    // MARK: - Files

    private var directory: URL {
        let base = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let url = base.appendingPathComponent("alkugram-plugins", isDirectory: true)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private func fileUrl(id: String) -> URL {
        return self.directory.appendingPathComponent("\(id).js")
    }

    private var enabledIds: Set<String> {
        get {
            return Set(UserDefaults.standard.stringArray(forKey: self.enabledKey) ?? [])
        }
        set {
            UserDefaults.standard.set(Array(newValue), forKey: self.enabledKey)
        }
    }

    static func parseInfo(source: String) -> AlkuGramPluginInfo? {
        var fields: [String: String] = [:]
        for line in source.split(separator: "\n", omittingEmptySubsequences: false).prefix(40) {
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            guard trimmed.hasPrefix("//") else {
                continue
            }
            let body = trimmed.dropFirst(2).trimmingCharacters(in: .whitespaces)
            guard body.hasPrefix("@"), let space = body.firstIndex(of: " ") else {
                continue
            }
            let key = String(body[body.index(after: body.startIndex) ..< space])
            fields[key] = body[space...].trimmingCharacters(in: .whitespaces)
        }
        guard let name = fields["name"], !name.isEmpty else {
            return nil
        }
        var id = fields["id"] ?? name
        id = id.lowercased().map { $0.isLetter || $0.isNumber ? $0 : "-" }.reduce("") { $0 + String($1) }
        if id.isEmpty {
            id = "plugin-\(abs(name.hashValue))"
        }
        return AlkuGramPluginInfo(id: id, name: name, version: fields["version"] ?? "1.0", description: fields["description"] ?? "", author: fields["author"] ?? "", isEnabled: false, lastError: nil)
    }

    func installedPlugins() -> [AlkuGramPluginInfo] {
        let enabled = self.enabledIds
        let files = (try? FileManager.default.contentsOfDirectory(at: self.directory, includingPropertiesForKeys: nil)) ?? []
        var result: [AlkuGramPluginInfo] = []
        for url in files where url.pathExtension == "js" {
            guard let source = try? String(contentsOf: url, encoding: .utf8), var info = AlkuGramPluginManager.parseInfo(source: source) else {
                continue
            }
            info.id = url.deletingPathExtension().lastPathComponent
            info.isEnabled = enabled.contains(info.id)
            info.lastError = self.jsQueue.sync { self.errors[info.id] }
            result.append(info)
        }
        return result.sorted(by: { $0.name.lowercased() < $1.name.lowercased() })
    }

    /// Installs (or replaces) a plugin and enables it. Returns the parsed info, or nil for a file without `@name`.
    @discardableResult
    func install(source: String) -> AlkuGramPluginInfo? {
        guard let info = AlkuGramPluginManager.parseInfo(source: source) else {
            return nil
        }
        do {
            try source.write(to: self.fileUrl(id: info.id), atomically: true, encoding: .utf8)
        } catch {
            return nil
        }
        var enabled = self.enabledIds
        enabled.insert(info.id)
        self.enabledIds = enabled
        self.reload(id: info.id)
        return info
    }

    func remove(id: String) {
        try? FileManager.default.removeItem(at: self.fileUrl(id: id))
        var enabled = self.enabledIds
        enabled.remove(id)
        self.enabledIds = enabled
        UserDefaults.standard.removeObject(forKey: self.storageKeyPrefix + id)
        self.reload(id: id)
    }

    func setEnabled(id: String, isEnabled: Bool) {
        var enabled = self.enabledIds
        if isEnabled {
            enabled.insert(id)
        } else {
            enabled.remove(id)
        }
        self.enabledIds = enabled
        self.reload(id: id)
    }

    func source(id: String) -> String? {
        return try? String(contentsOf: self.fileUrl(id: id), encoding: .utf8)
    }

    // MARK: - Lifecycle

    func setup(primaryContext: Signal<AccountContext?, NoError>) {
        self.contextDisposable = (primaryContext |> deliverOnMainQueue).start(next: { [weak self] context in
            guard let self else {
                return
            }
            self.accountContext = context
            self.incomingDisposable?.dispose()
            self.incomingDisposable = nil
            if let context {
                self.incomingDisposable = (context.account.stateManager.notificationMessages
                |> deliverOnMainQueue).start(next: { [weak self] batches in
                    guard let self else {
                        return
                    }
                    for (messages, _, _, _) in batches {
                        for message in messages where message.flags.contains(.Incoming) {
                            self.dispatchIncoming(message)
                        }
                    }
                })
            }
        })
        for info in self.installedPlugins() where info.isEnabled {
            self.reload(id: info.id)
        }
    }

    private func reload(id: String) {
        let enabled = self.enabledIds.contains(id)
        let source = enabled ? self.source(id: id) : nil
        self.jsQueue.async {
            self.loaded.removeValue(forKey: id)
            self.errors.removeValue(forKey: id)
            if let source, var info = AlkuGramPluginManager.parseInfo(source: source) {
                info.id = id
                info.isEnabled = true
                let plugin = LoadedPlugin(info: info, context: JSContext())
                self.installAPI(plugin: plugin)
                plugin.context.evaluateScript(source)
                if self.errors[id] == nil {
                    self.loaded[id] = plugin
                }
            }
            DispatchQueue.main.async {
                self.pluginsUpdated.putNext(Void())
            }
        }
    }

    // MARK: - API exposed to JavaScript

    private func installAPI(plugin: LoadedPlugin) {
        let context = plugin.context
        let id = plugin.info.id
        context.exceptionHandler = { [weak self] _, exception in
            let text = exception?.toString() ?? "Ошибка"
            self?.errors[id] = text
            Logger.shared.log("AlkuGramPlugins", "\(id): \(text)")
        }

        let api = JSValue(newObjectIn: context)!

        let onOutgoing: @convention(block) (JSValue) -> Void = { [weak plugin] fn in
            plugin?.outgoing.append(fn)
        }
        let onIncoming: @convention(block) (JSValue) -> Void = { [weak plugin] fn in
            plugin?.incoming.append(fn)
        }
        let addMessageAction: @convention(block) (String, JSValue) -> Void = { [weak plugin] title, fn in
            plugin?.actions.append((title, fn))
        }
        let sendMessage: @convention(block) (JSValue, String, JSValue) -> Void = { [weak self] chatId, text, replyTo in
            let peerValue = chatId.toNumber().int64Value
            let replyValue = replyTo.isNumber ? replyTo.toInt32() : nil
            DispatchQueue.main.async {
                self?.sendMessage(peerValue: peerValue, text: text, replyToId: replyValue)
            }
        }
        let react: @convention(block) (JSValue, JSValue, String) -> Void = { [weak self] chatId, messageId, emoji in
            let peerValue = chatId.toNumber().int64Value
            let messageValue = messageId.toInt32()
            DispatchQueue.main.async {
                self?.react(peerValue: peerValue, messageId: messageValue, emoji: emoji)
            }
        }
        let notify: @convention(block) (String, String) -> Void = { title, text in
            let content = UNMutableNotificationContent()
            content.title = title
            content.body = text
            content.sound = .default
            UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "alkugram-plugin-\(UUID().uuidString)", content: content, trigger: nil))
        }
        let toast: @convention(block) (String) -> Void = { [weak self] text in
            DispatchQueue.main.async {
                self?.showToast(text)
            }
        }
        let copy: @convention(block) (String) -> Void = { text in
            DispatchQueue.main.async {
                UIPasteboard.general.string = text
            }
        }
        api.setObject(onOutgoing, forKeyedSubscript: "onOutgoing" as NSString)
        api.setObject(onIncoming, forKeyedSubscript: "onIncoming" as NSString)
        api.setObject(addMessageAction, forKeyedSubscript: "addMessageAction" as NSString)
        api.setObject(sendMessage, forKeyedSubscript: "sendMessage" as NSString)
        api.setObject(react, forKeyedSubscript: "react" as NSString)
        api.setObject(notify, forKeyedSubscript: "notify" as NSString)
        api.setObject(toast, forKeyedSubscript: "toast" as NSString)
        api.setObject(copy, forKeyedSubscript: "copy" as NSString)

        let storageKey = self.storageKeyPrefix + id
        let storage = JSValue(newObjectIn: context)!
        let storageGet: @convention(block) (String) -> Any? = { key in
            return (UserDefaults.standard.dictionary(forKey: storageKey) ?? [:])[key]
        }
        let storageSet: @convention(block) (String, JSValue) -> Void = { key, value in
            var dict = UserDefaults.standard.dictionary(forKey: storageKey) ?? [:]
            if value.isUndefined || value.isNull {
                dict.removeValue(forKey: key)
            } else if let object = value.toObject() {
                dict[key] = object
            }
            UserDefaults.standard.set(dict, forKey: storageKey)
        }
        storage.setObject(storageGet, forKeyedSubscript: "get" as NSString)
        storage.setObject(storageSet, forKeyedSubscript: "set" as NSString)
        api.setObject(storage, forKeyedSubscript: "storage" as NSString)

        context.setObject(api, forKeyedSubscript: "AlkuGram" as NSString)

        let log: @convention(block) () -> Void = {
            let args = JSContext.currentArguments()?.compactMap { ($0 as? JSValue)?.toString() } ?? []
            Logger.shared.log("AlkuGramPlugins", "\(id): \(args.joined(separator: " "))")
        }
        let console = JSValue(newObjectIn: context)!
        console.setObject(log, forKeyedSubscript: "log" as NSString)
        context.setObject(console, forKeyedSubscript: "console" as NSString)
    }

    // MARK: - Hooks

    private func messageObject(_ message: Message, in context: JSContext) -> JSValue {
        let object = JSValue(newObjectIn: context)!
        object.setObject(NSNumber(value: message.id.id), forKeyedSubscript: "id" as NSString)
        object.setObject(NSNumber(value: message.id.peerId.toInt64()), forKeyedSubscript: "chatId" as NSString)
        var text = message.text
        if text.isEmpty, let richText = message.attributes.first(where: { $0 is RichTextMessageAttribute }) as? RichTextMessageAttribute {
            text = richText.instantPage.plainText
        }
        object.setObject(text, forKeyedSubscript: "text" as NSString)
        object.setObject(!message.flags.contains(.Incoming), forKeyedSubscript: "outgoing" as NSString)
        object.setObject(NSNumber(value: message.timestamp), forKeyedSubscript: "date" as NSString)
        if let peer = message.peers[message.id.peerId] {
            object.setObject(EnginePeer(peer).debugDisplayTitle, forKeyedSubscript: "chatTitle" as NSString)
            object.setObject(peer is TelegramUser, forKeyedSubscript: "isPrivate" as NSString)
        }
        if let author = message.author {
            object.setObject(NSNumber(value: author.id.toInt64()), forKeyedSubscript: "fromId" as NSString)
            object.setObject(EnginePeer(author).debugDisplayTitle, forKeyedSubscript: "fromName" as NSString)
        }
        return object
    }

    /// Runs every enabled plugin's outgoing handler over the text. Returns nil when a plugin cancels sending.
    func processOutgoing(text: String, chatId: Int64, chatTitle: String) -> String? {
        if self.jsQueue.sync(execute: { self.loaded.values.allSatisfy { $0.outgoing.isEmpty } }) {
            return text
        }
        return self.jsQueue.sync { () -> String? in
            var current = text
            for plugin in self.loaded.values.sorted(by: { $0.info.id < $1.info.id }) {
                for handler in plugin.outgoing {
                    let chat = JSValue(newObjectIn: plugin.context)!
                    chat.setObject(NSNumber(value: chatId), forKeyedSubscript: "id" as NSString)
                    chat.setObject(chatTitle, forKeyedSubscript: "title" as NSString)
                    guard let result = handler.call(withArguments: [current, chat]) else {
                        continue
                    }
                    if result.isBoolean && !result.toBool() {
                        return nil
                    }
                    if result.isString, let string = result.toString() {
                        current = string
                    }
                }
            }
            return current
        }
    }

    private func dispatchIncoming(_ message: Message) {
        self.jsQueue.async {
            for plugin in self.loaded.values where !plugin.incoming.isEmpty {
                let object = self.messageObject(message, in: plugin.context)
                for handler in plugin.incoming {
                    handler.call(withArguments: [object])
                }
            }
        }
    }

    func messageActions() -> [(title: String, run: (Message) -> Void)] {
        return self.jsQueue.sync {
            var result: [(title: String, run: (Message) -> Void)] = []
            for plugin in self.loaded.values.sorted(by: { $0.info.id < $1.info.id }) {
                for action in plugin.actions {
                    let handler = action.handler
                    result.append((action.title, { [weak self] message in
                        guard let self else {
                            return
                        }
                        self.jsQueue.async {
                            handler.call(withArguments: [self.messageObject(message, in: plugin.context)])
                        }
                    }))
                }
            }
            return result
        }
    }

    // MARK: - Native actions

    private func sendMessage(peerValue: Int64, text: String, replyToId: Int32?) {
        guard let context = self.accountContext, !text.isEmpty else {
            return
        }
        let peerId = PeerId(peerValue)
        let reply = replyToId.flatMap { EngineMessageReplySubject(messageId: MessageId(peerId: peerId, namespace: Namespaces.Message.Cloud, id: $0), quote: nil, innerSubject: nil) }
        let _ = enqueueMessages(account: context.account, peerId: peerId, messages: [.message(text: text, attributes: [], inlineStickers: [:], mediaReference: nil, threadId: nil, replyToMessageId: reply, replyToStoryId: nil, localGroupingKey: nil, correlationId: nil, bubbleUpEmojiOrStickersets: [])]).start()
    }

    private func react(peerValue: Int64, messageId: Int32, emoji: String) {
        guard let context = self.accountContext else {
            return
        }
        let id = MessageId(peerId: PeerId(peerValue), namespace: Namespaces.Message.Cloud, id: messageId)
        context.engine.messages.setMessageReactions(ids: [id], reactions: emoji.isEmpty ? [] : [.builtin(emoji)])
    }

    private func showToast(_ text: String) {
        guard let context = self.accountContext else {
            return
        }
        let presentationData = context.sharedContext.currentPresentationData.with { $0 }
        context.sharedContext.mainWindow?.present(UndoOverlayController(presentationData: presentationData, content: .info(title: nil, text: text, timeout: nil, customUndoText: nil), elevatedLayout: false, animateInAsReplacement: false, action: { _ in return false }), on: .root)
    }
}

/// Plugin examples shown in the plugins menu.
let alkuGramPluginExamples: [(title: String, source: String)] = [
    ("Команды", """
    // @name Команды
    // @id commands
    // @version 1.0
    // @description .shrug, .calc 2+2, .upper текст, .rev текст в поле ввода
    // @author AlkuGram

    AlkuGram.onOutgoing(function (text) {
      if (text === ".shrug") return "¯\\\\_(ツ)_/¯";
      if (text.startsWith(".calc ")) {
        var expr = text.slice(6);
        if (!/^[0-9+\\-*/(). ,%]+$/.test(expr)) return text;
        try { return expr + " = " + Function("return (" + expr + ")")(); } catch (e) { return text; }
      }
      if (text.startsWith(".upper ")) return text.slice(7).toUpperCase();
      if (text.startsWith(".rev ")) return text.slice(5).split("").reverse().join("");
      return text;
    });
    """),
    ("Ключевые слова", """
    // @name Ключевые слова
    // @id keywords
    // @version 1.0
    // @description Уведомление, если во входящем есть «срочно» или ваше имя; пункт «Сколько символов»
    // @author AlkuGram

    var words = ["срочно", "urgent"];

    AlkuGram.onIncoming(function (m) {
      var text = (m.text || "").toLowerCase();
      for (var i = 0; i < words.length; i++) {
        if (text.indexOf(words[i]) !== -1) {
          AlkuGram.notify("⚡️ " + (m.chatTitle || "Сообщение"), (m.fromName ? m.fromName + ": " : "") + m.text);
          return;
        }
      }
    });

    AlkuGram.addMessageAction("Сколько символов", function (m) {
      var text = m.text || "";
      var words = text.trim() ? text.trim().split(/\\s+/).length : 0;
      AlkuGram.toast(text.length + " символов, " + words + " слов");
    });
    """)
]
