package de.libf.kordbook.data.sync

import de.libf.kordbook.data.model.Chords
import de.libf.kordbook.data.repository.ChordsRepository
import io.github.aakira.napier.Napier
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.http.ContentType
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random
import io.ktor.client.engine.cio.CIO as ClientCIO
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.cio.CIO as ServerCIO
import io.ktor.server.websocket.WebSockets as ServerWebSockets

sealed interface SyncStatus {
    data object Off : SyncStatus
    data class Hosting(val port: Int, val addresses: List<String>) : SyncStatus
    data class Connecting(val host: String, val port: Int, val error: String? = null) : SyncStatus
    data class Connected(val host: String, val port: Int) : SyncStatus
    data class Failed(val message: String) : SyncStatus
}

/**
 * Keeps the [SessionState] of all devices in sync. One device hosts a WebSocket server (the master), the others
 * connect to it. Every device may change the state: clients send changes to the master, the master applies all
 * changes in arrival order and broadcasts them to every client (including the sender), so all devices converge.
 *
 * The current song is synced through [ChordsRepository.chordsToDisplay]; transpose, auto-scroll and position are
 * mirrored by the chord screens via [shared] and the `set*` functions.
 */
class SyncManager(
    private val repo: ChordsRepository,
    private val discovery: ServiceDiscovery,
    private val settings: KeyValueStore = InMemoryKeyValueStore(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val deviceId: String = Random.nextLong().toULong().toString(36)
    val deviceName: String by lazy { discovery.deviceName() }

    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Off)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    private val _following = MutableStateFlow(true)
    val following: StateFlow<Boolean> = _following.asStateFlow()

    private val _shared = MutableStateFlow(SessionState())
    /** Latest known global state. Only meaningful while [linked]. */
    val shared: StateFlow<SessionState> = _shared.asStateFlow()

    private val _peers = MutableStateFlow<List<String>>(emptyList())
    val peers: StateFlow<List<String>> = _peers.asStateFlow()

    private val _clientsCanControl = MutableStateFlow(true)
    /** On the master its own setting, on clients what the master allows. */
    val clientsCanControl: StateFlow<Boolean> = _clientsCanControl.asStateFlow()

    /** Whether local changes are sent at all; clients may be limited to watching by the master. */
    val canControl: StateFlow<Boolean> = combine(_status, _clientsCanControl) { status, allowed ->
        status !is SyncStatus.Connected || allowed
    }.stateIn(scope, SharingStarted.Eagerly, true)

    /** Following a master that only allows watching: all controls are hidden. */
    val viewOnly: StateFlow<Boolean> = combine(_status, _following, _clientsCanControl) { status, following, allowed ->
        status is SyncStatus.Connected && following && !allowed
    }.stateIn(scope, SharingStarted.Eagerly, false)

    /** True while connected (or hosting) and following, i.e. local changes are sent and remote ones applied. */
    val linked: StateFlow<Boolean> = combine(_status, _following) { status, following ->
        following && (status is SyncStatus.Hosting || status is SyncStatus.Connected)
    }.stateIn(scope, SharingStarted.Eagerly, false)

    // Synchronous versions of the flows above; those lag behind by a dispatch.
    private fun isLinked(): Boolean = _following.value &&
        (_status.value is SyncStatus.Hosting || _status.value is SyncStatus.Connected)
    private fun mayControl(): Boolean = _status.value !is SyncStatus.Connected || _clientsCanControl.value

    private val _remoteSongOpened = MutableSharedFlow<Chords>(extraBufferCapacity = 1)
    /** Emits when another device switched the song, so screens that don't show chords can open it. */
    val remoteSongOpened: SharedFlow<Chords> = _remoteSongOpened

    private val stateMutex = Mutex()

    // Master
    private var server: ApplicationEngine? = null
    private val clients = mutableMapOf<WebSocketSession, SyncMessage.Hello>()

    // Client
    private var clientJob: Job? = null
    private val clientOutgoing = Channel<SyncMessage>(Channel.UNLIMITED)

    init {
        // Resume the role from the last run, so a restarted device rejoins on its own.
        when (settings.get(KEY_ROLE)) {
            ROLE_MASTER -> {
                _clientsCanControl.value = settings.get(KEY_CLIENTS_CAN_CONTROL) != "false"
                startHosting(settings.get(KEY_PORT)?.toIntOrNull() ?: SYNC_DEFAULT_PORT)
            }
            ROLE_CLIENT -> settings.get(KEY_HOST)?.let { host ->
                connect(host, settings.get(KEY_PORT)?.toIntOrNull() ?: SYNC_DEFAULT_PORT)
            }
        }

        scope.launch {
            repo.chordsToDisplay.collect { chords ->
                if (chords.url.isNotEmpty() && chords.url != _shared.value.song?.url) {
                    publish(SyncMessage.SetSong(deviceId, chords.toSyncSong()))
                }
            }
        }
    }

    fun setTranspose(transpose: Int) {
        if (transpose != _shared.value.transpose) publish(SyncMessage.SetTranspose(deviceId, transpose))
    }

    fun setAutoScrollSpeed(speed: Float) {
        if (speed != _shared.value.autoScrollSpeed || _shared.value.autoScrollLeader != deviceId)
            publish(SyncMessage.SetAutoScroll(deviceId, speed))
    }

    fun setPosition(songUrl: String, line: Float) {
        publish(SyncMessage.SetPosition(deviceId, songUrl, line))
    }

    fun setFollowing(follow: Boolean) {
        if (_following.value == follow) return
        _following.value = follow
        if (follow) {
            // Jump to the current shared state; a null origin makes every screen apply the position.
            _shared.update { it.copy(positionOrigin = null, positionSeq = it.positionSeq + 1) }
            applySongLocally(_shared.value)
        }
    }

    /** Master only. */
    fun setClientsCanControl(allowed: Boolean) {
        if (_status.value !is SyncStatus.Hosting) return
        _clientsCanControl.value = allowed
        settings.set(KEY_CLIENTS_CAN_CONTROL, allowed.toString())
        scope.launch { stateMutex.withLock { broadcast(SyncMessage.Permissions(allowed)) } }
    }

    fun startHosting(port: Int = SYNC_DEFAULT_PORT) {
        shutdown()
        remember(ROLE_MASTER, host = null, port = port)
        val current = repo.chordsToDisplay.value
        _shared.value = SessionState(song = current.takeIf { it.url.isNotEmpty() }?.toSyncSong())
        try {
            server = embeddedServer(ServerCIO, port = port) {
                install(ServerWebSockets) {
                    pingPeriodMillis = 5_000
                    timeoutMillis = 15_000
                }
                routing {
                    get("/") { call.respondText(WebViewerAssets.indexHtml, ContentType.Text.Html) }
                    get("/viewer.js") { call.respondText(WebViewerAssets.viewerJs, ContentType.Application.JavaScript) }
                    webSocket(SYNC_WS_PATH) { handleClient(this) }
                }
            }.start(wait = false)
            discovery.advertise(deviceName, port)
            _status.value = SyncStatus.Hosting(port, discovery.localAddresses())
            _peers.value = listOf(deviceName)
        } catch (e: Exception) {
            Napier.e("Could not start sync server", e)
            server = null
            _status.value = SyncStatus.Failed("Could not start server: ${e.message}")
        }
    }

    fun connect(host: String, port: Int = SYNC_DEFAULT_PORT) {
        shutdown()
        remember(ROLE_CLIENT, host, port)
        _clientsCanControl.value = true
        clientJob = scope.launch { runClient(host, port) }
    }

    /** Ends hosting or the connection on purpose, so it is not resumed on the next start. */
    fun stop() {
        shutdown()
        remember(role = null, host = null, port = null)
    }

    /** Simulates the app being closed: stops everything but keeps the remembered role. */
    internal fun shutdownForTest() = shutdown()

    private fun remember(role: String?, host: String?, port: Int?) {
        settings.set(KEY_ROLE, role)
        settings.set(KEY_HOST, host)
        settings.set(KEY_PORT, port?.toString())
    }

    private fun shutdown() {
        clientJob?.cancel()
        clientJob = null
        server?.let { srv ->
            discovery.stopAdvertising()
            scope.launch { srv.stop(500, 1_000) }
        }
        server = null
        clients.clear()
        _peers.value = emptyList()
        _status.value = SyncStatus.Off
    }

    fun browse() = discovery.browse()

    private fun publish(msg: SyncMessage) {
        if (!isLinked() || !mayControl()) return
        scope.launch {
            when (_status.value) {
                is SyncStatus.Hosting -> applyAndBroadcast(msg)
                is SyncStatus.Connected -> {
                    // Optimistic; the master echoes the message back in its final order.
                    stateMutex.withLock { _shared.update { it.reduce(msg) } }
                    clientOutgoing.send(msg)
                }
                else -> {}
            }
        }
    }

    /** Master only: the single place where the global order of changes is decided. */
    private suspend fun applyAndBroadcast(msg: SyncMessage) {
        stateMutex.withLock {
            _shared.update { it.reduce(msg) }
            if (msg is SyncMessage.SetSong && msg.origin != deviceId) applySongLocally(_shared.value)
            broadcast(msg)
        }
    }

    private suspend fun broadcast(msg: SyncMessage) {
        val text = syncJson.encodeToString(SyncMessage.serializer(), msg)
        clients.keys.toList().forEach { session ->
            try {
                session.send(Frame.Text(text))
            } catch (e: Exception) {
                Napier.w("Could not send to sync client: ${e.message}")
            }
        }
    }

    private suspend fun handleClient(session: DefaultWebSocketServerSession) {
        val hello = (session.incoming.receiveCatching().getOrNull() as? Frame.Text)
            ?.let { decode(it.readText()) as? SyncMessage.Hello }
        if (hello == null) {
            session.close()
            return
        }

        stateMutex.withLock {
            session.send(Frame.Text(syncJson.encodeToString(SyncMessage.serializer(), SyncMessage.Snapshot(_shared.value))))
            session.send(Frame.Text(syncJson.encodeToString(SyncMessage.serializer(), SyncMessage.Permissions(_clientsCanControl.value))))
            clients[session] = hello
        }
        broadcastPeers()

        try {
            for (frame in session.incoming) {
                if (frame !is Frame.Text) continue
                when (val msg = decode(frame.readText())) {
                    is SyncMessage.SetSong, is SyncMessage.SetTranspose,
                    is SyncMessage.SetAutoScroll, is SyncMessage.SetPosition ->
                        if (_clientsCanControl.value) applyAndBroadcast(msg)
                        else stateMutex.withLock {
                            // Sent before the client learned it may only watch; undo its optimistic change.
                            session.send(Frame.Text(syncJson.encodeToString(
                                SyncMessage.serializer(), SyncMessage.Snapshot(_shared.value)
                            )))
                        }
                    else -> {}
                }
            }
        } finally {
            stateMutex.withLock { clients.remove(session) }
            // Nobody else knows the leader's scroll speed in pixels, so auto-scroll stops with it.
            if (_shared.value.autoScrollLeader == hello.deviceId) {
                applyAndBroadcast(SyncMessage.SetAutoScroll(hello.deviceId, 0f))
            }
            broadcastPeers()
        }
    }

    private suspend fun broadcastPeers() {
        val names = listOf(deviceName) + stateMutex.withLock { clients.values.map { it.name } }
        _peers.value = names
        stateMutex.withLock { broadcast(SyncMessage.Peers(names)) }
    }

    private suspend fun runClient(host: String, port: Int) {
        val client = HttpClient(ClientCIO) {
            install(ClientWebSockets) { pingInterval = 5_000 }
        }
        try {
            var lastError: String? = null
            while (scope.isActive) {
                _status.value = SyncStatus.Connecting(host, port, lastError)
                try {
                    client.webSocket(host = host, port = port, path = SYNC_WS_PATH) {
                        // Changes made while disconnected are dropped; the snapshot is the truth.
                        while (clientOutgoing.tryReceive().isSuccess) { /* drain */ }
                        send(Frame.Text(syncJson.encodeToString(
                            SyncMessage.serializer(), SyncMessage.Hello(deviceId, deviceName)
                        )))
                        _status.value = SyncStatus.Connected(host, port)
                        lastError = null

                        val sender = launch {
                            for (msg in clientOutgoing) {
                                send(Frame.Text(syncJson.encodeToString(SyncMessage.serializer(), msg)))
                            }
                        }
                        try {
                            for (frame in incoming) {
                                if (frame is Frame.Text) decode(frame.readText())?.let { onMasterMessage(it) }
                            }
                        } finally {
                            sender.cancel()
                        }
                    }
                    lastError = "Connection lost"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Napier.w("Sync connection failed: ${e.message}")
                    lastError = e.message ?: "Connection failed"
                }
                _peers.value = emptyList()
                delay(2_000)
            }
        } finally {
            client.close()
        }
    }

    private suspend fun onMasterMessage(msg: SyncMessage) {
        when (msg) {
            is SyncMessage.Peers -> _peers.value = msg.names
            is SyncMessage.Permissions -> _clientsCanControl.value = msg.clientsCanControl
            is SyncMessage.Hello -> {}
            else -> {
                val newState = stateMutex.withLock { _shared.updateAndGet { it.reduce(msg) } }
                if (msg is SyncMessage.Snapshot && newState.song == null) {
                    // Master has no song yet, so offer ours.
                    val current = repo.chordsToDisplay.value
                    if (current.url.isNotEmpty()) publish(SyncMessage.SetSong(deviceId, current.toSyncSong()))
                } else if (msg is SyncMessage.Snapshot || (msg is SyncMessage.SetSong && msg.origin != deviceId)) {
                    applySongLocally(newState)
                }
            }
        }
    }

    private fun applySongLocally(state: SessionState) {
        if (!isLinked()) return
        val song = state.song ?: return
        if (song.url == repo.chordsToDisplay.value.url) return
        val chords = song.toChords()
        repo.chordsToDisplay.value = chords
        _remoteSongOpened.tryEmit(chords)
    }

    private fun decode(text: String): SyncMessage? = try {
        syncJson.decodeFromString(SyncMessage.serializer(), text)
    } catch (e: Exception) {
        Napier.w("Invalid sync message: ${e.message}")
        null
    }

    private companion object {
        const val KEY_ROLE = "sync.role"
        const val KEY_HOST = "sync.host"
        const val KEY_PORT = "sync.port"
        const val KEY_CLIENTS_CAN_CONTROL = "sync.clientsCanControl"
        const val ROLE_MASTER = "master"
        const val ROLE_CLIENT = "client"
    }
}
