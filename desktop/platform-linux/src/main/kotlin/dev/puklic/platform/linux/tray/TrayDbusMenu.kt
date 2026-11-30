package dev.puklic.platform.linux.tray

import dev.puklic.platform.TrayClickEvent
import dev.puklic.platform.TrayMenuItem
import kotlinx.coroutines.flow.MutableSharedFlow
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

private const val MENU_VERSION = 3L
private const val EVENT_CLICKED = "clicked"

/** The exported `com.canonical.dbusmenu` object that serves the tray context menu. */
internal class TrayDbusMenu(
    private val clicks: MutableSharedFlow<TrayClickEvent>,
) : DbusMenu {
    @Volatile
    private var model: DbusMenuModel = DbusMenuModel.EMPTY

    val revision: UInt32 get() = model.revision

    /** Installs [items]; returns true when the layout changed and `LayoutUpdated` must be emitted. */
    fun apply(items: List<TrayMenuItem>): Boolean {
        val next = DbusMenuModel.next(model, items)
        val changed = next !== model
        model = next
        return changed
    }

    override fun isRemote(): Boolean = false

    override fun getObjectPath(): String = DBUSMENU_OBJECT_PATH

    override fun getVersion(): UInt32 = UInt32(MENU_VERSION)

    override fun getTextDirection(): String = "ltr"

    override fun getStatus(): String = "normal"

    override fun getIconThemePaths(): MutableList<String> = mutableListOf()

    override fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: MutableList<String>): DbusMenuLayoutReply<UInt32, DbusMenuNode> =
        model.let { DbusMenuLayoutReply(it.revision, it.layout(parentId, recursionDepth)) }

    override fun GetGroupProperties(ids: MutableList<Int>, propertyNames: MutableList<String>) =
        model.groupProperties(ids)

    override fun GetProperty(id: Int, name: String): Variant<*> = model.property(id, name)

    override fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32) {
        if (eventId != EVENT_CLICKED) return
        model.itemIdAt(id)?.let { clicks.tryEmit(TrayClickEvent.MenuItemClick(it)) }
    }

    override fun EventGroup(events: MutableList<DbusMenuEvent>): MutableList<Int> {
        events.forEach { Event(it.id, it.eventId, it.data, it.timestamp) }
        return mutableListOf()
    }

    override fun AboutToShow(id: Int): Boolean = false
}
