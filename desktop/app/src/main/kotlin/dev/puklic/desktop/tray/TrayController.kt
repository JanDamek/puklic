package dev.puklic.desktop.tray

import dev.puklic.platform.TrayClickEvent
import dev.puklic.platform.TrayMenuIds
import dev.puklic.platform.TrayMenuItem
import dev.puklic.platform.TrayService
import dev.puklic.platform.TrayState
import dev.puklic.platform.TrayStatus
import dev.puklic.session.DiscordSession
import dev.puklic.session.SessionManager
import dev.puklic.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/** What a tray interaction asks the application to do. */
internal enum class TrayCommand { ToggleWindow, ShowWindow, OpenSettings, Quit }

private const val MENU_ID_MENTIONS = "mentions"
private const val MENU_ID_STATUS = "status"
private const val MENU_ID_SEPARATOR = "separator"

/** Connection health and unread-mention total, the only inputs of the tray appearance. */
internal data class TraySnapshot(val status: TrayStatus, val unreadMentions: Int)

/**
 * Connects the shared session layer to a [TrayService]: pushes a [TrayState] whenever the connection state or the
 * unread-mention total of the active session changes and translates tray clicks into [TrayCommand]s. It owns no
 * scope; both jobs run in [scope] and end with it.
 */
internal class TrayController(
    private val tray: TrayService,
    private val sessionManager: SessionManager,
    private val strings: TrayStrings,
    private val scope: CoroutineScope,
    private val onCommand: (TrayCommand) -> Unit,
) {
    fun start() {
        snapshots().onEach { tray.update(trayState(it, strings)) }.launchIn(scope)
        tray.clicks.map(::commandFor).onEach { command -> command?.let(onCommand) }.launchIn(scope)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun snapshots(): Flow<TraySnapshot> = sessionManager.activeSession
        .flatMapLatest { session -> session?.let(::snapshotsOf) ?: flowOf(TraySnapshot(TrayStatus.Disconnected, 0)) }
        .distinctUntilChanged()

    private fun snapshotsOf(session: DiscordSession): Flow<TraySnapshot> {
        val mentions = session.orchestrators?.readState?.byChannel
            ?.map { byChannel -> byChannel.values.sumOf { it.mentionCount } }
            ?: flowOf(0)
        return combine(session.state, mentions) { state, count -> TraySnapshot(statusOf(state), count) }
    }

    private fun commandFor(event: TrayClickEvent): TrayCommand? = when (event) {
        TrayClickEvent.LeftClick -> TrayCommand.ToggleWindow
        is TrayClickEvent.MenuItemClick -> when (event.itemId) {
            TrayMenuIds.OPEN -> TrayCommand.ShowWindow
            TrayMenuIds.SETTINGS -> TrayCommand.OpenSettings
            TrayMenuIds.QUIT -> TrayCommand.Quit
            else -> null
        }
        TrayClickEvent.RightClick, TrayClickEvent.DoubleClick -> null
    }
}

internal fun statusOf(state: SessionState): TrayStatus = when (state) {
    is SessionState.Connected -> TrayStatus.Connected
    is SessionState.TokenInvalid, is SessionState.Failed -> TrayStatus.Error
    SessionState.Disconnected, SessionState.ValidatingToken, is SessionState.Connecting, is SessionState.Reconnecting ->
        TrayStatus.Disconnected
}

internal fun trayState(snapshot: TraySnapshot, strings: TrayStrings): TrayState = TrayState(
    status = snapshot.status,
    unreadMentions = snapshot.unreadMentions,
    tooltip = if (snapshot.unreadMentions > 0) strings.tooltipMentions(snapshot.unreadMentions) else strings.tooltipIdle,
    menu = buildList {
        add(TrayMenuItem(TrayMenuIds.OPEN, strings.open))
        add(TrayMenuItem(MENU_ID_SEPARATOR, "", separator = true))
        if (snapshot.unreadMentions > 0) {
            add(TrayMenuItem(MENU_ID_MENTIONS, strings.mentionsLabel(snapshot.unreadMentions), enabled = false))
        }
        add(TrayMenuItem(MENU_ID_STATUS, strings.statusLabel(snapshot.status), enabled = false))
        add(TrayMenuItem(MENU_ID_SEPARATOR, "", separator = true))
        add(TrayMenuItem(TrayMenuIds.SETTINGS, strings.settings))
        add(TrayMenuItem(TrayMenuIds.QUIT, strings.quit))
    },
)
