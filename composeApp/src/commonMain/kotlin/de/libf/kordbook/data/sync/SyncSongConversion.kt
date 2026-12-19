package de.libf.kordbook.data.sync

import de.libf.kordbook.data.model.ChordFormat
import de.libf.kordbook.data.model.Chords

fun SyncSong.toChords(): Chords = Chords(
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
