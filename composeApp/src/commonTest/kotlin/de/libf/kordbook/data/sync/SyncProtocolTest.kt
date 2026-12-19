package de.libf.kordbook.data.sync

import de.libf.kordbook.data.model.ChordFormat
import de.libf.kordbook.data.model.Chords
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncProtocolTest {
    private fun song(url: String, chords: String? = "Am G", versions: List<SyncSong> = emptyList()) = SyncSong(
        url = url, id = "id", songName = "Song", songId = "sid", artist = "Artist", artistId = "aid",
        versions = versions, origin = "Local", rating = 4.5, votes = 10.0, version = "1",
        tonality = "Am", capo = "2", chords = chords, format = ChordFormat.NULL.name,
    )

    private fun roundTrip(msg: SyncMessage): String {
        val text = syncJson.encodeToString(SyncMessage.serializer(), msg)
        assertEquals(msg, syncJson.decodeFromString(SyncMessage.serializer(), text))
        return text
    }

    @Test
    fun allMessagesRoundTripWithDiscriminator() {
        val cases = listOf(
            SyncMessage.Hello("d", "n") to "hello",
            SyncMessage.Snapshot(SessionState(song = song("u"), transpose = 2, autoScrollSpeed = 1.5f)) to "snapshot",
            SyncMessage.Peers(listOf("a", "b")) to "peers",
            SyncMessage.Permissions(false) to "permissions",
            SyncMessage.SetSong("o", song("u", versions = listOf(song("v", null)))) to "song",
            SyncMessage.SetTranspose("o", -3) to "transpose",
            SyncMessage.SetAutoScroll("o", 2f) to "autoscroll",
            SyncMessage.SetPosition("o", "u", 4.25f) to "position",
        )
        for ((msg, type) in cases) {
            val text = roundTrip(msg)
            assertTrue(text.contains("\"type\":\"$type\""), "expected type $type in $text")
        }
    }

    @Test
    fun setSongWithNewUrlResetsState() {
        val s0 = SessionState(song = song("a"), transpose = 3, autoScrollSpeed = 2f, autoScrollLeader = "x", position = 5f, positionSeq = 7)
        val s1 = s0.reduce(SyncMessage.SetSong("o", song("b")))
        assertEquals("b", s1.song?.url)
        assertEquals(0, s1.transpose)
        assertEquals(0f, s1.autoScrollSpeed)
        assertNull(s1.autoScrollLeader)
        assertEquals(0f, s1.position)
        assertEquals("o", s1.positionOrigin)
        assertEquals(8, s1.positionSeq)
    }

    @Test
    fun setSongWithSameUrlKeepsTranspose() {
        val s0 = SessionState(song = song("a"), transpose = 3, positionSeq = 7)
        val s1 = s0.reduce(SyncMessage.SetSong("o", song("a", chords = "new")))
        assertEquals(3, s1.transpose)
        assertEquals("new", s1.song?.chords)
        assertEquals(7, s1.positionSeq)
    }

    @Test
    fun setPositionForOtherSongIsIgnored() {
        val s0 = SessionState(song = song("a"))
        assertEquals(s0, s0.reduce(SyncMessage.SetPosition("o", "other", 3f)))
        val s1 = s0.reduce(SyncMessage.SetPosition("o", "a", 3f))
        assertEquals(3f, s1.position)
        assertEquals("o", s1.positionOrigin)
        assertEquals(1, s1.positionSeq)
    }

    @Test
    fun autoScrollSpeedZeroClearsLeader() {
        val s1 = SessionState().reduce(SyncMessage.SetAutoScroll("o", 2f))
        assertEquals("o", s1.autoScrollLeader)
        assertEquals(2f, s1.autoScrollSpeed)
        val s2 = s1.reduce(SyncMessage.SetAutoScroll("o", 0f))
        assertNull(s2.autoScrollLeader)
        assertEquals(0f, s2.autoScrollSpeed)
    }

    @Test
    fun lastWriteWins() {
        val s = SessionState()
            .reduce(SyncMessage.SetTranspose("a", 2))
            .reduce(SyncMessage.SetTranspose("b", -1))
        assertEquals(-1, s.transpose)
    }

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
