import Foundation
import UIKit
import Display
import SwiftSignalKit
import TelegramPresentationData
import TelegramUIPreferences
import ItemListUI
import PresentationDataUtils
import AccountContext

/// Dynamic Island decoration styles, matching `AlkuGramIslandStyle` raw values in TelegramUI.
let alkuGramIslandStyles: [(value: Int, title: String, subtitle: String)] = [
    (1, "Картинка", "Аниме-глаза и надпись AlkuGram"),
    (2, "Чёрный", "Белая надпись на чёрном"),
    (3, "Неон", "Переливающаяся светящаяся обводка"),
    (4, "Градиент", "Переливающийся синий фон с надписью")
]

let alkuGramIslandFooterText = "Рисунок спрятан под островком (или «чёлкой») и виден только на скриншотах — с надписью AlkuGram, так понятно, где сделан скрин. Размер подобран под каждую модель от iPhone X до iPhone 17. В горизонтальной ориентации не показывается."

/// The style actually in effect (older builds could store 0, "off", which is no longer offered).
func alkuGramEffectiveIslandStyle(_ settings: AlkuGramSettings) -> Int {
    return settings.islandStyle == 0 ? 1 : settings.islandStyle
}

func alkuGramSetIslandStyle(_ value: Int) {
    AlkuGramSettingsStore.shared.update { settings in
        var settings = settings
        settings.islandStyle = value
        return settings
    }
}

func alkuGramSetIslandCaption(_ value: Bool) {
    AlkuGramSettingsStore.shared.update { settings in
        var settings = settings
        settings.islandCaption = value
        return settings
    }
}

private enum IslandSettingsEntry: ItemListNodeEntry {
    case header
    case style(Int, String, String, Bool)
    case caption(Bool)
    case footer

    var section: ItemListSectionId {
        return 0
    }

    var stableId: Int32 {
        switch self {
        case .header:
            return 0
        case let .style(value, _, _, _):
            return 1 + Int32(value)
        case .caption:
            return 50
        case .footer:
            return 51
        }
    }

    static func <(lhs: IslandSettingsEntry, rhs: IslandSettingsEntry) -> Bool {
        return lhs.stableId < rhs.stableId
    }

    func item(presentationData: ItemListPresentationData, arguments: Any) -> ListViewItem {
        switch self {
        case .header:
            return ItemListSectionHeaderItem(presentationData: presentationData, text: "ОФОРМЛЕНИЕ ОСТРОВКА", sectionId: self.section)
        case let .style(value, title, subtitle, checked):
            return ItemListCheckboxItem(presentationData: presentationData, systemStyle: .glass, title: title, subtitle: subtitle, style: .left, checked: checked, zeroSeparatorInsets: false, sectionId: self.section, action: {
                alkuGramSetIslandStyle(value)
            })
        case let .caption(value):
            return ItemListSwitchItem(presentationData: presentationData, systemStyle: .glass, title: "Подпись под островком", text: "Надпись AlkuGram видна и на экране, а не только на скриншотах", textColor: .primary, value: value, maximumNumberOfLines: 3, sectionId: self.section, style: .blocks, updated: { value in
                alkuGramSetIslandCaption(value)
            })
        case .footer:
            return ItemListTextItem(presentationData: presentationData, text: .plain(alkuGramIslandFooterText), sectionId: self.section)
        }
    }
}

/// "Островок" screen, opened from Settings ▸ Appearance.
public func alkuGramIslandSettingsController(context: AccountContext) -> ViewController {
    let signal = combineLatest(queue: .mainQueue(),
        context.sharedContext.presentationData,
        AlkuGramSettingsStore.shared.settings
    )
    |> map { presentationData, settings -> (ItemListControllerState, (ItemListNodeState, Any)) in
        var entries: [IslandSettingsEntry] = [.header]
        let current = alkuGramEffectiveIslandStyle(settings)
        for style in alkuGramIslandStyles {
            entries.append(.style(style.value, style.title, style.subtitle, style.value == current))
        }
        entries.append(.caption(settings.islandCaption))
        entries.append(.footer)
        let controllerState = ItemListControllerState(presentationData: ItemListPresentationData(presentationData), title: .text("Островок"), leftNavigationButton: nil, rightNavigationButton: nil, backNavigationButton: ItemListBackButton(title: presentationData.strings.Common_Back), animateChanges: false)
        let listState = ItemListNodeState(presentationData: ItemListPresentationData(presentationData), entries: entries, style: .blocks)
        return (controllerState, (listState, ()))
    }
    return ItemListController(context: context, state: signal)
}
