package dev.puklic.platform.linux.tray

import dev.puklic.platform.TrayMenuItem
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

private const val ROOT_ID = 0
private const val NODE_SIGNATURE = "(ia{sv}av)"
private const val SEPARATOR_TYPE = "separator"

/**
 * Immutable dbusmenu tree built from the tray menu. Item ids are the 1-based positions; id 0 is the invisible root.
 * [revision] changes whenever the item list differs, so hosts re-read the layout.
 */
internal class DbusMenuModel(val items: List<TrayMenuItem>, val revision: UInt32) {
    private val byId: Map<Int, TrayMenuItem> = items.withIndex().associate { (index, item) -> index + 1 to item }

    fun itemIdAt(id: Int): String? = byId[id]?.takeUnless { it.separator || !it.enabled }?.id

    fun layout(parentId: Int, recursionDepth: Int): DbusMenuNode = when {
        parentId == ROOT_ID -> DbusMenuNode(ROOT_ID, mutableMapOf("children-display" to Variant("submenu")), children(recursionDepth))
        else -> DbusMenuNode(parentId, properties(parentId), mutableListOf())
    }

    fun groupProperties(ids: List<Int>): MutableList<DbusMenuItemProperties> =
        ids.filter { it in byId }.map { DbusMenuItemProperties(it, properties(it)) }.toMutableList()

    fun property(id: Int, name: String): Variant<*> = properties(id)[name] ?: Variant("")

    private fun children(recursionDepth: Int): MutableList<Variant<*>> =
        if (recursionDepth == 0) mutableListOf()
        else byId.keys.map { Variant(DbusMenuNode(it, properties(it), mutableListOf()), NODE_SIGNATURE) }.toMutableList()

    private fun properties(id: Int): MutableMap<String, Variant<*>> {
        val item = byId[id] ?: return mutableMapOf()
        return if (item.separator) mutableMapOf("type" to Variant(SEPARATOR_TYPE))
        else mutableMapOf("label" to Variant(item.label), "enabled" to Variant(item.enabled), "visible" to Variant(true))
    }

    companion object {
        val EMPTY = DbusMenuModel(emptyList(), UInt32(0))

        fun next(previous: DbusMenuModel, items: List<TrayMenuItem>): DbusMenuModel =
            if (previous.items == items) previous else DbusMenuModel(items, UInt32(previous.revision.toLong() + 1))
    }
}
