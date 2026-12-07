import Foundation
import UIKit
import Display
import SwiftSignalKit
import TelegramCore
import TelegramPresentationData
import ItemListUI
import PresentationDataUtils
import AccountContext
import UndoUI

private final class PluginsArguments {
    var toggle: (String, Bool) -> Void = { _, _ in }
    var open: (AlkuGramPluginInfo) -> Void = { _ in }
    var addFromClipboard: () -> Void = {}
    var addExample: (Int) -> Void = { _ in }
}

private enum PluginsEntry: ItemListNodeEntry {
    case installedHeader
    case plugin(Int32, AlkuGramPluginInfo)
    case empty
    case installedFooter
    case addHeader
    case addFromClipboard
    case example(Int32, String, Bool)
    case addFooter

    var section: ItemListSectionId {
        switch self {
        case .installedHeader, .plugin, .empty, .installedFooter:
            return 0
        case .addHeader, .addFromClipboard, .example, .addFooter:
            return 1
        }
    }

    var stableId: Int32 {
        switch self {
        case .installedHeader: return 0
        case let .plugin(index, _): return 1 + index
        case .empty: return 900
        case .installedFooter: return 901
        case .addHeader: return 1000
        case .addFromClipboard: return 1001
        case let .example(index, _, _): return 1002 + index
        case .addFooter: return 1100
        }
    }

    static func ==(lhs: PluginsEntry, rhs: PluginsEntry) -> Bool {
        switch lhs {
        case let .plugin(index, info):
            if case .plugin(index, info) = rhs { return true } else { return false }
        case let .example(index, title, installed):
            if case .example(index, title, installed) = rhs { return true } else { return false }
        default:
            return lhs.stableId == rhs.stableId
        }
    }

    static func <(lhs: PluginsEntry, rhs: PluginsEntry) -> Bool {
        return lhs.stableId < rhs.stableId
    }

    func item(presentationData: ItemListPresentationData, arguments: Any) -> ListViewItem {
        let arguments = arguments as! PluginsArguments
        switch self {
        case .installedHeader:
            return ItemListSectionHeaderItem(presentationData: presentationData, text: "УСТАНОВЛЕННЫЕ", sectionId: self.section)
        case let .plugin(_, info):
            var text = info.description
            if let error = info.lastError {
                text = "⚠️ " + error
            } else if !info.version.isEmpty {
                text = "v\(info.version)" + (text.isEmpty ? "" : " · " + text)
            }
            return ItemListSwitchItem(presentationData: presentationData, systemStyle: .glass, title: info.name, text: text, textColor: .primary, value: info.isEnabled, maximumNumberOfLines: 3, sectionId: self.section, style: .blocks, updated: { value in
                arguments.toggle(info.id, value)
            }, action: {
                arguments.open(info)
            })
        case .empty:
            return ItemListTextItem(presentationData: presentationData, text: .plain("Плагинов пока нет."), sectionId: self.section)
        case .installedFooter:
            return ItemListTextItem(presentationData: presentationData, text: .plain("Нажмите на плагин, чтобы удалить или скопировать его код. Установить .js-файл из чата: зажмите сообщение с файлом → «Установить плагин»."), sectionId: self.section)
        case .addHeader:
            return ItemListSectionHeaderItem(presentationData: presentationData, text: "ДОБАВИТЬ", sectionId: self.section)
        case .addFromClipboard:
            return ItemListActionItem(presentationData: presentationData, systemStyle: .glass, title: "Из буфера обмена", kind: .generic, alignment: .natural, sectionId: self.section, style: .blocks, action: {
                arguments.addFromClipboard()
            })
        case let .example(index, title, installed):
            return ItemListDisclosureItem(presentationData: presentationData, systemStyle: .glass, title: "Пример: \(title)", label: installed ? "Установлен" : "", sectionId: self.section, style: .blocks, action: {
                arguments.addExample(Int(index))
            })
        case .addFooter:
            return ItemListTextItem(presentationData: presentationData, text: .plain("Плагин — это JavaScript-файл с шапкой «// @name …». Он может менять текст перед отправкой, реагировать на входящие и добавлять пункты в меню сообщения. Устанавливайте только плагины, которым доверяете: они действуют от вашего имени."), sectionId: self.section)
        }
    }
}

func alkuGramPluginsController(context: AccountContext) -> ViewController {
    let manager = AlkuGramPluginManager.shared
    let arguments = PluginsArguments()
    let refresh = ValuePromise<Int>(0, ignoreRepeated: false)
    var refreshCounter = 0
    let bump: () -> Void = {
        refreshCounter += 1
        refresh.set(refreshCounter)
    }

    let signal = combineLatest(queue: .mainQueue(),
        context.sharedContext.presentationData,
        refresh.get()
    )
    |> map { presentationData, _ -> (ItemListControllerState, (ItemListNodeState, Any)) in
        let installed = manager.installedPlugins()
        var entries: [PluginsEntry] = [.installedHeader]
        if installed.isEmpty {
            entries.append(.empty)
        }
        for (index, info) in installed.enumerated() {
            entries.append(.plugin(Int32(index), info))
        }
        entries.append(.installedFooter)
        entries.append(.addHeader)
        entries.append(.addFromClipboard)
        for (index, example) in alkuGramPluginExamples.enumerated() {
            let id = AlkuGramPluginManager.parseInfo(source: example.source)?.id
            entries.append(.example(Int32(index), example.title, installed.contains(where: { $0.id == id })))
        }
        entries.append(.addFooter)
        let controllerState = ItemListControllerState(presentationData: ItemListPresentationData(presentationData), title: .text("Плагины"), leftNavigationButton: nil, rightNavigationButton: nil, backNavigationButton: ItemListBackButton(title: presentationData.strings.Common_Back), animateChanges: false)
        let listState = ItemListNodeState(presentationData: ItemListPresentationData(presentationData), entries: entries, style: .blocks)
        return (controllerState, (listState, arguments))
    }

    // Plugins load asynchronously (errors appear after evaluation), so refresh when the manager reports changes.
    let updatesDisposable = manager.pluginsUpdated.signal().start(next: { _ in
        bump()
    })
    let controller = ItemListController(context: context, state: signal |> afterDisposed {
        updatesDisposable.dispose()
    })

    let showToast: (String) -> Void = { [weak controller] text in
        let presentationData = context.sharedContext.currentPresentationData.with { $0 }
        controller?.present(UndoOverlayController(presentationData: presentationData, content: .info(title: nil, text: text, timeout: nil, customUndoText: nil), elevatedLayout: false, animateInAsReplacement: false, action: { _ in return false }), in: .current)
    }

    arguments.toggle = { id, value in
        manager.setEnabled(id: id, isEnabled: value)
        bump()
    }
    arguments.addFromClipboard = {
        guard let source = UIPasteboard.general.string, !source.isEmpty else {
            showToast("В буфере обмена нет текста")
            return
        }
        if let info = manager.install(source: source) {
            showToast("Установлен «\(info.name)»")
        } else {
            showToast("Это не плагин: нет строки «// @name …»")
        }
        bump()
    }
    arguments.addExample = { index in
        let example = alkuGramPluginExamples[index]
        if let info = manager.install(source: example.source) {
            showToast("Установлен «\(info.name)»")
        }
        bump()
    }
    arguments.open = { [weak controller] info in
        let presentationData = context.sharedContext.currentPresentationData.with { $0 }
        let actionSheet = ActionSheetController(presentationData: presentationData)
        var items: [ActionSheetItem] = [ActionSheetTextItem(title: [info.name, info.author.isEmpty ? nil : "Автор: \(info.author)", info.description.isEmpty ? nil : info.description].compactMap { $0 }.joined(separator: "\n"))]
        items.append(ActionSheetButtonItem(title: "Скопировать код", color: .accent, action: { [weak actionSheet] in
            actionSheet?.dismissAnimated()
            if let source = manager.source(id: info.id) {
                UIPasteboard.general.string = source
                showToast("Код скопирован")
            }
        }))
        items.append(ActionSheetButtonItem(title: "Удалить плагин", color: .destructive, action: { [weak actionSheet] in
            actionSheet?.dismissAnimated()
            manager.remove(id: info.id)
            bump()
        }))
        actionSheet.setItemGroups([ActionSheetItemGroup(items: items), ActionSheetItemGroup(items: [
            ActionSheetButtonItem(title: presentationData.strings.Common_Cancel, color: .accent, font: .bold, action: { [weak actionSheet] in
                actionSheet?.dismissAnimated()
            })
        ])])
        controller?.present(actionSheet, in: .window(.root))
    }
    return controller
}
