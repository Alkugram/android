import Foundation
import UIKit
import Display
import SwiftSignalKit
import TelegramCore
import TelegramPresentationData
import TelegramUIPreferences
import ItemListUI
import PresentationDataUtils
import AccountContext

private final class AlkuGramSettingsControllerArguments {
    let toggle: (WritableKeyPath<AlkuGramSettings, Bool>, Bool) -> Void
    let setIslandStyle: (Int) -> Void
    var openMentionBotsLimit: () -> Void = {}
    var openPlugins: () -> Void = {}

    init(toggle: @escaping (WritableKeyPath<AlkuGramSettings, Bool>, Bool) -> Void, setIslandStyle: @escaping (Int) -> Void) {
        self.toggle = toggle
        self.setIslandStyle = setIslandStyle
    }
}

private enum AlkuGramSettingsSection: Int32 {
    case privacy
    case chats
    case appearance
    case island
}

private enum AlkuGramToggle: Int32, CaseIterable {
    case spyMode
    case ghostMode
    case alwaysOnline
    case unreadCountOnAvatars
    case showSecondsInTime
    case showDeletedMark
    case dimDeletedMessages
    case showEditedMark
    case showEditHistory
    case hideGroupAvatars
    case hideStories
    case buttonContextMenu
    case hideAds
    case islandCaption
    case keepAliveInBackground
    case hideWallet
    case trackBotMessages

    var keyPath: WritableKeyPath<AlkuGramSettings, Bool> {
        switch self {
        case .spyMode: return \.spyMode
        case .ghostMode: return \.ghostMode
        case .alwaysOnline: return \.alwaysOnline
        case .unreadCountOnAvatars: return \.unreadCountOnAvatars
        case .showSecondsInTime: return \.showSecondsInTime
        case .showDeletedMark: return \.showDeletedMark
        case .dimDeletedMessages: return \.dimDeletedMessages
        case .showEditedMark: return \.showEditedMark
        case .showEditHistory: return \.showEditHistory
        case .hideGroupAvatars: return \.hideGroupAvatars
        case .hideStories: return \.hideStories
        case .buttonContextMenu: return \.buttonContextMenu
        case .hideAds: return \.hideAds
        case .islandCaption: return \.islandCaption
        case .keepAliveInBackground: return \.keepAliveInBackground
        case .hideWallet: return \.hideWallet
        case .trackBotMessages: return \.trackBotMessages
        }
    }

    var section: AlkuGramSettingsSection {
        switch self {
        case .spyMode, .ghostMode, .alwaysOnline:
            return .privacy
        case .keepAliveInBackground:
            return .island
        case .unreadCountOnAvatars, .buttonContextMenu, .hideAds, .trackBotMessages:
            return .chats
        case .islandCaption:
            return .island
        case .showSecondsInTime, .showDeletedMark, .dimDeletedMessages, .showEditedMark, .showEditHistory, .hideGroupAvatars, .hideStories, .hideWallet:
            return .appearance
        }
    }

    var title: String {
        switch self {
        case .spyMode: return "Spy-режим"
        case .ghostMode: return "Режим невидимки"
        case .alwaysOnline: return "Всегда в сети"
        case .unreadCountOnAvatars: return "Непрочитанные на аватарках"
        case .showSecondsInTime: return "Секунды во времени"
        case .showDeletedMark: return "Значок 🗑 у удалённых"
        case .dimDeletedMessages: return "Полупрозрачные удалённые"
        case .showEditedMark: return "Значок ✏️ у изменённых"
        case .showEditHistory: return "История правок"
        case .hideGroupAvatars: return "Скрыть аватарки в группах"
        case .hideStories: return "Скрыть истории"
        case .buttonContextMenu: return "Меню у кнопок ботов"
        case .hideAds: return "Отключить рекламу"
        case .islandCaption: return "Подпись под островком"
        case .keepAliveInBackground: return "Работа в фоне"
        case .hideWallet: return "Скрыть Wallet"
        case .trackBotMessages: return "Правки и удаления у ботов"
        }
    }

    var text: String {
        switch self {
        case .spyMode: return "Открывать чаты, не отмечая сообщения прочитанными"
        case .ghostMode: return "Не показывать «в сети» — видно «был(а) … назад»"
        case .alwaysOnline: return "Оставаться «в сети», пока приложение работает, в том числе в фоне"
        case .unreadCountOnAvatars: return "Счётчик непрочитанных личных сообщений от участника под его аватаркой"
        case .showSecondsInTime: return "Время сообщений с точностью до секунды"
        case .showDeletedMark: return "Отмечать сообщения, которые собеседник удалил"
        case .dimDeletedMessages: return "Рисовать удалённые сообщения приглушённо"
        case .showEditedMark: return "Отмечать изменённые сообщения значком"
        case .showEditHistory: return "Показывать прежние версии текста зачёркнутыми"
        case .hideGroupAvatars: return "Не показывать аватарки отправителей рядом с сообщениями"
        case .hideStories: return "Убрать истории над списком чатов"
        case .buttonContextMenu: return "Зажатие кнопки под сообщением: меню со значением кнопки и копированием. Выкл. — прежний вид"
        case .hideAds: return "Спонсорские сообщения в каналах, реклама в видео и в поиске — даже без Premium"
        case .islandCaption: return "Надпись AlkuGram видна и на экране, а не только на скриншотах"
        case .keepAliveInBackground: return "Не засыпать в фоне, пока отправляются файлы, работает вечная активность или «всегда в сети». Немного расходует батарею"
        case .hideWallet: return "Убрать пункт Wallet из списка настроек"
        case .trackBotMessages: return "Сохранять историю правок и удалённые сообщения ботов. Выкл. — у ботов как в обычном Telegram"
        }
    }
}

private enum AlkuGramSettingsEntry: ItemListNodeEntry {
    case header(AlkuGramSettingsSection, String)
    case toggle(AlkuGramToggle, Bool)
    case footer(AlkuGramSettingsSection, String)
    case islandStyle(Int, String, String, Bool)
    case mentionBotsLimit(Int)
    case plugins

    var section: ItemListSectionId {
        switch self {
        case let .header(section, _), let .footer(section, _):
            return section.rawValue
        case let .toggle(toggle, _):
            return toggle.section.rawValue
        case .islandStyle:
            return AlkuGramSettingsSection.island.rawValue
        case .mentionBotsLimit:
            return AlkuGramSettingsSection.chats.rawValue
        case .plugins:
            return 100
        }
    }

    var stableId: Int32 {
        switch self {
        case let .header(section, _):
            return section.rawValue * 100
        case let .toggle(toggle, _):
            return toggle.section.rawValue * 100 + 1 + toggle.rawValue
        case let .footer(section, _):
            return section.rawValue * 100 + 99
        case let .islandStyle(value, _, _, _):
            return AlkuGramSettingsSection.island.rawValue * 100 + 1 + Int32(value)
        case .mentionBotsLimit:
            return AlkuGramSettingsSection.chats.rawValue * 100 + 90
        case .plugins:
            return -1
        }
    }

    static func <(lhs: AlkuGramSettingsEntry, rhs: AlkuGramSettingsEntry) -> Bool {
        return lhs.stableId < rhs.stableId
    }

    func item(presentationData: ItemListPresentationData, arguments: Any) -> ListViewItem {
        let arguments = arguments as! AlkuGramSettingsControllerArguments
        switch self {
        case let .header(_, text):
            return ItemListSectionHeaderItem(presentationData: presentationData, text: text, sectionId: self.section)
        case let .toggle(toggle, value):
            return ItemListSwitchItem(presentationData: presentationData, systemStyle: .glass, title: toggle.title, text: toggle.text, textColor: .primary, value: value, maximumNumberOfLines: 3, sectionId: self.section, style: .blocks, updated: { value in
                arguments.toggle(toggle.keyPath, value)
            })
        case let .footer(_, text):
            return ItemListTextItem(presentationData: presentationData, text: .plain(text), sectionId: self.section)
        case let .islandStyle(value, title, subtitle, checked):
            return ItemListCheckboxItem(presentationData: presentationData, systemStyle: .glass, title: title, subtitle: subtitle, style: .left, checked: checked, zeroSeparatorInsets: false, sectionId: self.section, action: {
                arguments.setIslandStyle(value)
            })
        case .plugins:
            return ItemListDisclosureItem(presentationData: presentationData, systemStyle: .glass, title: "Плагины", label: "", sectionId: self.section, style: .blocks, action: {
                arguments.openPlugins()
            })
        case let .mentionBotsLimit(value):
            return ItemListDisclosureItem(presentationData: presentationData, systemStyle: .glass, title: "Инлайн-боты при вводе @", label: value == 0 ? "Не показывать" : "\(value)", additionalDetailLabel: "Сколько недавних ботов показывать над участниками", sectionId: self.section, style: .blocks, action: {
                arguments.openMentionBotsLimit()
            })
        }
    }
}

private func alkuGramSettingsEntries(settings: AlkuGramSettings) -> [AlkuGramSettingsEntry] {
    var entries: [AlkuGramSettingsEntry] = []
    if alkuGramPluginsControllerFactory != nil {
        entries.append(.plugins)
    }
    let sections: [(AlkuGramSettingsSection, String, String)] = [
        (.privacy, "КОНФИДЕНЦИАЛЬНОСТЬ", "Настройки хранятся только на этом устройстве. Отправка своего сообщения в чат по-прежнему отмечает его прочитанным на сервере."),
        (.chats, "ЧАТЫ", "В группах на аватарке участника показывается, сколько его сообщений в личном чате с вами вы ещё не прочитали. Долгое нажатие на кнопку отправки → «Отправить несколько раз» повторяет сообщение с заданным интервалом."),
        (.appearance, "ОФОРМЛЕНИЕ", "Прозрачность пузырей и жидкое стекло — в Настройки ▸ Оформление ▸ Сообщения. Изменения применяются к сообщениям при следующей отрисовке чата.")
    ]
    for (section, header, footer) in sections {
        entries.append(.header(section, header))
        for toggle in AlkuGramToggle.allCases where toggle.section == section && section != .island {
            entries.append(.toggle(toggle, settings[keyPath: toggle.keyPath]))
        }
        if section == .chats {
            entries.append(.mentionBotsLimit(settings.mentionInlineBotsLimit))
        }
        entries.append(.footer(section, footer))
    }
    entries.append(.header(.island, "ДИНАМИЧЕСКИЙ ОСТРОВОК"))
    for style in alkuGramIslandStyles {
        entries.append(.islandStyle(style.value, style.title, style.subtitle, alkuGramEffectiveIslandStyle(settings) == style.value))
    }
    entries.append(.toggle(.islandCaption, settings.islandCaption))
    entries.append(.footer(.island, alkuGramIslandFooterText))
    return entries
}

/// "Версия 12.9.2 · сборка 7" — the build number is sequential (Make.py `--buildNumber=auto`), so installs are distinguishable.
private func alkuGramVersionString() -> String {
    let info = Bundle.main.infoDictionary
    let version = info?["CFBundleShortVersionString"] as? String ?? "?"
    let build = info?["CFBundleVersion"] as? String ?? "?"
    return "Версия \(version) · сборка \(build)"
}

/// Set by TelegramUI (which owns the plugin engine) at startup.
public var alkuGramPluginsControllerFactory: ((AccountContext) -> ViewController)?

public func alkuGramSettingsController(context: AccountContext) -> ViewController {
    let arguments = AlkuGramSettingsControllerArguments(toggle: { keyPath, value in
        AlkuGramSettingsStore.shared.update { settings in
            var settings = settings
            settings[keyPath: keyPath] = value
            return settings
        }
    }, setIslandStyle: { value in
        alkuGramSetIslandStyle(value)
    })

    let signal = combineLatest(queue: .mainQueue(),
        context.sharedContext.presentationData,
        AlkuGramSettingsStore.shared.settings
    )
    |> map { presentationData, settings -> (ItemListControllerState, (ItemListNodeState, Any)) in
        let headerItem = AlkuGramSettingsHeaderItem(theme: presentationData.theme, title: "AlkuGram", text: alkuGramVersionString())
        let controllerState = ItemListControllerState(presentationData: ItemListPresentationData(presentationData), title: .text(""), leftNavigationButton: nil, rightNavigationButton: nil, backNavigationButton: ItemListBackButton(title: presentationData.strings.Common_Back), animateChanges: true)
        let listState = ItemListNodeState(presentationData: ItemListPresentationData(presentationData), entries: alkuGramSettingsEntries(settings: settings), style: .blocks, headerItem: headerItem)
        return (controllerState, (listState, arguments))
    }

    let controller = ItemListController(context: context, state: signal)
    arguments.openPlugins = { [weak controller] in
        if let factory = alkuGramPluginsControllerFactory {
            (controller?.navigationController as? NavigationController)?.pushViewController(factory(context))
        }
    }
    arguments.openMentionBotsLimit = { [weak controller] in
        let presentationData = context.sharedContext.currentPresentationData.with { $0 }
        let actionSheet = ActionSheetController(presentationData: presentationData)
        var items: [ActionSheetItem] = [ActionSheetTextItem(title: "Сколько недавних инлайн-ботов показывать, когда в поле ввода только «@». Если начать набирать имя, подходящие боты найдутся все.")]
        for value in [0, 1, 2, 3, 5, 10] {
            items.append(ActionSheetButtonItem(title: value == 0 ? "Не показывать" : "\(value)", color: .accent, action: { [weak actionSheet] in
                actionSheet?.dismissAnimated()
                AlkuGramSettingsStore.shared.update { settings in
                    var settings = settings
                    settings.mentionInlineBotsLimit = value
                    return settings
                }
            }))
        }
        actionSheet.setItemGroups([ActionSheetItemGroup(items: items), ActionSheetItemGroup(items: [
            ActionSheetButtonItem(title: presentationData.strings.Common_Cancel, color: .accent, font: .bold, action: { [weak actionSheet] in
                actionSheet?.dismissAnimated()
            })
        ])])
        controller?.present(actionSheet, in: .window(.root))
    }
    return controller
}

/// AlkuGram: replaces story subscriptions with an empty list while "hide stories" is on.
func alkuGramFilterStorySubscriptions(_ signal: Signal<EngineStorySubscriptions, NoError>) -> Signal<EngineStorySubscriptions, NoError> {
    return combineLatest(
        signal,
        AlkuGramSettingsStore.shared.settings
        |> map { $0.hideStories }
        |> distinctUntilChanged
    )
    |> map { subscriptions, hideStories -> EngineStorySubscriptions in
        if hideStories {
            return EngineStorySubscriptions(accountItem: nil, items: [], hasMoreToken: nil)
        }
        return subscriptions
    }
}
