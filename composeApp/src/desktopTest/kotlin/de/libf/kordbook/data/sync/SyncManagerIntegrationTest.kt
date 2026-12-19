package de.libf.kordbook.data.sync

import de.libf.kordbook.data.model.ChordFormat
import de.libf.kordbook.data.model.ChordOrigin
import de.libf.kordbook.data.model.Chords
import de.libf.kordbook.data.model.LocalChordOrigin
import de.libf.kordbook.data.model.SearchResult
import de.libf.kordbook.data.repository.ChordsRepository
import de.libf.kordbook.data.sources.remote.UltimateGuitarApiFetcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

private class FakeLocalOrigin : LocalChordOrigin() {
    override val REMOTE_SOURCE = false
    override fun getAllChordsFlow(): Flow<Pair<ChordOrigin, List<SearchResult>>> = flowOf()
    override suspend fun storeChords(chords: Chords) {}
    override suspend fun deleteChords(chords: Chords) {}
    override fun haveChords(chords: Chords): Flow<Boolean> = flowOf(false)
    override suspend fun fetchSongByUrl(url: String): Chords? = null
    override suspend fun fetchSongBySearchResult(searchResult: SearchResult): Chords? = null
    override suspend fun searchSongs(query: String, page: Int): List<SearchResult> = emptyList()
    override fun searchSongsFlow(query: String): Flow<Pair<ChordOrigin, List<SearchResult>>> = flowOf()
    override suspend fun getSearchSuggestions(query: String): List<SearchResult> = emptyList()
}

private class NamedDiscovery(private val name: String) : ServiceDiscovery by NoopServiceDiscovery {
    override fun deviceName() = name
}

class SyncManagerIntegrationTest {
    private class Node(val repo: ChordsRepository, val sync: SyncManager)

    private val nodes = mutableListOf<Node>()
    private var port = 0

    @BeforeTest
    fun setUp() {
        startKoin {
            modules(module {
                single<LocalChordOrigin> { FakeLocalOrigin() }
                single { UltimateGuitarApiFetcher() }
            })
        }
        port = ServerSocket(0).use { it.localPort }
    }

    @AfterTest
    fun tearDown() {
        nodes.forEach { it.sync.stop() }
        stopKoin()
    }

    private fun node(name: String): Node {
        val repo = ChordsRepository()
        return Node(repo, SyncManager(repo, NamedDiscovery(name))).also { nodes += it }
    }

    private fun song(url: String, text: String = "Am G") = Chords(
        url = url, id = url, songName = "Song $url", songId = "s", artist = "Artist", artistId = "a",
        origin = "Local", chords = text, format = ChordFormat.NULL,
    )

    private fun await(what: String, timeoutMs: Long = 5000, cond: () -> Boolean) = runBlocking {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > end) fail("Timed out waiting for $what")
            delay(20)
        }
    }

    private fun setup(): Triple<Node, Node, Node> {
        val master = node("master")
        master.sync.startHosting(port)
        val c1 = node("client1")
        val c2 = node("client2")
        c1.sync.connect("127.0.0.1", port)
        c2.sync.connect("127.0.0.1", port)
        await("clients connected") {
            c1.sync.status.value is SyncStatus.Connected && c2.sync.status.value is SyncStatus.Connected &&
                master.sync.peers.value.size == 3
        }
        return Triple(master, c1, c2)
    }

    @Test
    fun masterServesWebViewer() {
        val master = node("master")
        master.sync.startHosting(port)
        await("hosting") { master.sync.status.value is SyncStatus.Hosting }
        val http = java.net.http.HttpClient.newHttpClient()
        fun get(path: String) = http.send(
            java.net.http.HttpRequest.newBuilder(java.net.URI("http://127.0.0.1:$port$path")).build(),
            java.net.http.HttpResponse.BodyHandlers.ofString(),
        )
        val index = get("/")
        assertEquals(200, index.statusCode())
        assertTrue(index.body().contains("viewer.js"))
        val js = get("/viewer.js")
        assertEquals(200, js.statusCode())
        assertTrue(js.body().isNotBlank())
        assertTrue(js.headers().firstValue("Content-Type").orElse("").contains("javascript"))
    }

    @Test
    fun clientConnectsAndMasterListsPeers() {
        val master = node("master")
        master.sync.startHosting(port)
        val c1 = node("client1")
        c1.sync.connect("127.0.0.1", port)
        await("connected") { c1.sync.status.value is SyncStatus.Connected }
        await("peers") { master.sync.peers.value.size == 2 }
        assertEquals(listOf("master", "client1"), master.sync.peers.value)
    }

    @Test
    fun masterSongReachesClient() {
        val (master, c1, _) = setup()
        master.repo.chordsToDisplay.value = song("http://x/1", "C F G")
        await("song on client") { c1.repo.chordsToDisplay.value.url == "http://x/1" }
        assertEquals("C F G", c1.repo.chordsToDisplay.value.chords)
    }

    @Test
    fun clientTransposeReachesEveryone() {
        val (master, c1, c2) = setup()
        c1.sync.setTranspose(3)
        await("transpose") { master.sync.shared.value.transpose == 3 && c2.sync.shared.value.transpose == 3 }
    }

    @Test
    fun clientsCanControlFalseBlocksClients() {
        val (master, c1, c2) = setup()
        master.sync.setClientsCanControl(false)
        await("canControl false") { !c1.sync.canControl.value && !c2.sync.canControl.value }
        c1.sync.setTranspose(5)
        runBlocking { delay(500) }
        assertEquals(0, master.sync.shared.value.transpose)
        master.sync.setTranspose(1)
        await("master transpose") { c1.sync.shared.value.transpose == 1 && c2.sync.shared.value.transpose == 1 }
    }

    @Test
    fun unfollowedClientKeepsItsSong() {
        val (master, c1, _) = setup()
        master.repo.chordsToDisplay.value = song("http://x/1")
        await("song 1") { c1.repo.chordsToDisplay.value.url == "http://x/1" }
        c1.sync.setFollowing(false)
        master.repo.chordsToDisplay.value = song("http://x/2")
        await("master shared song 2") { master.sync.shared.value.song?.url == "http://x/2" }
        runBlocking { delay(500) }
        assertEquals("http://x/1", c1.repo.chordsToDisplay.value.url)
        await("client shared song 2") { c1.sync.shared.value.song?.url == "http://x/2" }
        c1.sync.setFollowing(true)
        await("jump to song 2") { c1.repo.chordsToDisplay.value.url == "http://x/2" }
    }

    @Test
    fun stoppedClientLeavesPeers() {
        val (master, c1, _) = setup()
        c1.sync.stop()
        await("peers back to 2") { master.sync.peers.value.size == 2 }
        c1.sync.status.value.let { assertEquals(SyncStatus.Off, it) }
    }

    private fun nodeWith(name: String, store: KeyValueStore): Node {
        val repo = ChordsRepository()
        return Node(repo, SyncManager(repo, NamedDiscovery(name), store)).also { nodes += it }
    }

    @Test
    fun rolesAreResumedAfterRestart() {
        val masterStore = InMemoryKeyValueStore()
        val clientStore = InMemoryKeyValueStore()
        val master = nodeWith("Master", masterStore)
        master.sync.startHosting(port)
        master.sync.setClientsCanControl(false)
        val client = nodeWith("Client", clientStore)
        client.sync.connect("127.0.0.1", port)
        await("client connected") { client.sync.status.value is SyncStatus.Connected }

        // "Restart" both devices with their stored settings.
        master.sync.shutdownForTest()
        client.sync.shutdownForTest()
        val master2 = nodeWith("Master", masterStore)
        val client2 = nodeWith("Client", clientStore)
        await("master resumed") { master2.sync.status.value is SyncStatus.Hosting }
        assertEquals(false, master2.sync.clientsCanControl.value)
        await("client resumed") { client2.sync.status.value is SyncStatus.Connected }

        // Disconnecting on purpose forgets the master.
        client2.sync.stop()
        val client3 = nodeWith("Client", clientStore)
        assertEquals(SyncStatus.Off, client3.sync.status.value)
    }
}
