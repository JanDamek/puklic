package dev.puklic.platform.linux

import dev.puklic.platform.PlatformAutoStart
import dev.puklic.platform.PlatformPresence
import dev.puklic.platform.PlatformUnavailable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Phase 1 stubs — real implementations land in Phase 2 (Presence = org.gnome.SessionManager IdleMonitor, AutoStart = .desktop file under
 * `~/.config/autostart/`).
 */

class LinuxPlatformPresence : PlatformPresence {
    private val _away = MutableStateFlow(false)
    private val _dnd = MutableStateFlow(false)
    override val systemAway: StateFlow<Boolean> = _away.asStateFlow()
    override val dndActive: StateFlow<Boolean> = _dnd.asStateFlow()
}

class LinuxPlatformAutoStart : PlatformAutoStart {
    override val supported: Boolean = false
    override suspend fun isEnabled(): Boolean = false
    override suspend fun setEnabled(enabled: Boolean) {
        throw PlatformUnavailable("AutoStart not yet implemented on Linux (Phase 2)")
    }
}
