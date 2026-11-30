package dev.puklic.platform.linux.tray

import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusBoundProperty
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

internal const val DBUSMENU_INTERFACE = "com.canonical.dbusmenu"
internal const val DBUSMENU_OBJECT_PATH = "/MenuBar"

/** `(ia{sv}av)` menu node; every child is a `Variant` holding another node. */
internal class DbusMenuNode(
    @field:Position(0) val id: Int,
    @field:Position(1) val properties: MutableMap<String, Variant<*>>,
    @field:Position(2) val children: MutableList<Variant<*>>,
) : Struct()

/** `(ia{sv})` property set of one item, the element of `GetGroupProperties`. */
internal class DbusMenuItemProperties(
    @field:Position(0) val id: Int,
    @field:Position(1) val properties: MutableMap<String, Variant<*>>,
) : Struct()

/** `(isvu)` event of `EventGroup`. */
internal class DbusMenuEvent(
    @field:Position(0) val id: Int,
    @field:Position(1) val eventId: String,
    @field:Position(2) val data: Variant<*>,
    @field:Position(3) val timestamp: UInt32,
) : Struct()

/**
 * Reply of `GetLayout`: menu revision and the requested subtree. dbus-java derives the two out-arguments from the type
 * arguments of a parameterized [Tuple], so the class must stay generic and be used as `DbusMenuLayoutReply<UInt32, DbusMenuNode>`.
 */
internal class DbusMenuLayoutReply<Revision, Layout>(
    @field:Position(0) val revision: Revision,
    @field:Position(1) val layout: Layout,
) : Tuple()

/** The `com.canonical.dbusmenu` interface that tray hosts use to render the context menu. */
@DBusInterfaceName(DBUSMENU_INTERFACE)
internal interface DbusMenu : DBusInterface {
    @DBusBoundProperty(name = "Version")
    fun getVersion(): UInt32

    @DBusBoundProperty(name = "TextDirection")
    fun getTextDirection(): String

    @DBusBoundProperty(name = "Status")
    fun getStatus(): String

    @DBusBoundProperty(name = "IconThemePaths")
    fun getIconThemePaths(): MutableList<String>

    fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: MutableList<String>): DbusMenuLayoutReply<UInt32, DbusMenuNode>

    fun GetGroupProperties(ids: MutableList<Int>, propertyNames: MutableList<String>): MutableList<DbusMenuItemProperties>

    fun GetProperty(id: Int, name: String): Variant<*>

    fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32)

    fun EventGroup(events: MutableList<DbusMenuEvent>): MutableList<Int>

    fun AboutToShow(id: Int): Boolean

    class LayoutUpdated(path: String, revision: UInt32, parent: Int) : DBusSignal(path, revision, parent)
}
