import de.libf.kordbook.data.sync.SYNC_WS_PATH
import de.libf.kordbook.data.sync.SessionState
import de.libf.kordbook.data.sync.SyncMessage
import de.libf.kordbook.data.sync.SyncSong
import de.libf.kordbook.data.sync.reduce
import de.libf.kordbook.data.sync.syncJson
import de.libf.kordbook.data.sync.transposeChord
import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.browser.window
import org.w3c.dom.HTMLElement
import org.w3c.dom.WebSocket
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

private var state = SessionState()
private var renderedKey: String? = null
private var fontSize = (localStorage.getItem("fontSize")?.toIntOrNull() ?: 18).coerceIn(10, 48)
private var dark = localStorage.getItem("dark")?.let { it == "true" }
    ?: window.matchMedia("(prefers-color-scheme: dark)").matches
private var animationId: Int? = null
private val deviceId = "web-" + Random.nextLong().toString(16)

private fun el(id: String) = document.getElementById(id) as HTMLElement

private fun make(tag: String, cls: String, text: String? = null): HTMLElement {
    val e = document.createElement(tag) as HTMLElement
    e.className = cls
    if (text != null) e.textContent = text
    return e
}

private val ugSection = Regex("^\\[([A-Z][a-zA-Z0-9_\\- ]+)\\]")
private val ugChord = Regex("\\[ch\\](.*?)\\[/ch\\]")
private val cpDirective = Regex("^\\s*\\{([^}:]*)(?::\\s*(.*?))?\\s*\\}\\s*$")
private val cpChord = Regex("\\[([^\\]]*)\\]")

private fun renderUg(raw: String, transpose: Int): HTMLElement {
    val row = make("div", "line")
    var text = raw.replace("\r", "").replace("[tab]", "").replace("[/tab]", "")
    ugSection.find(text)?.let {
        row.appendChild(make("span", "label", it.groupValues[1]))
        text = text.substring(it.value.length)
    }
    var last = 0
    for (m in ugChord.findAll(text)) {
        if (m.range.first > last) row.appendChild(document.createTextNode(text.substring(last, m.range.first)))
        row.appendChild(make("span", "ch", transposeChord(m.groupValues[1], transpose)))
        last = m.range.last + 1
    }
    if (last < text.length) row.appendChild(document.createTextNode(text.substring(last)))
    return row
}

private fun renderChordPro(raw: String, transpose: Int): HTMLElement {
    val row = make("div", "line")
    val text = raw.replace("\r", "")
    val d = cpDirective.find(text)
    if (d != null) {
        val name = d.groupValues[1].trim()
        val value = d.groupValues[2]
        row.appendChild(make("span", "label", if (value.isEmpty()) name else "$name: $value"))
        return row
    }
    fun column(chord: String?, tx: String) {
        val col = make("span", "cp")
        col.appendChild(if (chord != null) make("span", "ch", transposeChord(chord, transpose)) else make("span", "ch").also { it.style.visibility = "hidden" })
        col.appendChild(make("span", "tx", tx.ifEmpty { " " }))
        row.appendChild(col)
    }
    val matches = cpChord.findAll(text).toList()
    if (matches.isEmpty()) {
        row.textContent = text
        return row
    }
    if (matches.first().range.first > 0) row.appendChild(document.createTextNode(text.substring(0, matches.first().range.first)))
    for ((i, m) in matches.withIndex()) {
        val end = if (i + 1 < matches.size) matches[i + 1].range.first else text.length
        column(m.groupValues[1], text.substring(m.range.last + 1, end))
    }
    return row
}

private fun render(song: SyncSong?, transpose: Int) {
    val content = el("content")
    content.textContent = ""
    if (song == null) {
        content.appendChild(make("div", "").also { it.id = "empty"; it.textContent = "Waiting for song..." })
        return
    }
    content.appendChild(make("div", "artist", song.artist).also { it.id = "hdr-artist" })
    content.appendChild(make("div", "title", song.songName).also { it.id = "hdr-title" })
    val lines = (song.chords ?: "").split("\n")
    for ((i, raw) in lines.withIndex()) {
        val row = when (song.format) {
            "UG" -> renderUg(raw, transpose)
            "CHORDPRO" -> renderChordPro(raw, transpose)
            else -> make("div", "line", raw.replace("\r", ""))
        }
        row.setAttribute("data-line", i.toString())
        content.appendChild(row)
    }
}

/** Absolute document y of the given position, or null if there is no song. */
private fun targetY(position: Double): Double? {
    if (state.song == null) return null
    val content = el("content")
    val lineCount = content.querySelectorAll("[data-line]").length
    val item: HTMLElement
    val frac: Double
    if (position < 0) {
        val idx = max(0, min(1, floor(position).toInt() + 2))
        item = el(if (idx == 0) "hdr-artist" else "hdr-title")
        frac = position - floor(position)
    } else {
        if (lineCount == 0) return null
        val idx = min(floor(position).toInt(), lineCount - 1)
        item = content.querySelector("[data-line=\"$idx\"]") as HTMLElement
        frac = min(1.0, position - idx)
    }
    val top = item.getBoundingClientRect().top + window.scrollY
    return top + frac * item.offsetHeight
}

private fun scrollTarget(smooth: Boolean) {
    val y = targetY(state.position.toDouble()) ?: return
    val to = max(0.0, y - window.innerHeight / 2.0)
    animationId?.let { window.cancelAnimationFrame(it) }
    animationId = null
    val from = window.scrollY
    if (!smooth || from == to) {
        window.scrollTo(0.0, to)
        return
    }
    val start = window.performance.now()
    fun step(now: Double) {
        val t = min(1.0, (now - start) / 120.0)
        window.scrollTo(0.0, from + (to - from) * t)
        animationId = if (t < 1.0) window.requestAnimationFrame { step(it) } else null
    }
    animationId = window.requestAnimationFrame { step(it) }
}

private fun apply(msg: SyncMessage) {
    val old = state
    state = old.reduce(msg)
    val key = state.song?.let { "${it.url}|${state.transpose}|${it.chords}" }
    if (key != renderedKey) {
        renderedKey = key
        render(state.song, state.transpose)
        scrollTarget(smooth = false)
    } else if (state.positionSeq != old.positionSeq) {
        scrollTarget(smooth = true)
    }
}

private fun setStatus(connected: Boolean) {
    val dot = el("dot")
    dot.className = if (connected) "ok" else ""
    dot.title = if (connected) "connected" else "disconnected"
}

private fun connect() {
    val proto = if (window.location.protocol == "https:") "wss" else "ws"
    val ws = WebSocket("$proto://${window.location.host}$SYNC_WS_PATH")
    ws.onopen = {
        setStatus(true)
        ws.send(syncJson.encodeToString(SyncMessage.serializer(), SyncMessage.Hello(deviceId, "Browser")))
    }
    ws.onmessage = { ev ->
        val text = ev.data as? String
        if (text != null) {
            try {
                apply(syncJson.decodeFromString(SyncMessage.serializer(), text))
            } catch (e: Throwable) {
                console.error("bad message", e)
            }
        }
    }
    ws.onclose = {
        setStatus(false)
        window.setTimeout({ connect() }, 2000)
    }
    ws.onerror = { ws.close() }
}

private fun applySettings() {
    document.documentElement!!.asDynamic().style.setProperty("--fs", "${fontSize}px")
    document.body!!.classList.toggle("dark", dark)
    localStorage.setItem("fontSize", fontSize.toString())
    localStorage.setItem("dark", dark.toString())
}

fun main() {
    applySettings()
    el("smaller").onclick = { fontSize = max(10, fontSize - 2); applySettings(); scrollTarget(false) }
    el("bigger").onclick = { fontSize = min(48, fontSize + 2); applySettings(); scrollTarget(false) }
    el("theme").onclick = { dark = !dark; applySettings() }
    window.onresize = { scrollTarget(false) }
    connect()
}
