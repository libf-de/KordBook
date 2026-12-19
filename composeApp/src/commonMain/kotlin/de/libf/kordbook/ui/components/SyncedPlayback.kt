package de.libf.kordbook.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import de.libf.kordbook.data.sync.SyncManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.math.abs
import kotlin.math.floor

/** Artist and title come before the song lines in every viewer. */
private const val HEADER_ITEMS = 2

/**
 * Maps displayed lines to source lines. A source line may be shown as several lines when a device wraps long
 * lines; positions are exchanged in source lines so they mean the same on every device.
 */
class LineMap private constructor(
    private val sourceOfLine: IntArray,
    private val partOfLine: IntArray,
    private val partsOfSource: IntArray,
    private val firstLineOfSource: IntArray,
) {
    /** Displayed item index plus fraction of that item -> source position. */
    fun toSource(item: Int, fraction: Float): Float {
        val line = item - HEADER_ITEMS
        return when {
            line < 0 -> line + fraction
            line >= sourceOfLine.size -> partsOfSource.size + (line - sourceOfLine.size) + fraction
            else -> {
                val source = sourceOfLine[line]
                source + (partOfLine[line] + fraction) / partsOfSource[source]
            }
        }
    }

    /** Source position -> displayed item index plus fraction of that item. */
    fun toItem(position: Float): Pair<Int, Float> {
        val source = floor(position).toInt()
        val fraction = position - source
        if (source < 0 || source >= partsOfSource.size) {
            val line = if (source < 0) source else sourceOfLine.size + (source - partsOfSource.size)
            return (line + HEADER_ITEMS).coerceAtLeast(0) to fraction
        }
        val parts = partsOfSource[source]
        val part = floor(fraction * parts).toInt().coerceIn(0, parts - 1)
        return (firstLineOfSource[source] + part + HEADER_ITEMS) to (fraction * parts - part)
    }

    companion object {
        /** [parts] holds, per source line, the number of displayed lines it was wrapped into. */
        fun fromParts(parts: List<Int>): LineMap {
            val total = parts.sum()
            val sourceOfLine = IntArray(total)
            val partOfLine = IntArray(total)
            val firstLineOfSource = IntArray(parts.size)
            var line = 0
            parts.forEachIndexed { source, count ->
                firstLineOfSource[source] = line
                repeat(count) { part ->
                    sourceOfLine[line] = source
                    partOfLine[line] = part
                    line++
                }
            }
            return LineMap(sourceOfLine, partOfLine, parts.toIntArray(), firstLineOfSource)
        }

        fun identity(text: String?): LineMap = fromParts(List((text ?: "").split("\n").size) { 1 })
    }
}

/** Plain holders: only touched from the composition's main-thread coroutines. */
private class ScrollSyncFlags {
    var applying = false
    var lastKnown = Float.NaN
}

/** Source position of the line in the middle of the viewport. */
private fun LazyListState.centerPosition(map: LineMap): Float? {
    val info = layoutInfo
    val items = info.visibleItemsInfo
    if (items.isEmpty()) return null
    val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
    val item = items.firstOrNull { center >= it.offset && center < it.offset + it.size }
        ?: if (center < items.first().offset) items.first() else items.last()
    val fraction = ((center - item.offset).toFloat() / item.size.coerceAtLeast(1)).coerceIn(0f, 1f)
    return map.toSource(item.index, fraction)
}

/** Scrolls so that [position] ends up in the middle of the viewport. */
private suspend fun LazyListState.centerOn(position: Float, map: LineMap, animate: Boolean) {
    val (index, fraction) = map.toItem(position)
    var item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) {
        scrollToItem(index.coerceAtMost((layoutInfo.totalItemsCount - 1).coerceAtLeast(0)))
        item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    }
    val center = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
    val delta = item.offset + item.size * fraction - center
    if (animate) animateScrollBy(delta, tween(durationMillis = 120, easing = LinearEasing))
    else scrollBy(delta)
}

/**
 * Mirrors transpose, auto-scroll speed and scroll position of a chord screen with the other devices while
 * [SyncManager.linked]. Returns whether this device should run its own auto-scroll loop: only the device that
 * started auto-scroll scrolls, everyone else follows its position.
 */
@Composable
fun syncedPlayback(
    songUrl: String,
    lineMap: LineMap,
    lazyListState: LazyListState,
    transposing: MutableState<Int>,
    autoScrollSpeed: MutableState<Float>,
): State<Boolean> {
    val sync: SyncManager = koinInject()
    val linked by sync.linked.collectAsState()
    val shared by sync.shared.collectAsState()

    LaunchedEffect(linked) {
        if (!linked) return@LaunchedEffect
        // Shared state wins when linking, so set it before watching local changes.
        transposing.value = sync.shared.value.transpose
        autoScrollSpeed.value = sync.shared.value.autoScrollSpeed

        launch { sync.shared.map { it.transpose }.distinctUntilChanged().collect { transposing.value = it } }
        launch { sync.shared.map { it.autoScrollSpeed }.distinctUntilChanged().collect { autoScrollSpeed.value = it } }
        launch {
            snapshotFlow { transposing.value }.collect {
                if (it == sync.shared.value.transpose) return@collect
                if (sync.canControl.value) sync.setTranspose(it) else transposing.value = sync.shared.value.transpose
            }
        }
        launch {
            snapshotFlow { autoScrollSpeed.value }.collect {
                if (it == sync.shared.value.autoScrollSpeed) return@collect
                if (sync.canControl.value) sync.setAutoScrollSpeed(it)
                else autoScrollSpeed.value = sync.shared.value.autoScrollSpeed
            }
        }
    }

    val scrollSync = remember { ScrollSyncFlags() }

    // Remote positions. Restarts on a new song or a new line layout (font size), re-centering the shared line.
    LaunchedEffect(linked, songUrl, lineMap) {
        if (!linked || songUrl.isEmpty()) return@LaunchedEffect
        // Keeps the sender quiet until the shared position was applied once.
        scrollSync.applying = true
        var first = true
        sync.shared
            .distinctUntilChanged { a, b -> a.positionSeq == b.positionSeq && a.song?.url == b.song?.url }
            .collectLatest { state ->
                val apply = first || state.positionOrigin != sync.deviceId
                val animate = !first
                first = false
                if (!apply || state.song?.url != songUrl) {
                    scrollSync.applying = false
                    return@collectLatest
                }
                scrollSync.applying = true
                try {
                    lazyListState.centerOn(state.position, lineMap, animate)
                } finally {
                    scrollSync.applying = false
                    scrollSync.lastKnown = lazyListState.centerPosition(lineMap) ?: state.position
                }
            }
    }

    // Local positions, at most every 100 ms.
    LaunchedEffect(linked, songUrl, lineMap) {
        if (!linked || songUrl.isEmpty()) return@LaunchedEffect
        snapshotFlow { lazyListState.centerPosition(lineMap) }
            .filterNotNull()
            .conflate()
            .collect { position ->
                val moved = !(abs(position - scrollSync.lastKnown) < 0.02f)
                if (!scrollSync.applying && moved && sync.canControl.value) {
                    scrollSync.lastKnown = position
                    sync.setPosition(songUrl, position)
                }
                delay(100)
            }
    }

    return remember {
        derivedStateOf { !linked || shared.autoScrollLeader == null || shared.autoScrollLeader == sync.deviceId }
    }
}
