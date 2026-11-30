package dev.puklic.platform.macos

import co.touchlab.kermit.Logger
import com.sun.jna.Pointer
import dev.puklic.platform.TrayClickEvent
import dev.puklic.platform.TrayMenuItem
import dev.puklic.platform.TrayService
import dev.puklic.platform.TrayState
import dev.puklic.platform.macos.bridge.ActionImp
import dev.puklic.platform.macos.bridge.DispatchWork
import dev.puklic.platform.macos.bridge.LibDispatch
import dev.puklic.platform.macos.bridge.NSSize
import dev.puklic.platform.macos.bridge.ObjCRuntime
import dev.puklic.platform.macos.bridge.send
import dev.puklic.platform.macos.bridge.sendInt
import dev.puklic.platform.macos.bridge.sendOrNull
import dev.puklic.platform.macos.bridge.sel
import dev.puklic.platform.tray.TrayIconRenderer
import com.sun.jna.Memory
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.ConcurrentLinkedQueue

private const val LOG_TAG = "MacOsTrayService"
private const val CLICK_BUFFER = 16
private const val ICON_PIXELS = 36
private const val ICON_POINTS = 18.0
private const val VARIABLE_STATUS_ITEM_LENGTH = -1.0
private const val LEFT_AND_RIGHT_MOUSE_UP = (1L shl 2) or (1L shl 4)
private const val EVENT_TYPE_RIGHT_MOUSE_UP = 4L
private const val MODIFIER_CONTROL = 1L shl 18

/**
 * Menu bar item backed by `NSStatusItem`, driven through the Objective-C runtime with JNA. AppKit objects are only
 * touched on the main dispatch queue. A left click is reported as [TrayClickEvent.LeftClick]; a right click or a
 * control-click opens the menu, whose entries report [TrayClickEvent.MenuItemClick]. Without a reachable AppKit
 * (headless run) the tray stays off and every call is a logged no-op.
 */
class MacOsTrayService : TrayService {
    private val _clicks = MutableSharedFlow<TrayClickEvent>(extraBufferCapacity = CLICK_BUFFER)
    override val clicks: SharedFlow<TrayClickEvent> = _clicks.asSharedFlow()

    private val mainThreadWork = ConcurrentLinkedQueue<() -> Unit>()
    private val drainMainThreadWork = DispatchWork { generateSequence { mainThreadWork.poll() }.forEach { it() } }
    private val onStatusItemClicked = ActionImp { _, _, _ -> handleStatusItemClick() }
    private val onMenuItemClicked = ActionImp { _, _, sender -> handleMenuItemClick(sender) }

    private var menuItemIds: List<String> = emptyList()
    private var handles: AppKitHandles? = null
    private var failed = false

    override fun update(state: TrayState) {
        if (failed) return
        val png = TrayIconRenderer.renderPng(state, ICON_PIXELS)
        onMainThread { applyOnMainThread(state, png) }
    }

    override fun dispose() {
        onMainThread {
            handles?.let { objc.send(statusBar(), "removeStatusItem:", it.statusItem) }
            handles = null
            failed = true
        }
    }

    private val objc get() = ObjCRuntime.instance

    private fun onMainThread(block: () -> Unit) {
        mainThreadWork.add(block)
        LibDispatch.instance.dispatch_async_f(LibDispatch.mainQueue, null, drainMainThreadWork)
    }

    private fun applyOnMainThread(state: TrayState, png: ByteArray) {
        runCatching {
            val active = handles ?: createHandles().also { handles = it }
            objc.send(active.button, "setImage:", image(png))
            objc.send(active.button, "setToolTip:", nsString(state.tooltip))
            menuItemIds = state.menu.filterNot { it.separator }.map { it.id }
            active.menu = buildMenu(state.menu, active.target)
        }.onFailure {
            failed = true
            Logger.w(LOG_TAG, it) { "NSStatusItem unavailable, tray disabled" }
        }
    }

    private fun createHandles(): AppKitHandles {
        val target = createTarget()
        val item = objc.send(statusBar(), "statusItemWithLength:", VARIABLE_STATUS_ITEM_LENGTH)
        val button = checkNotNull(objc.send(item, "button")) { "NSStatusItem has no button" }
        objc.send(button, "setTarget:", target)
        objc.send(button, "setAction:", objc.sel("statusItemClicked:"))
        objc.send(button, "sendActionOn:", LEFT_AND_RIGHT_MOUSE_UP)
        return AppKitHandles(item, button, target)
    }

    private fun createTarget(): Pointer {
        val cls = objc.objc_allocateClassPair(objc.objc_getClass("NSObject"), TARGET_CLASS, 0)
        objc.class_addMethod(cls, objc.sel("statusItemClicked:"), onStatusItemClicked, "v@:@")
        objc.class_addMethod(cls, objc.sel("menuItemClicked:"), onMenuItemClicked, "v@:@")
        objc.objc_registerClassPair(cls)
        return objc.send(objc.send(cls, "alloc"), "init")
    }

    private fun statusBar(): Pointer = objc.send(objc.objc_getClass("NSStatusBar"), "systemStatusBar")

    private fun image(png: ByteArray): Pointer {
        val bytes = Memory(png.size.toLong()).also { it.write(0, png, 0, png.size) }
        val data = objc.send(objc.objc_getClass("NSData"), "dataWithBytes:length:", bytes, png.size.toLong())
        val image = objc.send(objc.send(objc.objc_getClass("NSImage"), "alloc"), "initWithData:", data)
        objc.send(image, "setSize:", NSSize(ICON_POINTS, ICON_POINTS))
        return image
    }

    private fun buildMenu(items: List<TrayMenuItem>, target: Pointer): Pointer {
        val menu = objc.send(objc.send(objc.objc_getClass("NSMenu"), "alloc"), "init")
        objc.send(menu, "setAutoenablesItems:", 0L)
        items.fold(0L) { tag, item ->
            if (item.separator) {
                objc.send(menu, "addItem:", objc.send(objc.objc_getClass("NSMenuItem"), "separatorItem"))
                tag
            } else {
                objc.send(menu, "addItem:", menuItem(item, tag, target))
                tag + 1
            }
        }
        return menu
    }

    private fun menuItem(item: TrayMenuItem, tag: Long, target: Pointer): Pointer {
        val created = objc.send(
            objc.send(objc.objc_getClass("NSMenuItem"), "alloc"),
            "initWithTitle:action:keyEquivalent:",
            nsString(item.label), objc.sel("menuItemClicked:"), nsString(""),
        )
        objc.send(created, "setTarget:", target)
        objc.send(created, "setTag:", tag)
        objc.send(created, "setEnabled:", if (item.enabled) 1L else 0L)
        return created
    }

    private fun nsString(text: String): Pointer = objc.send(objc.objc_getClass("NSString"), "stringWithUTF8String:", text)

    private fun handleStatusItemClick() {
        val active = handles ?: return
        val event = objc.sendOrNull(objc.send(objc.objc_getClass("NSApplication"), "sharedApplication"), "currentEvent")
        if (event == null || !opensMenu(event)) {
            _clicks.tryEmit(TrayClickEvent.LeftClick)
            return
        }
        _clicks.tryEmit(TrayClickEvent.RightClick)
        objc.send(active.statusItem, "setMenu:", active.menu)
        objc.send(active.button, "performClick:", null as Pointer?)
        objc.send(active.statusItem, "setMenu:", null as Pointer?)
    }

    private fun opensMenu(event: Pointer): Boolean {
        val type = objc.sendInt(event, "type")
        val flags = objc.sendInt(event, "modifierFlags")
        return type == EVENT_TYPE_RIGHT_MOUSE_UP || flags and MODIFIER_CONTROL != 0L
    }

    private fun handleMenuItemClick(sender: Pointer?) {
        sender ?: return
        val tag = objc.sendInt(sender, "tag").toInt()
        menuItemIds.getOrNull(tag)?.let { _clicks.tryEmit(TrayClickEvent.MenuItemClick(it)) }
    }

    private class AppKitHandles(val statusItem: Pointer, val button: Pointer, val target: Pointer) {
        var menu: Pointer? = null
    }

    private companion object {
        const val TARGET_CLASS = "PuklicTrayTarget"
    }
}
