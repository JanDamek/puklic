package dev.puklic.platform.windows

import co.touchlab.kermit.Logger
import dev.puklic.platform.TrayClickEvent
import dev.puklic.platform.TrayMenuItem
import dev.puklic.platform.TrayService
import dev.puklic.platform.TrayState
import dev.puklic.platform.tray.TrayIconRenderer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.awt.GraphicsEnvironment
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent

private const val LOG_TAG = "WindowsTrayService"
private const val CLICK_BUFFER = 16
private const val DEFAULT_TOOLTIP = "Puklic"

/** Whether the process can show an AWT [SystemTray] at all. Test seam: headless runs have none. */
interface WindowsTrayEnvironment {
    fun trayAvailable(): Boolean

    object System : WindowsTrayEnvironment {
        override fun trayAvailable(): Boolean = !GraphicsEnvironment.isHeadless() && SystemTray.isSupported()
    }
}

/**
 * The single Windows tray icon, backed by the AWT [SystemTray]. [WindowsNotificationService] shows its balloons on
 * the same [TrayIcon] (see [trayIcon]) so the notification area never holds two Puklic icons. The icon is created on
 * first use, either by [update] or by the first notification.
 */
class WindowsTrayService(
    private val environment: WindowsTrayEnvironment = WindowsTrayEnvironment.System,
) : TrayService {
    private val _clicks = MutableSharedFlow<TrayClickEvent>(extraBufferCapacity = CLICK_BUFFER)
    override val clicks: SharedFlow<TrayClickEvent> = _clicks.asSharedFlow()

    private var icon: TrayIcon? = null
    private var installFailed = false

    /** The installed tray icon, or null when the environment has no tray or installing it failed. */
    @Synchronized
    fun trayIcon(): TrayIcon? {
        if (icon != null || installFailed || !environment.trayAvailable()) return icon
        val created = TrayIcon(TrayIconRenderer.renderImage(EMPTY_STATE, trayIconSize()), DEFAULT_TOOLTIP).apply {
            isImageAutoSize = true
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(event: MouseEvent) {
                    if (event.button == MouseEvent.BUTTON1) _clicks.tryEmit(TrayClickEvent.LeftClick)
                }
            })
        }
        return runCatching { SystemTray.getSystemTray().add(created) }
            .onFailure { Logger.w(LOG_TAG, it) { "SystemTray.add failed" } }
            .fold(onSuccess = { created.also { icon = it } }, onFailure = { installFailed = true; null })
    }

    @Synchronized
    override fun update(state: TrayState) {
        val target = trayIcon() ?: return
        target.image = TrayIconRenderer.renderImage(state, trayIconSize())
        target.toolTip = state.tooltip
        target.popupMenu = popupMenu(state.menu)
    }

    @Synchronized
    override fun dispose() {
        icon?.let { runCatching { SystemTray.getSystemTray().remove(it) } }
        icon = null
    }

    private fun trayIconSize(): Int = SystemTray.getSystemTray().trayIconSize.width

    private fun popupMenu(items: List<TrayMenuItem>): PopupMenu = PopupMenu().apply {
        items.forEach { item ->
            if (item.separator) addSeparator() else add(menuItem(item))
        }
    }

    private fun menuItem(item: TrayMenuItem): MenuItem = MenuItem(item.label).apply {
        isEnabled = item.enabled
        addActionListener { _clicks.tryEmit(TrayClickEvent.MenuItemClick(item.id)) }
    }

    private companion object {
        val EMPTY_STATE = TrayState(
            status = dev.puklic.platform.TrayStatus.Connected,
            unreadMentions = 0,
            tooltip = DEFAULT_TOOLTIP,
            menu = emptyList(),
        )
    }
}
