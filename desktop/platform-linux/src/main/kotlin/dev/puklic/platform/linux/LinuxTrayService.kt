package dev.puklic.platform.linux

import co.touchlab.kermit.Logger
import dev.puklic.platform.TrayClickEvent
import dev.puklic.platform.TrayService
import dev.puklic.platform.TrayState
import dev.puklic.platform.linux.tray.DBUSMENU_OBJECT_PATH
import dev.puklic.platform.linux.tray.DbusMenu
import dev.puklic.platform.linux.tray.SNI_OBJECT_PATH
import dev.puklic.platform.linux.tray.StatusNotifierItem
import dev.puklic.platform.linux.tray.StatusNotifierTrayItem
import dev.puklic.platform.linux.tray.StatusNotifierWatcher
import dev.puklic.platform.linux.tray.TrayDbusMenu
import dev.puklic.platform.linux.tray.WATCHER_NAME
import dev.puklic.platform.linux.tray.WATCHER_PATH
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import java.io.File

private const val LOG_TAG = "LinuxTrayService"
private const val CLICK_BUFFER = 16
private const val SESSION_BUS_ENV = "DBUS_SESSION_BUS_ADDRESS"
private const val RUNTIME_DIR_ENV = "XDG_RUNTIME_DIR"
private const val USER_BUS_SOCKET = "bus"

/**
 * Tray icon over the freedesktop StatusNotifierItem protocol (`org.kde.StatusNotifierItem` plus
 * `com.canonical.dbusmenu`), the tray every current Linux desktop shell hosts (KDE Plasma, XFCE, waybar, sway
 * trays, GNOME with the AppIndicator extension). The session bus connection is opened on the first [update]; when
 * there is no session bus the tray stays off and every later call is a no-op. When no StatusNotifierWatcher owns
 * its bus name yet, the item registers as soon as one appears.
 */
class LinuxTrayService : TrayService {
    private val _clicks = MutableSharedFlow<TrayClickEvent>(extraBufferCapacity = CLICK_BUFFER)
    override val clicks: SharedFlow<TrayClickEvent> = _clicks.asSharedFlow()

    private val item = StatusNotifierTrayItem(_clicks)
    private val menu = TrayDbusMenu(_clicks)
    private var connection: DBusConnection? = null
    private var unavailable = false

    @Synchronized
    override fun update(state: TrayState) {
        if (unavailable) return
        val active = connection ?: connect()?.also { connection = it }
        if (active == null) {
            unavailable = true
            return
        }
        val change = item.apply(state)
        val menuChanged = menu.apply(state.menu)
        runCatching { signal(active, change, menuChanged) }.onFailure { Logger.w(LOG_TAG, it) { "tray signal failed" } }
    }

    @Synchronized
    override fun dispose() {
        runCatching { connection?.close() }
        connection = null
        unavailable = true
    }

    private fun signal(active: DBusConnection, change: StatusNotifierTrayItem.Change, menuChanged: Boolean) {
        if (change.iconChanged) active.sendMessage(StatusNotifierItem.NewIcon(SNI_OBJECT_PATH))
        if (change.tooltipChanged) active.sendMessage(StatusNotifierItem.NewToolTip(SNI_OBJECT_PATH))
        if (menuChanged) active.sendMessage(DbusMenu.LayoutUpdated(DBUSMENU_OBJECT_PATH, menu.revision, 0))
    }

    private fun connect(): DBusConnection? {
        if (!sessionBusReachable()) {
            Logger.i(LOG_TAG) { "no session bus, tray disabled" }
            return null
        }
        return runCatching { openAndExport() }
            .onFailure { Logger.i(LOG_TAG, it) { "StatusNotifierItem unavailable, tray disabled" } }
            .getOrNull()
    }

    private fun openAndExport(): DBusConnection {
        val bus = DBusConnectionBuilder.forSessionBus().build()
        val busName = "org.kde.StatusNotifierItem-${ProcessHandle.current().pid()}-1"
        bus.requestBusName(busName)
        bus.exportObject(SNI_OBJECT_PATH, item)
        bus.exportObject(DBUSMENU_OBJECT_PATH, menu)
        WatcherRegistration(bus, busName).start()
        return bus
    }

    private fun sessionBusReachable(): Boolean =
        System.getenv(SESSION_BUS_ENV) != null ||
            System.getenv(RUNTIME_DIR_ENV)?.let { File(it, USER_BUS_SOCKET).exists() } == true

    private class WatcherRegistration(private val bus: DBusConnection, private val busName: String) {
        fun start() {
            bus.addSigHandler(DBus.NameOwnerChanged::class.java) { signal ->
                if (signal.name == WATCHER_NAME && signal.newOwner.isNotEmpty()) register()
            }
            if (watcherPresent()) register() else Logger.i(LOG_TAG) { "no StatusNotifierWatcher yet, waiting for one" }
        }

        private fun watcherPresent(): Boolean = runCatching {
            bus.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
                .NameHasOwner(WATCHER_NAME)
        }.getOrDefault(false)

        private fun register() = runCatching {
            bus.getRemoteObject(WATCHER_NAME, WATCHER_PATH, StatusNotifierWatcher::class.java)
                .RegisterStatusNotifierItem(busName)
        }.onFailure { Logger.w(LOG_TAG, it) { "StatusNotifierWatcher registration failed" } }
    }
}
