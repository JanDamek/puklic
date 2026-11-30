package dev.puklic.platform.linux.tray

import dev.puklic.platform.TrayClickEvent
import dev.puklic.platform.TrayState
import dev.puklic.platform.tray.TrayIconRenderer
import kotlinx.coroutines.flow.MutableSharedFlow
import org.freedesktop.dbus.DBusPath

private const val ITEM_ID = "puklic"
private const val ITEM_TITLE = "Puklic"
private const val CATEGORY_COMMUNICATIONS = "Communications"
private const val STATUS_ACTIVE = "Active"
private val ICON_SIZES = listOf(24, 48)

/**
 * The exported `org.kde.StatusNotifierItem` object. The icon and tooltip of the current [TrayState] are swapped by
 * [apply]; tray hosts read them through the property getters and are told about changes by signals.
 */
internal class StatusNotifierTrayItem(
    private val clicks: MutableSharedFlow<TrayClickEvent>,
) : StatusNotifierItem {
    @Volatile
    private var pixmaps: MutableList<SniPixmap> = mutableListOf()

    @Volatile
    private var tooltip: String = ITEM_TITLE

    /** Installs the icon and tooltip of [state]; the result tells which signals to emit. */
    fun apply(state: TrayState): Change {
        val newPixmaps = ICON_SIZES.map { size ->
            SniPixmap(size, size, TrayIconRenderer.render(state, size).toArgbBytes())
        }.toMutableList()
        val change = Change(
            iconChanged = pixmaps.map { it.data.contentHashCode() } != newPixmaps.map { it.data.contentHashCode() },
            tooltipChanged = tooltip != state.tooltip,
        )
        pixmaps = newPixmaps
        tooltip = state.tooltip
        return change
    }

    data class Change(val iconChanged: Boolean, val tooltipChanged: Boolean)

    override fun isRemote(): Boolean = false

    override fun getObjectPath(): String = SNI_OBJECT_PATH

    override fun getCategory(): String = CATEGORY_COMMUNICATIONS

    override fun getId(): String = ITEM_ID

    override fun getTitle(): String = ITEM_TITLE

    override fun getStatus(): String = STATUS_ACTIVE

    override fun getWindowId(): Int = 0

    override fun getIconName(): String = ""

    override fun getIconPixmap(): MutableList<SniPixmap> = pixmaps

    override fun getToolTip(): SniToolTip = SniToolTip("", mutableListOf(), tooltip, "")

    override fun getItemIsMenu(): Boolean = false

    override fun getMenu(): DBusPath = DBusPath(DBUSMENU_OBJECT_PATH)

    override fun Activate(x: Int, y: Int) {
        clicks.tryEmit(TrayClickEvent.LeftClick)
    }

    override fun SecondaryActivate(x: Int, y: Int) = Unit

    override fun ContextMenu(x: Int, y: Int) {
        clicks.tryEmit(TrayClickEvent.RightClick)
    }

    override fun Scroll(delta: Int, orientation: String) = Unit
}
