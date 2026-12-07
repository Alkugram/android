import Foundation
import UIKit
import Display
import SwiftSignalKit
import TelegramPresentationData
import TelegramUIPreferences
import ItemListUI
import PresentationDataUtils
import AccountContext

private enum BackgroundSettingsSection: Int32 {
    case master
    case keepAlive
    case liveActivity
    case blocks
}

private enum BackgroundSettingsEntry: ItemListNodeEntry {
    case master(Bool)
    case masterFooter
    case keepAliveHeader
    case keepAlive(Bool, Bool)
    case keepAliveFooter
    case liveActivityHeader
    case liveActivity(Bool, Bool)
    case liveActivityAlways(Bool, Bool)
    case liveActivityFooter
    case blocksHeader
    case block(Int32, WritableKeyPath<AlkuGramSettings, Bool>, String, String, Bool, Bool)
    case blocksFooter

    var section: ItemListSectionId {
        switch self {
        case .master, .masterFooter:
            return BackgroundSettingsSection.master.rawValue
        case .keepAliveHeader, .keepAlive, .keepAliveFooter:
            return BackgroundSettingsSection.keepAlive.rawValue
        case .liveActivityHeader, .liveActivity, .liveActivityAlways, .liveActivityFooter:
            return BackgroundSettingsSection.liveActivity.rawValue
        case .blocksHeader, .block, .blocksFooter:
            return BackgroundSettingsSection.blocks.rawValue
        }
    }

    var stableId: Int32 {
        switch self {
        case .master: return 0
        case .masterFooter: return 1
        case .keepAliveHeader: return 10
        case .keepAlive: return 11
        case .keepAliveFooter: return 12
        case .liveActivityHeader: return 20
        case .liveActivity: return 21
        case .liveActivityAlways: return 22
        case .liveActivityFooter: return 23
        case .blocksHeader: return 30
        case let .block(index, _, _, _, _, _): return 31 + index
        case .blocksFooter: return 99
        }
    }

    static func ==(lhs: BackgroundSettingsEntry, rhs: BackgroundSettingsEntry) -> Bool {
        switch lhs {
        case let .master(value):
            if case .master(value) = rhs { return true } else { return false }
        case let .keepAlive(value, enabled):
            if case .keepAlive(value, enabled) = rhs { return true } else { return false }
        case let .liveActivity(value, enabled):
            if case .liveActivity(value, enabled) = rhs { return true } else { return false }
        case let .liveActivityAlways(value, enabled):
            if case .liveActivityAlways(value, enabled) = rhs { return true } else { return false }
        case let .block(index, _, title, text, value, enabled):
            if case .block(index, _, title, text, value, enabled) = rhs { return true } else { return false }
        default:
            return lhs.stableId == rhs.stableId
        }
    }

    static func <(lhs: BackgroundSettingsEntry, rhs: BackgroundSettingsEntry) -> Bool {
        return lhs.stableId < rhs.stableId
    }

    func item(presentationData: ItemListPresentationData, arguments: Any) -> ListViewItem {
        let set = arguments as! (WritableKeyPath<AlkuGramSettings, Bool>, Bool) -> Void
        func toggle(_ title: String, _ text: String, _ value: Bool, _ enabled: Bool, _ keyPath: WritableKeyPath<AlkuGramSettings, Bool>) -> ListViewItem {
            return ItemListSwitchItem(presentationData: presentationData, systemStyle: .glass, title: title, text: text, textColor: .primary, value: value, enabled: enabled, maximumNumberOfLines: 3, sectionId: self.section, style: .blocks, updated: { value in
                set(keyPath, value)
            })
        }
        switch self {
        case let .master(value):
            return toggle("Фоновая активность", "Работа AlkuGram после сворачивания", value, true, \.backgroundActivityEnabled)
        case .masterFooter:
            return ItemListTextItem(presentationData: presentationData, text: .plain("Если выключить, AlkuGram засыпает сразу после сворачивания: файлы не догружаются, вечная активность и «всегда в сети» останавливаются, островок не обновляется, а сообщения, которые пришли и были удалены, пока приложение спало, не сохранятся."), sectionId: self.section)
        case .keepAliveHeader:
            return ItemListSectionHeaderItem(presentationData: presentationData, text: "РАБОТА В ФОНЕ", sectionId: self.section)
        case let .keepAlive(value, enabled):
            return toggle("Не засыпать", "Пока отправляются файлы, работает вечная активность или «всегда в сети»", value, enabled, \.keepAliveInBackground)
        case .keepAliveFooter:
            return ItemListTextItem(presentationData: presentationData, text: .plain("Приложение тихо проигрывает тишину и не мешает музыке. Немного расходует батарею, но только пока есть что отправлять или удерживать."), sectionId: self.section)
        case .liveActivityHeader:
            return ItemListSectionHeaderItem(presentationData: presentationData, text: "ОСТРОВОК И ЭКРАН БЛОКИРОВКИ", sectionId: self.section)
        case let .liveActivity(value, enabled):
            return toggle("Показывать в островке", "Прогресс и быстрые действия в Dynamic Island и на экране блокировки", value, enabled, \.liveActivityEnabled)
        case let .liveActivityAlways(value, enabled):
            return toggle("Всегда в фоне", "Иначе — только пока идёт отправка, загрузка или активность", value, enabled, \.liveActivityAlways)
        case .liveActivityFooter:
            return ItemListTextItem(presentationData: presentationData, text: .plain("Нажмите и удерживайте островок, чтобы развернуть меню с действиями."), sectionId: self.section)
        case .blocksHeader:
            return ItemListSectionHeaderItem(presentationData: presentationData, text: "ЧТО ПОКАЗЫВАТЬ", sectionId: self.section)
        case let .block(_, keyPath, title, text, value, enabled):
            return toggle(title, text, value, enabled, keyPath)
        case .blocksFooter:
            return ItemListTextItem(presentationData: presentationData, text: .plain("Блоки показываются в развёрнутом островке и на экране блокировки в этом порядке."), sectionId: self.section)
        }
    }
}

private func backgroundSettingsEntries(_ settings: AlkuGramSettings) -> [BackgroundSettingsEntry] {
    let master = settings.backgroundActivityEnabled
    let liveActivity = master && settings.liveActivityEnabled
    var entries: [BackgroundSettingsEntry] = [
        .master(master),
        .masterFooter,
        .keepAliveHeader,
        .keepAlive(settings.keepAliveInBackground, master),
        .keepAliveFooter,
        .liveActivityHeader,
        .liveActivity(settings.liveActivityEnabled, master),
        .liveActivityAlways(settings.liveActivityAlways, liveActivity),
        .liveActivityFooter,
        .blocksHeader
    ]
    let blocks: [(WritableKeyPath<AlkuGramSettings, Bool>, String, String)] = [
        (\.liveActivityUploads, "Отправка файлов", "Сколько файлов, процент, скорость, сколько осталось, «Отменить»"),
        (\.liveActivityChatActivity, "Вечная активность", "«Печатает… в чате», таймер, «Остановить»"),
        (\.liveActivityToggles, "Быстрые переключатели", "Spy-режим, невидимка, «всегда в сети»"),
        (\.liveActivityConnection, "Подключение", "В сети / подключение / обновление и время в фоне"),
        (\.liveActivityUnread, "Непрочитанные", "Общее число непрочитанных"),
        (\.liveActivityDownloads, "Скачивание файлов", "Прогресс загрузок из чатов")
    ]
    for (index, block) in blocks.enumerated() {
        entries.append(.block(Int32(index), block.0, block.1, block.2, settings[keyPath: block.0], liveActivity))
    }
    entries.append(.blocksFooter)
    return entries
}

/// "Фоновая активность" screen, opened from the main Settings list.
public func alkuGramBackgroundSettingsController(context: AccountContext) -> ViewController {
    let set: (WritableKeyPath<AlkuGramSettings, Bool>, Bool) -> Void = { keyPath, value in
        AlkuGramSettingsStore.shared.update { settings in
            var settings = settings
            settings[keyPath: keyPath] = value
            return settings
        }
    }
    let signal = combineLatest(queue: .mainQueue(),
        context.sharedContext.presentationData,
        AlkuGramSettingsStore.shared.settings
    )
    |> map { presentationData, settings -> (ItemListControllerState, (ItemListNodeState, Any)) in
        let controllerState = ItemListControllerState(presentationData: ItemListPresentationData(presentationData), title: .text("Фоновая активность"), leftNavigationButton: nil, rightNavigationButton: nil, backNavigationButton: ItemListBackButton(title: presentationData.strings.Common_Back), animateChanges: false)
        let listState = ItemListNodeState(presentationData: ItemListPresentationData(presentationData), entries: backgroundSettingsEntries(settings), style: .blocks)
        return (controllerState, (listState, set))
    }
    return ItemListController(context: context, state: signal)
}
