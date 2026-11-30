package dev.puklic.platform.linux.tray

import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.annotations.DBusBoundProperty
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal

internal const val SNI_INTERFACE = "org.kde.StatusNotifierItem"
internal const val SNI_OBJECT_PATH = "/StatusNotifierItem"
internal const val WATCHER_NAME = "org.kde.StatusNotifierWatcher"
internal const val WATCHER_PATH = "/StatusNotifierWatcher"

/** One ARGB32 icon image, `data` in network byte order as defined by the StatusNotifierItem specification. */
internal class SniPixmap(
    @field:Position(0) val width: Int,
    @field:Position(1) val height: Int,
    @field:Position(2) val data: ByteArray,
) : Struct()

/** `(sa(iiay)ss)` tooltip structure. */
internal class SniToolTip(
    @field:Position(0) val iconName: String,
    @field:Position(1) val iconPixmaps: MutableList<SniPixmap>,
    @field:Position(2) val title: String,
    @field:Position(3) val description: String,
) : Struct()

/** The `org.kde.StatusNotifierItem` interface exported to the desktop's tray host. */
@DBusInterfaceName(SNI_INTERFACE)
internal interface StatusNotifierItem : DBusInterface {
    @DBusBoundProperty(name = "Category")
    fun getCategory(): String

    @DBusBoundProperty(name = "Id")
    fun getId(): String

    @DBusBoundProperty(name = "Title")
    fun getTitle(): String

    @DBusBoundProperty(name = "Status")
    fun getStatus(): String

    @DBusBoundProperty(name = "WindowId")
    fun getWindowId(): Int

    @DBusBoundProperty(name = "IconName")
    fun getIconName(): String

    @DBusBoundProperty(name = "IconPixmap")
    fun getIconPixmap(): MutableList<SniPixmap>

    @DBusBoundProperty(name = "ToolTip")
    fun getToolTip(): SniToolTip

    @DBusBoundProperty(name = "ItemIsMenu")
    fun getItemIsMenu(): Boolean

    @DBusBoundProperty(name = "Menu")
    fun getMenu(): org.freedesktop.dbus.DBusPath

    fun Activate(x: Int, y: Int)

    fun SecondaryActivate(x: Int, y: Int)

    fun ContextMenu(x: Int, y: Int)

    fun Scroll(delta: Int, orientation: String)

    class NewIcon(path: String) : DBusSignal(path)

    class NewToolTip(path: String) : DBusSignal(path)
}

/** Remote `org.kde.StatusNotifierWatcher`, the registry the tray host publishes. */
@DBusInterfaceName(WATCHER_NAME)
internal interface StatusNotifierWatcher : DBusInterface {
    fun RegisterStatusNotifierItem(service: String)
}
