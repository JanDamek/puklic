package dev.puklic.desktop

import co.touchlab.kermit.Logger
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import dev.puklic.db.PuklicDatabase
import dev.puklic.persistence.sqldelight.AttachmentCacheIndexImpl
import dev.puklic.persistence.sqldelight.ChannelRepositoryImpl
import dev.puklic.persistence.sqldelight.GuildRepositoryImpl
import dev.puklic.persistence.sqldelight.JvmDriverFactory
import dev.puklic.persistence.sqldelight.LocalDraftRepositoryImpl
import dev.puklic.persistence.sqldelight.MessageRepositoryImpl
import dev.puklic.persistence.sqldelight.OutboundQueueImpl
import dev.puklic.persistence.sqldelight.ReadStateRepositoryImpl
import dev.puklic.persistence.sqldelight.UserPreferencesRepositoryImpl
import dev.puklic.persistence.sqldelight.UserRepositoryImpl
import dev.puklic.platform.NotificationService
import dev.puklic.platform.PlatformClipboard
import dev.puklic.platform.PlatformOpen
import dev.puklic.platform.PlatformPaths
import dev.puklic.platform.SecureStorage
import dev.puklic.platform.TrayService
import dev.puklic.platform.linux.LinuxNotificationService
import dev.puklic.platform.linux.LinuxPlatformClipboard
import dev.puklic.platform.linux.LinuxPlatformOpen
import dev.puklic.platform.linux.LinuxPlatformPaths
import dev.puklic.platform.linux.LinuxSecureStorage
import dev.puklic.platform.linux.LinuxTrayService
import dev.puklic.platform.macos.MacOsNotificationService
import dev.puklic.platform.macos.MacOsPlatformClipboard
import dev.puklic.platform.macos.MacOsPlatformOpen
import dev.puklic.platform.macos.MacOsPlatformPaths
import dev.puklic.platform.macos.MacOsSecureStorage
import dev.puklic.platform.macos.MacOsTrayService
import dev.puklic.platform.windows.WindowsNotificationService
import dev.puklic.platform.windows.WindowsPlatformClipboard
import dev.puklic.platform.windows.WindowsPlatformOpen
import dev.puklic.platform.windows.WindowsPlatformPaths
import dev.puklic.platform.windows.WindowsSecureStorage
import dev.puklic.platform.windows.WindowsTrayService
import dev.puklic.screencast.ScreenCaptureFactory
import dev.puklic.screencast.macos.MacScreenCaptureFactory
import dev.puklic.screencast.windows.WindowsScreenCaptureFactory
import dev.puklic.protocol.discord.DiscordEndpoints
import dev.puklic.protocol.discord.DiscordGatewayBridge
import dev.puklic.protocol.discord.DiscordMessageBridge
import dev.puklic.protocol.discord.DiscordSessionBridge
import dev.puklic.protocol.discord.discordJson
import dev.puklic.protocol.discord.gateway.GatewayConnection
import dev.puklic.protocol.discord.gateway.ktorGatewayTransportFactory
import dev.puklic.protocol.discord.rest.DiscordLoginClient
import dev.puklic.protocol.discord.rest.DiscordRestClient
import dev.puklic.repositories.ChannelOrchestrator
import dev.puklic.repositories.GuildOrchestrator
import dev.puklic.repositories.MessageOrchestrator
import dev.puklic.repositories.NotificationDispatcher
import dev.puklic.repositories.Orchestrators
import dev.puklic.repositories.OutboundMessageWorker
import dev.puklic.repositories.PresenceOrchestrator
import dev.puklic.repositories.TypingOrchestrator
import dev.puklic.repositories.UserOrchestrator
import dev.puklic.session.DiscordSession
import dev.puklic.session.SessionManager
import dev.puklic.session.adapter.DiscordCredentialsLoginAdapter
import dev.puklic.session.adapter.MainGatewayBridgeAdapter
import dev.puklic.session.adapter.GatewayEventSourceAdapter
import dev.puklic.session.adapter.MessageGatewayAdapter
import dev.puklic.session.adapter.SessionTransportImpl
import dev.puklic.ui.navigation.RootComponent
import dev.puklic.ui.resolvers.CdnEmojiResolver
import dev.puklic.ui.resolvers.EmojiResolver
import dev.puklic.ui.resolvers.MentionResolver
import dev.puklic.ui.resolvers.RepositoryMentionResolver
import dev.puklic.desktop.update.UpdateChecker
import dev.puklic.desktop.update.UpdateCheckerScheduler
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.serialization.kotlinx.json.json
import dev.puklic.domain.GuildTextChannel
import dev.puklic.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.time.Clock
import java.nio.file.Paths

private const val LOG_TAG = "DependencyGraph"

/**
 * Manual DI graph for the desktop app. Phase 1 step 15-16 wires:
 *  - OS-appropriate `PlatformPaths` + `SecureStorage`
 *  - SQLite-backed persistence repositories
 *  - Ktor HttpClient + Discord protocol bridges (REST + gateway)
 *  - Per-session [DiscordSession] factory that constructs orchestrators, the outbound worker
 *    and the real [SessionTransportImpl]
 *  - [SessionManager] + [RootComponent] for the UI
 *
 * The session factory is per-token: each call creates a fresh `sessionScope` (child of
 * [applicationScope]) plus a fresh REST client, gateway connection, bridges, adapters and
 * orchestrators. Cancelling the session scope tears everything down via supervisor cascade.
 */
@Suppress("LongParameterList")
public class DependencyGraph private constructor(
    public val applicationScope: CoroutineScope,
    public val platformPaths: PlatformPaths,
    public val platformOpen: PlatformOpen,
    public val platformClipboard: PlatformClipboard,
    public val secureStorage: SecureStorage,
    public val sessionManager: SessionManager,
    public val rootComponent: RootComponent,
    public val httpClient: HttpClient,
    public val database: PuklicDatabase,
    public val mentionResolver: MentionResolver,
    public val emojiResolver: EmojiResolver,
    public val updateScheduler: UpdateCheckerScheduler,
    public val screenCaptureFactory: ScreenCaptureFactory?,
    internal val trayService: TrayService,
) {
    public companion object {
        public fun create(): DependencyGraph {
            val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val os = detectOs()
            val paths: PlatformPaths = when (os) {
                DesktopOs.MacOs -> MacOsPlatformPaths()
                DesktopOs.Windows -> WindowsPlatformPaths()
                DesktopOs.Linux -> LinuxPlatformPaths()
            }
            val opener: PlatformOpen = when (os) {
                DesktopOs.MacOs -> MacOsPlatformOpen()
                DesktopOs.Windows -> WindowsPlatformOpen()
                DesktopOs.Linux -> LinuxPlatformOpen()
            }
            val clipboard: PlatformClipboard = when (os) {
                DesktopOs.MacOs -> MacOsPlatformClipboard()
                DesktopOs.Windows -> WindowsPlatformClipboard()
                DesktopOs.Linux -> LinuxPlatformClipboard()
            }
            val storage: SecureStorage = when (os) {
                DesktopOs.MacOs -> MacOsSecureStorage()
                DesktopOs.Windows -> WindowsSecureStorage()
                DesktopOs.Linux -> LinuxSecureStorage()
            }
            val windowsTray by lazy { WindowsTrayService() }
            val notifications: NotificationService = when (os) {
                DesktopOs.MacOs -> MacOsNotificationService()
                DesktopOs.Windows -> WindowsNotificationService(tray = windowsTray)
                DesktopOs.Linux -> LinuxNotificationService()
            }
            val trayService: TrayService = when (os) {
                DesktopOs.MacOs -> MacOsTrayService()
                DesktopOs.Windows -> windowsTray
                DesktopOs.Linux -> LinuxTrayService()
            }
            // Per-OS screencast factory. Linux is null because the Linux portal
            // capture is still owned by `:shared:voice`'s `DefaultScreenShareClient`
            // (extraction to `:shared:screencast` as a public factory is FP-7's
            // remit, not FP-10's). macOS and Windows both expose Apache-2.0 +
            // GPL-3.0-compatible factories from `:shared:screencast` jvmMain.
            val screencastFactory: ScreenCaptureFactory? = when (os) {
                DesktopOs.MacOs -> MacScreenCaptureFactory
                DesktopOs.Windows -> WindowsScreenCaptureFactory
                DesktopOs.Linux -> null
            }

            val driverFactory = JvmDriverFactory(
                JvmDriverFactory.DbPath.File(Paths.get(paths.databaseFile())),
            )
            val database = PuklicDatabase(driverFactory.createDriver())

            val ioDispatcher = Dispatchers.IO
            val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }
            val messageStore = MessageRepositoryImpl(database, ioDispatcher, nowMs)
            val guildStore = GuildRepositoryImpl(database, ioDispatcher, nowMs)
            val channelStore = ChannelRepositoryImpl(database, ioDispatcher, nowMs)
            val userStore = UserRepositoryImpl(database, ioDispatcher, nowMs)
            val outboundQueue = OutboundQueueImpl(database, ioDispatcher)
            @Suppress("UNUSED_VARIABLE")
            val localDrafts = LocalDraftRepositoryImpl(database, ioDispatcher)
            val readState = ReadStateRepositoryImpl(database, ioDispatcher)
            @Suppress("UNUSED_VARIABLE")
            val attachmentCache = AttachmentCacheIndexImpl(database, ioDispatcher)
            val userPreferences = UserPreferencesRepositoryImpl(database, ioDispatcher)

            val httpClient = HttpClient(CIO) {
                install(ContentNegotiation) { json(discordJson()) }
                install(WebSockets) {}
                expectSuccess = false
            }

            // App-scoped role cache — shared between the per-session ChannelOrchestrator (which
            // populates it from gateway events for visibility filtering) and the app-scoped
            // RepositoryMentionResolver (which reads it to render `<@&role>` mention labels).
            // Per architect note 2026-05-24-channel-permission-design.md §4 the store is ephemeral
            // in-memory; on session restart the orchestrator's READY handler wholesale replaces it.
            val roleStore = dev.puklic.repositories.RoleStore()

            val endpoints = discordEndpointsFromSystemProperties()

            val sessionFactory: (String) -> DiscordSession = { token ->
                buildSession(
                    token = token,
                    applicationScope = applicationScope,
                    httpClient = httpClient,
                    messageStore = messageStore,
                    guildStore = guildStore,
                    channelStore = channelStore,
                    userStore = userStore,
                    outboundQueue = outboundQueue,
                    notificationService = notifications,
                    roleStore = roleStore,
                    readStateStore = readState,
                    endpoints = endpoints,
                )
            }

            val credentialsLogin = DiscordCredentialsLoginAdapter(DiscordLoginClient(httpClient, baseUrl = endpoints.apiBase))

            val sessionManager = SessionManager(
                applicationScope = applicationScope,
                secureStorage = storage,
                sessionFactory = sessionFactory,
                credentialsLogin = credentialsLogin,
            )

            val lifecycle = LifecycleRegistry()
            val ctx = DefaultComponentContext(lifecycle = lifecycle)
            lifecycle.resume()
            val root = RootComponent(
                componentContext = ctx,
                sessionManager = sessionManager,
                preferences = userPreferences,
                secureStorage = storage,
            )

            // Kick off auto-restore in the background. RootComponent observes
            // sessionManager.bootstrap + activeSession and renders BootstrappingScreen
            // while this is in flight, then routes to Main (valid token) or Login
            // (no token / 401). Token validation errors are swallowed inside
            // SessionManager.loadStoredSession — never log the token value.
            applicationScope.launch {
                runCatching { sessionManager.loadStoredSession() }
                    .onFailure { ex -> Logger.w(LOG_TAG, ex) { "Auto-restore failed" } }
            }

            applicationScope.launch {
                sessionManager.activeSession.filterNotNull().first()
                    .state.filterIsInstance<SessionState.Connected>().first()
                StartupTiming.milestone("session-connected")
            }

            if (System.getProperty("puklic.dev.autotest") == "true") {
                applicationScope.launch { runAutoTest(sessionManager) }
            }

            // Opt-in update check via GitHub Releases API. Default ON; user can disable later
            // via `puklic.update.autoCheck` system property (set false) without restart logic
            // needing to change — the scheduler re-reads `enabled()` on every tick.
            val updateChecker = UpdateChecker(httpClient)
            val updateScheduler = UpdateCheckerScheduler(
                checker = updateChecker,
                scope = applicationScope,
                enabled = { System.getProperty("puklic.update.autoCheck", "true") != "false" },
            )
            updateScheduler.start()

            return DependencyGraph(
                applicationScope = applicationScope,
                platformPaths = paths,
                platformOpen = opener,
                platformClipboard = clipboard,
                secureStorage = storage,
                sessionManager = sessionManager,
                rootComponent = root,
                httpClient = httpClient,
                database = database,
                mentionResolver = RepositoryMentionResolver(userStore, channelStore, roleStore),
                emojiResolver = CdnEmojiResolver,
                updateScheduler = updateScheduler,
                screenCaptureFactory = screencastFactory,
                trayService = trayService,
            )
        }

        @Suppress("LongParameterList")
        private fun buildSession(
            token: String,
            applicationScope: CoroutineScope,
            httpClient: HttpClient,
            messageStore: MessageRepositoryImpl,
            guildStore: GuildRepositoryImpl,
            channelStore: ChannelRepositoryImpl,
            userStore: UserRepositoryImpl,
            outboundQueue: OutboundQueueImpl,
            notificationService: dev.puklic.platform.NotificationService,
            roleStore: dev.puklic.repositories.RoleStore,
            readStateStore: ReadStateRepositoryImpl,
            endpoints: DiscordEndpoints,
        ): DiscordSession {
            val sessionJob = SupervisorJob(applicationScope.coroutineContext[Job])
            val sessionScope = CoroutineScope(sessionJob + Dispatchers.Default)

            val rest = DiscordRestClient(httpClient, token, baseUrl = endpoints.apiBase)
            val gatewayTransportFactory = ktorGatewayTransportFactory(httpClient)
            val gateway = GatewayConnection(sessionScope, token, gatewayTransportFactory, gatewayUrl = endpoints.gatewayUrl)

            // Self-user id tracker — populated when Ready arrives, consumed by
            // MessageOrchestrator and by the bridge itself (issue #18: GUILD_MEMBER_UPDATE
            // filters to self only).
            val selfUserId = kotlinx.coroutines.flow.MutableStateFlow<dev.puklic.ids.UserId?>(null)

            val gatewayBridge = DiscordGatewayBridge(
                gateway = gateway,
                scope = sessionScope,
                onUnknown = { type -> Logger.d(LOG_TAG) { "Unhandled gateway event: $type" } },
                selfUserIdProvider = { selfUserId.value },
            )
            val messageBridge = DiscordMessageBridge(rest)
            val sessionBridge = DiscordSessionBridge(rest)

            val gatewayEventSource = GatewayEventSourceAdapter(gatewayBridge, sessionScope)
            val messageGateway = MessageGatewayAdapter(messageBridge, channelStore)

            sessionScope.launch {
                gatewayBridge.events
                    .filterIsInstance<dev.puklic.protocol.discord.DiscordDomainEvent.Ready>()
                    .collect { selfUserId.value = it.selfUser.id }
            }

            val messageOrchestrator = MessageOrchestrator(
                sessionScope = sessionScope,
                gatewaySource = gatewayEventSource,
                messageGateway = messageGateway,
                storage = messageStore,
                userStorage = userStore,
                outboundQueue = outboundQueue,
                selfUserIdProvider = { selfUserId.value },
            )
            val outboundWorker = OutboundMessageWorker(
                sessionScope = sessionScope,
                outboundQueue = outboundQueue,
                messageGateway = messageGateway,
                storage = messageStore,
            )
            val presence = PresenceOrchestrator(sessionScope, gatewayEventSource)
            val typing = TypingOrchestrator(
                sessionScope = sessionScope,
                gatewaySource = gatewayEventSource,
                nowEpochSeconds = { Clock.System.now().epochSeconds },
            )
            val guildOrch = GuildOrchestrator(sessionScope, gatewayEventSource, guildStore)
            val channelOrch = ChannelOrchestrator(
                sessionScope = sessionScope,
                gatewaySource = gatewayEventSource,
                storage = channelStore,
                persistenceContext = kotlinx.coroutines.Dispatchers.IO,
                roleStore = roleStore,
                // Issue #18 — owner lookup for the @everyone / owner-bypass branch in
                // Permissions.canView. Reads the current snapshot from GuildOrchestrator.
                guildOwnerProvider = { guildId ->
                    guildOrch.guilds.value.firstOrNull { it.id == guildId }?.ownerId
                },
            )
            val userOrch = UserOrchestrator(sessionScope, gatewayEventSource, userStore)
            val dmListOrch = dev.puklic.repositories.DmListOrchestrator(sessionScope, gatewayEventSource)
            val voiceStateRepo = dev.puklic.repositories.VoiceStateRepository(sessionScope, gatewayEventSource)
            val readStateOrch = dev.puklic.repositories.ReadStateOrchestrator(
                sessionScope = sessionScope,
                gatewaySource = gatewayEventSource,
                storage = readStateStore,
            )
            val orchestrators = Orchestrators(
                messages = messageOrchestrator,
                outboundWorker = outboundWorker,
                presence = presence,
                typing = typing,
                guild = guildOrch,
                channel = channelOrch,
                user = userOrch,
                dms = dmListOrch,
                voiceStates = voiceStateRepo,
                readState = readStateOrch,
            )
            outboundWorker.start()

            // Issue #13 — desktop notifications. Session-scoped dispatcher subscribes to
            // gateway MessageCreated events and forwards DM / mention messages to the
            // per-platform NotificationService. See architect-report 2026-05-24-notifications.md.
            @Suppress("UNUSED_VARIABLE")
            val notificationDispatcher = NotificationDispatcher(
                sessionScope = sessionScope,
                gatewaySource = gatewayEventSource,
                channelRepository = channelStore,
                notificationService = notificationService,
                selfUserIdProvider = { selfUserId.value },
                // Issue #18 — gate guild notifications on the same visibility filter as the UI.
                visibilityCheck = channelOrch,
            )

            val transport = SessionTransportImpl(
                bridge = sessionBridge,
                gateway = gateway,
                scope = sessionScope,
            )

            // Voice wiring — behind VoiceFeatureFlag.ENABLED (slice 9/10 of
            // docs/03_infrastructure/architect-reports/2026-05-23-voice.md §13).
            val voiceClient: dev.puklic.voice.VoiceClient =
                if (dev.puklic.session.VoiceFeatureFlag.ENABLED) {
                    val mainGatewayBridge = MainGatewayBridgeAdapter(
                        gateway = gateway,
                        bridge = gatewayBridge,
                        scope = sessionScope,
                        restClient = rest,
                        messageBridge = messageBridge,
                    )
                    dev.puklic.voice.DefaultVoiceClient(
                        applicationScope = sessionScope,
                        mainGateway = mainGatewayBridge,
                        selfUserIdProvider = { selfUserId.value },
                        voiceTransportFactory = dev.puklic.voice.gateway
                            .ktorVoiceGatewayTransportFactory(httpClient),
                    )
                } else {
                    dev.puklic.voice.NoOpVoiceClient()
                }

            // Issue #17 — bridge the protocol-discord `DiscordSessionBridge.createOrOpenDm`
            // surface to the session-layer `DmCreator` seam without leaking the protocol
            // module's types into `:shared:session`.
            val dmCreator = dev.puklic.session.DmCreator { recipientId ->
                sessionBridge.createOrOpenDm(recipientId)
            }
            // Issue #80 — friend-request + invite-accept REST seams.
            val friendInviter = dev.puklic.session.FriendInviter { username, discriminator ->
                sessionBridge.addFriend(username, discriminator)
            }
            val serverJoiner = dev.puklic.session.ServerJoiner { code ->
                sessionBridge.joinServer(code)
            }

            return DiscordSession(
                applicationScope = applicationScope,
                token = token,
                transport = transport,
                orchestrators = orchestrators,
                voiceClient = voiceClient,
                dmCreator = dmCreator,
                friendInviter = friendInviter,
                serverJoiner = serverJoiner,
            )
        }

        @Suppress("MagicNumber", "NestedBlockDepth", "LongMethod")
        private suspend fun runAutoTest(sessionManager: SessionManager) {
            Logger.i(LOG_TAG) { "auto-test: waiting for active session" }
            val session = sessionManager.activeSession.filterNotNull().first()
            Logger.i(LOG_TAG) { "auto-test: session present, awaiting Connected" }
            session.state.filterIsInstance<SessionState.Connected>().first()
            val orch = session.orchestrators ?: run {
                Logger.w(LOG_TAG) { "auto-test: orchestrators null, abort" }
                return
            }
            Logger.i(LOG_TAG) { "auto-test: connected, awaiting guilds" }
            val guilds = orch.guild.guilds.filter { it.isNotEmpty() }.first()
            Logger.i(LOG_TAG) { "auto-test: iterating ${guilds.size} guild(s)" }
            for (guild in guilds) {
                runCatching {
                    Logger.i(LOG_TAG) {
                        "auto-test: testing guild id=${guild.id.value} name=${guild.name}"
                    }
                    session.transport.lazyRequestGuild(guild.id, emptyList())
                    delay(200L)
                    val channels = runCatching {
                        orch.channel.channelsForGuild(guild.id).filter { it.isNotEmpty() }.first()
                    }.getOrElse {
                        Logger.w(LOG_TAG) { "auto-test: no channels for guild ${guild.name}: ${it.message}" }
                        emptyList()
                    }
                    val textChannels = channels
                        .filterIsInstance<GuildTextChannel>()
                        .sortedBy { it.position }
                        .take(5)
                    Logger.i(LOG_TAG) {
                        "auto-test: guild=${guild.name} testing ${textChannels.size} text channels"
                    }
                    for (channel in textChannels) {
                        runCatching {
                            val result = orch.messages.loadInitial(channel.id, pageSize = 50)
                            val count = result.getOrNull() ?: -1
                            val err = result.exceptionOrNull()?.message?.take(80)
                            Logger.i(LOG_TAG) {
                                "auto-test: guild=${guild.name} channel=${channel.name ?: channel.id.value} loaded=$count err=$err"
                            }
                        }.onFailure {
                            Logger.w(LOG_TAG) {
                                "auto-test: loadInitial threw for ${channel.id.value}: ${it::class.simpleName}: ${it.message?.take(80)}"
                            }
                        }
                    }
                }.onFailure {
                    Logger.w(LOG_TAG) {
                        "auto-test: guild iteration failed for ${guild.name}: ${it::class.simpleName}: ${it.message?.take(80)}"
                    }
                }
            }
            // DMs
            val dms = runCatching {
                orch.dms.dms.filter { it.isNotEmpty() }.first()
            }.getOrElse {
                Logger.w(LOG_TAG) { "auto-test: no DMs available: ${it.message}" }
                emptyList()
            }
            Logger.i(LOG_TAG) { "auto-test: iterating ${dms.size} DM(s) (first 3)" }
            for (dm in dms.take(3)) {
                runCatching {
                    val result = orch.messages.loadInitial(dm.id, pageSize = 50)
                    val count = result.getOrNull() ?: -1
                    val err = result.exceptionOrNull()?.message?.take(80)
                    val label = dm.recipients.firstOrNull()?.username ?: dm.id.value
                    Logger.i(LOG_TAG) {
                        "auto-test: DM channel=$label loaded=$count err=$err"
                    }
                }.onFailure {
                    Logger.w(LOG_TAG) {
                        "auto-test: DM loadInitial threw for ${dm.id.value}: ${it::class.simpleName}: ${it.message?.take(80)}"
                    }
                }
            }
            Logger.i(LOG_TAG) { "auto-test: COMPLETE all guilds tested" }
        }

        private fun detectOs(): DesktopOs {
            val osName = System.getProperty("os.name")?.lowercase().orEmpty()
            return when {
                "mac" in osName || "darwin" in osName -> DesktopOs.MacOs
                "windows" in osName -> DesktopOs.Windows
                else -> DesktopOs.Linux
            }
        }
    }

    /** Closed set of desktop hosts Puklic ships on. */
    public enum class DesktopOs { Linux, MacOs, Windows }
}
