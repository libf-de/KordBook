package de.libf.kordbook.data.sync

fun transposeChord(chord: String, transposeBy: Int): String {
    if(chord.contains("/")) {
        return chord.split("/").joinToString("/") { transposeChord(it, transposeBy) }
    }
    val noteRegex = Regex("([A-H][b#]?)")
    val baseNote = noteRegex.find(chord)?.value ?: return chord
    val notesUS = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val notesDE = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "H")
    val notes = if (baseNote.startsWith("H")) notesDE else notesUS
    val index = notes.indexOf(baseNote)
    if (index == -1) {
        // Unbekannter Akkord, gebe ihn unverändert zurück
        return chord
    }
    val transposedIndex = (index + transposeBy + 12) % 12
    val targetChord = chord.replace(noteRegex, notes[transposedIndex])
    return targetChord
}