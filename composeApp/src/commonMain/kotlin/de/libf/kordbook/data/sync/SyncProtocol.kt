package de.libf.kordbook.data.sync

import de.libf.kordbook.data.model.ChordFormat
import de.libf.kordbook.data.model.Chords
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val SYNC_DEFAULT_PORT = 48231
const val SYNC_SERVICE_TYPE = "_kordbook._tcp"
const val SYNC_WS_PATH = "/sync"

val syncJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "type"
}

/** Serializable copy of [Chords], so a song can be shown on devices that don't have it. */
@Serializable
data class SyncSong(
    val url: String,
    val id: String,
    val songName: String,
    val songId: String,
    val artist: String,
    val artistId: String,
    val versions: List<SyncSong> = emptyList(),
    val origin: String,
    val rating: Double? = null,
    val votes: Double? = null,
    val version: String? = null,
    val tonality: String? = null,
    val capo: String? = null,
    val chords: String? = null,
    val format: String,
) {
    fun toChords(): Chords = Chords(
        url = url,
        id = id,
        songName = songName,
        songId = songId,
        artist = artist,
        artistId = artistId,
        versions = versions.map { it.toChords() },
        origin = origin,
        rating = rating,
        votes = votes,
        version = version,
        tonality = tonality,
        capo = capo,
        chords = chords,
        format = ChordFormat.entries.firstOrNull { it.name == format } ?: ChordFormat.NULL,
    )
}

/** Versions are only needed one level deep (for the version picker), so they are sent without their own versions. */
fun Chords.toSyncSong(includeVersions: Boolean = true): SyncSong = SyncSong(
    url = url,
    id = id,
    songName = songName,
    songId = songId,
    artist = artist,
    artistId = artistId,
    versions = if (includeVersions) versions.map { it.toSyncSong(false) } else emptyList(),
    origin = origin,
    rating = rating,
    votes = votes,
    version = version,
    tonality = tonality,
    capo = capo,
    chords = if (includeVersions) chords else null,
    format = format.name,
)

/**
 * The state shared by all devices. Per-device settings (font size, theme, ...) are deliberately not part of it.
 *
 * [position] is the source line of the song shown in the middle of the screen, the fraction being the
 * position within that line. Source lines are used because each device wraps lines differently.
 */
@Serializable
data class SessionState(
    val song: SyncSong? = null,
    val transpose: Int = 0,
    val autoScrollSpeed: Float = 0f,
    val autoScrollLeader: String? = null,
    val position: Float = 0f,
    val positionOrigin: String? = null,
    /** Local counter so the UI notices repeated positions; not meaningful across devices. */
    val positionSeq: Long = 0,
)

@Serializable
sealed class SyncMessage {
    /** Client -> master, first message after connecting. */
    @Serializable @SerialName("hello")
    data class Hello(val deviceId: String, val name: String) : SyncMessage()

    /** Master -> client, full state after connecting. */
    @Serializable @SerialName("snapshot")
    data class Snapshot(val state: SessionState) : SyncMessage()

    /** Master -> clients, names of all connected devices including the master. */
    @Serializable @SerialName("peers")
    data class Peers(val names: List<String>) : SyncMessage()

    /** Master -> clients, whether clients may change the shared state or only watch. */
    @Serializable @SerialName("permissions")
    data class Permissions(val clientsCanControl: Boolean) : SyncMessage()

    @Serializable @SerialName("song")
    data class SetSong(val origin: String, val song: SyncSong) : SyncMessage()

    @Serializable @SerialName("transpose")
    data class SetTranspose(val origin: String, val transpose: Int) : SyncMessage()

    @Serializable @SerialName("autoscroll")
    data class SetAutoScroll(val origin: String, val speed: Float) : SyncMessage()

    @Serializable @SerialName("position")
    data class SetPosition(val origin: String, val songUrl: String, val line: Float) : SyncMessage()
}

/** Applies a state-changing message. The master applies them in arrival order, which makes the last write win. */
fun SessionState.reduce(msg: SyncMessage): SessionState = when (msg) {
    is SyncMessage.Snapshot -> msg.state.copy(positionSeq = positionSeq + 1)
    is SyncMessage.SetSong ->
        if (msg.song.url == song?.url) copy(song = msg.song)
        else SessionState(
            song = msg.song,
            autoScrollSpeed = 0f,
            positionOrigin = msg.origin,
            positionSeq = positionSeq + 1,
        )
    is SyncMessage.SetTranspose -> copy(transpose = msg.transpose)
    is SyncMessage.SetAutoScroll -> copy(
        autoScrollSpeed = msg.speed,
        autoScrollLeader = if (msg.speed == 0f) null else msg.origin,
    )
    is SyncMessage.SetPosition ->
        if (msg.songUrl != song?.url) this
        else copy(position = msg.line, positionOrigin = msg.origin, positionSeq = positionSeq + 1)
    is SyncMessage.Hello, is SyncMessage.Peers, is SyncMessage.Permissions -> this
}
