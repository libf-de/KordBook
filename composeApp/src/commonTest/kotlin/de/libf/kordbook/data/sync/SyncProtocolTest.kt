package de.libf.kordbook.data.sync

import de.libf.kordbook.data.model.ChordFormat
import de.libf.kordbook.data.model.Chords
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncConversionTest {
    @Test
    fun chordsSyncSongRoundTrip() {
        fun chords(url: String, text: String?, versions: List<Chords> = emptyList()) = Chords(
            url = url, id = "id$url", songName = "S", songId = "sid", artist = "A", artistId = "aid",
            versions = versions, origin = "Local", rating = 3.0, votes = 2.0, version = "v",
            tonality = "C", capo = "1", chords = text, format = ChordFormat.NULL,
        )
        val original = chords("u", "C G", listOf(chords("u2", "ignored"), chords("u3", "ignored")))
        val sync = original.toSyncSong()
        assertEquals(2, sync.versions.size)
        assertTrue(sync.versions.all { it.chords == null && it.versions.isEmpty() })
        val back = syncJson.decodeFromString(SyncSong.serializer(), syncJson.encodeToString(SyncSong.serializer(), sync)).toChords()
        assertEquals(original.copy(versions = original.versions.map { it.copy(chords = null) }), back)
        assertEquals(ChordFormat.NULL, back.format)
    }
}
