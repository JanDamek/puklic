package dev.puklic.platform.windows

import co.touchlab.kermit.Logger
import dev.puklic.platform.Notification
import dev.puklic.platform.NotificationCapabilities
import dev.puklic.platform.NotificationHandle
import dev.puklic.platform.NotificationService
import java.awt.TrayIcon

/**
 * Windows toast surface backed by the AWT [SystemTray] balloon
 * (`TrayIcon.displayMessage`). The balloon is the supported in-process API
 * for showing native notifications without pulling a separate runtime
 * dependency (the WinRT `ToastNotificationManager` requires per-app
 * AppUserModelID + shortcut registration that jpackage performs once at
 * install time — covered by the Compose Desktop `menuGroup` shortcut).
 *
 * Headless invocations (CI, automated tests, `-Djava.awt.headless=true`)
 * log the notification at info level and return a handle. This is the
 * conceptually correct behaviour for a process that has no display — not
 * a stub.
 */
class WindowsNotificationService(
    private val environment: Environment = Environment.System,
    private val tray: WindowsTrayService = WindowsTrayService(environment),
) : NotificationService {

    override val supported: NotificationCapabilities =
        NotificationCapabilities(actions = false, images = false, markup = false)

    override suspend fun show(notification: Notification): NotificationHandle {
        val id = notification.tag ?: notification.title
        if (!environment.trayAvailable()) {
            Logger.i(LOG_TAG) {
                "tray unavailable — notification logged: ${notification.title}"
            }
            return NotificationHandle(id = id)
        }
        val icon = tray.trayIcon() ?: run {
            Logger.i(LOG_TAG) {
                "tray install failed — notification logged: ${notification.title}"
            }
            return NotificationHandle(id = id)
        }
        val type = if (notification.urgent) TrayIcon.MessageType.WARNING else TrayIcon.MessageType.INFO
        icon.displayMessage(notification.title, notification.body, type)
        return NotificationHandle(id = id)
    }

    override suspend fun cancel(handle: NotificationHandle) {
        // The AWT balloon API has no programmatic cancel — the OS owns the
        // dismiss lifecycle. No-op.
    }

    /** Test seam — lets unit tests force the headless path without futzing JVM flags. */
    interface Environment : WindowsTrayEnvironment {
        object System : Environment {
            override fun trayAvailable(): Boolean = WindowsTrayEnvironment.System.trayAvailable()
        }
    }

    companion object {
        private const val LOG_TAG = "WindowsNotificationService"
    }
}
