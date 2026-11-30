package dev.puklic.platform

import kotlinx.coroutines.flow.SharedFlow

data class TrayMenuItem(
    val id: String,
    val label: String,
    val enabled: Boolean = true,
    val separator: Boolean = false,
)

/** Well-known ids of the actionable tray menu entries. */
object TrayMenuIds {
    const val OPEN = "open"
    const val SETTINGS = "settings"
    const val QUIT = "quit"
}

/** Discriminated union of tray icon events. */
sealed interface TrayClickEvent {
    object LeftClick : TrayClickEvent
    object RightClick : TrayClickEvent
    object DoubleClick : TrayClickEvent
    data class MenuItemClick(val itemId: String) : TrayClickEvent
}

/** Connection health shown by the tray icon. */
enum class TrayStatus { Connected, Disconnected, Error }

/**
 * Everything the tray shows: the icon variant follows [status] and [unreadMentions], [tooltip] is the hover text and
 * [menu] the already localized context menu. Built by the app layer, rendered by the platform implementation.
 */
data class TrayState(
    val status: TrayStatus,
    val unreadMentions: Int,
    val tooltip: String,
    val menu: List<TrayMenuItem>,
)

/**
 * Desktop tray icon abstraction. Mobile platforms supply an implementation that rejects [update].
 * Implementations create the native tray lazily on the first [update] and degrade to a logged no-op when the
 * host offers no tray.
 */
interface TrayService {
    val clicks: SharedFlow<TrayClickEvent>
    fun update(state: TrayState)
    fun dispose()
}
