// AlkuGram: a Java-facing entry point to WidgetHost for TMessagesProj (Java 8 code, no Kotlin default arguments).
// Not part of Telegram's widget-sandbox.

package org.telegram.widgetsandbox

import android.content.Context

object AlkuWidgets {

    /** What the widget asks of the client, already checked by WidgetHost (main thread). */
    interface Listener {
        /** The document's height in dp (50…600) changed. */
        fun onHeight(heightDp: Double)
        /** `TelegramWidget.openLink` (an https: page, confirm with the full URL) or `openTelegramLink` (t.me links). */
        fun onOpenLink(url: String, telegram: Boolean)
        /** `kind`: impact | notification | selection. */
        fun onHaptic(kind: String, value: String?)
        fun onCopyText(text: String)
        /** The full new content of "local" or "session" Web Storage. */
        fun onStorage(area: String, values: Map<String, String>)
    }

    class Params {
        @JvmField var widthDp: Double = 360.0
        @JvmField var dark: Boolean = false
        @JvmField var themeParams: Map<String, String> = emptyMap()
        @JvmField var locale: String = SdkPolicy.DEFAULT_LOCALE
        @JvmField var chatData: String? = null
        @JvmField var publicData: String? = null
        @JvmField var isCopy: Boolean = false
        @JvmField var canQuery: Boolean = false
        @JvmField var backgroundQuery: Boolean = false
        @JvmField var chatType: String? = null
        /** 0: no viewer. */
        @JvmField var viewerId: Long = 0
        @JvmField var viewerFirstName: String? = null
        @JvmField var viewerLastName: String? = null
        @JvmField var viewerUsername: String? = null
        @JvmField var viewerPremium: Boolean = false
        @JvmField var localStorage: Map<String, String> = emptyMap()
        @JvmField var sessionStorage: Map<String, String> = emptyMap()
        /** The message time band over the bottom of the widget, and the corner it takes. */
        @JvmField var safeBottomDp: Double = 0.0
        @JvmField var safeCornerRightDp: Double = 0.0
        @JvmField var stoppedLabel: String = "Widget stopped"
    }

    @JvmStatic
    fun isSupported(): Boolean = android.os.Build.VERSION.SDK_INT >= 26

    @JvmStatic
    fun create(context: Context, html: String, p: Params, listener: Listener): WidgetHost {
        val viewer = if (p.viewerId > 0) WidgetViewer(p.viewerId, p.viewerFirstName, p.viewerLastName, p.viewerUsername, p.viewerPremium) else null
        val options = WidgetHost.Options(
            pools = true,
            locale = p.locale,
            storage = WidgetStorage(p.localStorage, p.sessionStorage),
            data = WidgetData(p.chatData, p.publicData),
            context = WidgetContext(
                isCopy = p.isCopy,
                canQuery = p.canQuery,
                backgroundQuery = p.backgroundQuery,
                chatType = p.chatType,
                viewer = viewer,
            ),
            contentSafeArea = WidgetContentSafeArea(bottom = p.safeBottomDp, cornerRight = p.safeCornerRightDp),
            stoppedLabel = p.stoppedLabel,
        )
        val theme = WidgetTheme(colorScheme = if (p.dark) "dark" else "light", params = p.themeParams)
        val host = WidgetHost(context, html, theme, p.widthDp, options)
        var lastHeight = 0.0
        host.onChange = { d ->
            if (d.height > 0 && d.height != lastHeight) {
                lastHeight = d.height
                listener.onHeight(d.height)
            }
        }
        host.onAction = { action ->
            when (action) {
                is WidgetAction.OpenLink -> listener.onOpenLink(action.url, false)
                is WidgetAction.OpenTelegramLink -> listener.onOpenLink(action.url, true)
                is WidgetAction.Haptic -> listener.onHaptic(action.kind, action.value)
                else -> {}
            }
        }
        host.onCopyText = { text -> listener.onCopyText(text) }
        host.onStorageCommit = { area, values -> listener.onStorage(area, values) }
        return host
    }

    @JvmStatic
    fun setTheme(host: WidgetHost, dark: Boolean, themeParams: Map<String, String>) {
        host.setTheme(WidgetTheme(colorScheme = if (dark) "dark" else "light", params = themeParams))
    }
}
