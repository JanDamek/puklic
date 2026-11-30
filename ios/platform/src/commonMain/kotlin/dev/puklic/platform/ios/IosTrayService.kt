package dev.puklic.platform.ios

import dev.puklic.platform.PlatformUnavailable
import dev.puklic.platform.TrayClickEvent
import dev.puklic.platform.TrayService
import dev.puklic.platform.TrayState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * iOS has no system tray. [update] throws [PlatformUnavailable]; the
 * `clicks` flow never emits. This is a permanent OS fact.
 */
class IosTrayService : TrayService {
    private val noEvents = MutableSharedFlow<TrayClickEvent>()
    override val clicks: SharedFlow<TrayClickEvent> = noEvents.asSharedFlow()
    override fun update(state: TrayState): Unit = throw PlatformUnavailable("iOS has no system tray")
    override fun dispose() = Unit
}
