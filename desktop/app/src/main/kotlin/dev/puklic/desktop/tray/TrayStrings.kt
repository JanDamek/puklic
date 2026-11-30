package dev.puklic.desktop.tray

import dev.puklic.platform.TrayStatus
import java.util.Locale

/**
 * Texts of the desktop tray. The tray lives outside the Compose resources, so its few strings are kept here, one
 * [TrayStrings] per language, chosen by the JVM default locale (English unless the language is Czech), see
 * `docs/04_ui/i18n.md`.
 */
internal data class TrayStrings(
    val tooltipIdle: String,
    val open: String,
    val settings: String,
    val quit: String,
    val statusLabel: (TrayStatus) -> String,
    val mentionsLabel: (Int) -> String,
    val tooltipMentions: (Int) -> String,
) {
    companion object {
        private const val CZECH = "cs"

        fun forLocale(locale: Locale = Locale.getDefault()): TrayStrings =
            if (locale.language == CZECH) czech else english

        private val english = TrayStrings(
            tooltipIdle = "Puklic",
            open = "Open Puklic",
            settings = "Settings",
            quit = "Quit Puklic",
            statusLabel = { status ->
                "Status: " + when (status) {
                    TrayStatus.Connected -> "Connected"
                    TrayStatus.Disconnected -> "Disconnected"
                    TrayStatus.Error -> "Error"
                }
            },
            mentionsLabel = { count -> "Mentions: $count" },
            tooltipMentions = { count -> "Puklic - $count unread ${if (count == 1) "mention" else "mentions"}" },
        )

        private val czech = TrayStrings(
            tooltipIdle = "Puklic",
            open = "Otevřít Puklic",
            settings = "Nastavení",
            quit = "Ukončit Puklic",
            statusLabel = { status ->
                "Stav: " + when (status) {
                    TrayStatus.Connected -> "Připojeno"
                    TrayStatus.Disconnected -> "Odpojeno"
                    TrayStatus.Error -> "Chyba"
                }
            },
            mentionsLabel = { count -> "Zmínky: $count" },
            tooltipMentions = { count ->
                "Puklic - $count " + when (count) {
                    1 -> "nepřečtená zmínka"
                    in 2..4 -> "nepřečtené zmínky"
                    else -> "nepřečtených zmínek"
                }
            },
        )
    }
}
