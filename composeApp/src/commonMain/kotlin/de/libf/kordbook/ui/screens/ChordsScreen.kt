package de.libf.kordbook.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.libf.kordbook.data.model.Chords
import de.libf.kordbook.data.model.SearchResult
import de.libf.kordbook.data.model.toSearchResults
import de.libf.kordbook.resources.Res
import de.libf.kordbook.resources.collapse
import de.libf.kordbook.resources.expand
import de.libf.kordbook.ui.components.autoScroll
import de.libf.kordbook.ui.components.AutoScrollControl
import de.libf.kordbook.ui.components.ChordProViewer
import de.libf.kordbook.ui.components.ChordsFontFamily
import de.libf.kordbook.ui.components.FavoriteControl
import de.libf.kordbook.ui.components.FontSizeControl
import de.libf.kordbook.data.sync.SyncManager
import de.libf.kordbook.ui.components.wrapChords
import de.libf.kordbook.ui.components.RelatedItem
import de.libf.kordbook.ui.components.SyncControls
import de.libf.kordbook.ui.components.syncedPlayback
import de.libf.kordbook.ui.components.TransposeControls
import de.libf.kordbook.ui.components.VersionItem
import de.libf.kordbook.ui.viewmodel.ChordDisplayViewModel
import de.libf.kordbook.ui.viewmodel.ChordListViewModel
import org.jetbrains.compose.resources.painterResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.coroutineScope
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Clock
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChordsScreen(
    url: String,
    findBest: Boolean,
    chordFontFamily: ChordsFontFamily,
    navController: NavHostController
) {
    val viewModel: ChordDisplayViewModel = koinInject()
    val chords by viewModel.chordsToDisplay.collectAsStateWithLifecycle()
    val chordsSaved by viewModel.displayedChordsSaved.collectAsStateWithLifecycle(false)

    val toolboxExpanded = remember { mutableStateOf(false) }

    val autoScrollEnabled = remember { mutableStateOf(true) }
    val autoScrollSpeed = remember { mutableStateOf(0f) }
    val transposing = remember { mutableStateOf(0) }
    val fontSizeSp = remember { mutableStateOf(16) }
    var maxCharsPerLine by remember { mutableStateOf(9999) }

    var isLandscape by remember { mutableStateOf(false) }

    val sheetState = rememberModalBottomSheetState()
    val lazyListState = rememberLazyListState()

    val viewOnly by koinInject<SyncManager>().viewOnly.collectAsStateWithLifecycle()
    val wrapped = remember(chords, maxCharsPerLine) {
        // One column of slack for the chord boxes' padding.
        wrapChords(chords.chords, chords.format, maxCharsPerLine - 1)
    }
    val wrappedChords = remember(wrapped) { chords.copy(chords = wrapped.text) }
    val lineMap = wrapped.lineMap
    val runsAutoScroll by syncedPlayback(chords.url, lineMap, lazyListState, transposing, autoScrollSpeed)

    LaunchedEffect(autoScrollSpeed.value, autoScrollEnabled.value, runsAutoScroll) {
        if (autoScrollEnabled.value && runsAutoScroll) {
            lazyListState.autoScroll { autoScrollSpeed.value }
        }
    }


    // Hardware keyboard and foot pedal, same keys as on desktop; PageUp/PageDown scroll by a screen.
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var fastScroll by remember { mutableStateOf(0) }
    var lastScrollSpeed by remember { mutableStateOf(1f) }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    LaunchedEffect(fastScroll) {
        if (fastScroll != 0) {
            while (isActive) {
                lazyListState.scrollBy(30f * fastScroll)
                delay(15)
            }
        }
    }

    fun onKey(event: KeyEvent): Boolean {
        if (viewOnly) return false
        val down = event.type == KeyEventType.KeyDown
        when (event.key) {
            Key.DirectionDown, Key.S -> fastScroll = if (down) 1 else 0
            Key.DirectionUp, Key.W -> fastScroll = if (down) -1 else 0
            else -> {
                if (down) return event.key in SONG_KEYS
                when (event.key) {
                    Key.Spacebar -> if (autoScrollSpeed.value != 0f) {
                        lastScrollSpeed = autoScrollSpeed.value
                        autoScrollSpeed.value = 0f
                    } else {
                        autoScrollSpeed.value = lastScrollSpeed
                    }
                    Key.Plus, Key.RightBracket -> autoScrollSpeed.value += 0.1f
                    Key.Minus, Key.Slash -> autoScrollSpeed.value -= 0.1f
                    Key.U -> transposing.value += 1
                    Key.I -> transposing.value -= 1
                    Key.PageDown, Key.PageUp -> {
                        val page = lazyListState.layoutInfo.viewportSize.height * 0.8f
                        scope.launch { lazyListState.animateScrollBy(if (event.key == Key.PageDown) page else -page) }
                    }
                    else -> return false
                }
            }
        }
        return true
    }

    LaunchedEffect(null) {
        // Already shown when opened by another device
        if (chords.url != url) viewModel.fetchChords(url, findBest)
    }


    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            // Handle Space before focused children: a clicked button or the toolbox toggle would press itself again.
            .onPreviewKeyEvent { it.key == Key.Spacebar && onKey(it) }
            .onKeyEvent(::onKey),
    ) {
        MaxTextMeasurer(
            fontFamily = chordFontFamily,
            fontSize = fontSizeSp.value,
            onMeasured = { charsPerLine, landscape ->
                maxCharsPerLine = charsPerLine
                isLandscape = landscape
            }
        )

        wrappedChords.Viewer(
            lazyListState = lazyListState,
            transposeBy = transposing.value,
            fontSize = fontSizeSp.value,
            fontFamily = chordFontFamily,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = !viewOnly,
        )

        /*ModalBottomSheet(
            sheetState = sheetState,
            onDismissRequest = {
                CoroutineScope(Dispatchers.IO).launch {
                    sheetState.partialExpand()
                }
            }
        ) {
            Row(
                modifier = Modifier,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { navController.popBackStack() }) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = null)
                }

                Spacer(Modifier.weight(1f))
                AutoScrollControl(
                    scrollSpeed = autoScrollSpeed,
                    scrollEnabled = autoScrollEnabled,
                )

                Spacer(Modifier.weight(1f))

                FavoriteControl(
                    currentChordsSaved = chordsSaved,
                    onSaveChordsClicked = {
                        if (chordsSaved) {
                            viewModel.deleteChords(chords)
                        } else {
                            viewModel.saveChords(chords)
                        }
                    },
                )

                Spacer(Modifier.width(16.dp))

                Crossfade(targetState = toolboxExpanded.value) { expanded ->
                    IconButton(
                        onClick = {
                            toolboxExpanded.value = !toolboxExpanded.value
                        },
                    ) {
                        Icon(
                            painter = painterResource(
                                if (expanded) Res.drawable.expand
                                else Res.drawable.collapse
                            ),
                            contentDescription = "List",
                        )
                    }

                }
            }

            if(sheetState.targetValue == SheetValue.Expanded) {
                Row {
                    Spacer(Modifier.weight(1f))

                    FontSizeControl(
                        fontSize = fontSizeSp
                    )

                    Spacer(Modifier.weight(1f))

                    TransposeControls(
                        transposing = transposing
                    )

                    Spacer(Modifier.weight(1f))
                }

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val versionsList = (chords.versions + chords)
                        .toSearchResults()
                        .sortedBy { it.version?.toDoubleOrNull() }

                    val maxVotesPad = versionsList.maxOfOrNull {
                        it.votes?.toInt() ?: 0
                    }?.toString()?.length ?: 0

                    items(versionsList) { alternativeChord ->

                        VersionItem(
                            searchResult = alternativeChord,
                            selected = alternativeChord.version == chords.version,
                            fontFamily = chordFontFamily,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (alternativeChord.version == chords.version) return@clickable
                                    viewModel.onSearchResultSelected(alternativeChord, false)
                                },
                            maxVotesPad = maxVotesPad
                        )
                    }
                }
            }
        }*/


        if(isLandscape) {
            SideControlPane(
                onBackClicked = {
                    navController.popBackStack()
                },
                onSaveChordsClicked = {

                },
                chordsSaved = chordsSaved,
                fontSizeSp = fontSizeSp,
                transposing = transposing,
                autoScrollSpeed = autoScrollSpeed,
                autoScrollEnabled = autoScrollEnabled,
                viewOnly = viewOnly,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        } else {
            BottomControlPane(
                onBackClicked = {
                    navController.popBackStack()
                },
                onSaveChordsClicked = {
                    if (chordsSaved) {
                        viewModel.deleteChords(chords)
                    } else {
                        viewModel.saveChords(chords)
                    }
                },
                chordsSaved = chordsSaved,
                toolboxExpanded = toolboxExpanded,
                fontSizeSp = fontSizeSp,
                transposing = transposing,
                autoScrollSpeed = autoScrollSpeed,
                autoScrollEnabled = autoScrollEnabled,
                chords = chords,
                fontFamily = chordFontFamily,
                viewOnly = viewOnly,
                onChordSelected = { searchResult, findBest ->
                    toolboxExpanded.value = false
                    viewModel.onSearchResultSelected(searchResult, findBest)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .heightIn(max = 300.dp),
            )
        }
    }
}


@Composable
fun BottomControlPane(
    toolboxExpanded: MutableState<Boolean>,
    fontSizeSp: MutableState<Int>,
    transposing: MutableState<Int>,
    autoScrollSpeed: MutableState<Float>,
    autoScrollEnabled: MutableState<Boolean>,
    chordsSaved: Boolean,
    chords: Chords,
    fontFamily: ChordsFontFamily,
    viewOnly: Boolean = false,
    onChordSelected: (SearchResult, Boolean) -> Unit = { _, _ -> },
    onSaveChordsClicked: () -> Unit = {},
    onBackClicked: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
            .animateContentSize(),
    ) {
        Row {
            if (!viewOnly) {
                IconButton(onClick = onBackClicked) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = null)
                }

                Spacer(Modifier.weight(1f))
                AutoScrollControl(
                    scrollSpeed = autoScrollSpeed,
                    scrollEnabled = autoScrollEnabled,
                )
            }

            Spacer(Modifier.weight(1f))

            SyncControls()

            FavoriteControl(
                currentChordsSaved = chordsSaved,
                onSaveChordsClicked = onSaveChordsClicked,
            )

            Spacer(Modifier.width(16.dp))

            Crossfade(targetState = toolboxExpanded.value) { expanded ->
                IconButton(
                    onClick = {
                        toolboxExpanded.value = !toolboxExpanded.value
                    },
                ) {
                    Icon(
                        painter = painterResource(
                            if(expanded) Res.drawable.expand
                            else Res.drawable.collapse
                        ),
                        contentDescription = "List",
                    )
                }
            }
        }

        if(toolboxExpanded.value) {
            Row {
                Spacer(Modifier.weight(1f))

                FontSizeControl(
                    fontSize = fontSizeSp
                )

                Spacer(Modifier.weight(1f))

                if (!viewOnly) {
                    TransposeControls(
                        transposing = transposing
                    )

                    Spacer(Modifier.weight(1f))
                }
            }

            if (!viewOnly) LazyColumn(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val versionsList = (chords.versions + chords)
                    .toSearchResults()
                    .sortedBy { it.version?.toDoubleOrNull() }

                val maxVotesPad = versionsList.maxOfOrNull {
                    it.votes?.toInt() ?: 0
                }?.toString()?.length ?: 0

                items(versionsList) { alternativeChord ->
                    Row(
                        modifier = Modifier.clickable {
                            if (alternativeChord.version == chords.version) return@clickable
                            onChordSelected(alternativeChord, false)
                        }
                    ) {
                        Spacer(Modifier.weight(2f))
                        VersionItem(
                            searchResult = alternativeChord,
                            selected = alternativeChord.version == chords.version,
                            fontFamily = fontFamily,
                            modifier = Modifier,
                            maxVotesPad = maxVotesPad,
                            isLarge = true,
                            spaceOut = false
                        )
                        Spacer(Modifier.weight(2f))
                    }

                }
            }
        }
    }
}

@Composable
fun SideControlPane(
    fontSizeSp: MutableState<Int>,
    transposing: MutableState<Int>,
    autoScrollSpeed: MutableState<Float>,
    autoScrollEnabled: MutableState<Boolean>,
    chordsSaved: Boolean,
    viewOnly: Boolean = false,
    onSaveChordsClicked: () -> Unit = {},
    onBackClicked: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
            .animateContentSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!viewOnly) {
            IconButton(onClick = onBackClicked) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = null)
            }
        }

        FontSizeControl(
            fontSize = fontSizeSp
        )

        if (!viewOnly) {
            AutoScrollControl(
                scrollSpeed = autoScrollSpeed,
                scrollEnabled = autoScrollEnabled,
            )

            TransposeControls(
                transposing = transposing
            )
        }

        FavoriteControl(
            currentChordsSaved = chordsSaved,
            onSaveChordsClicked = onSaveChordsClicked,
        )

        SyncControls()
    }
}

@Composable
fun MaxTextMeasurer(
    fontFamily: ChordsFontFamily,
    fontSize: Int,
    onMeasured: (Int, Boolean) -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    val charWidthInPixels = textMeasurer.measure(
        text = " ",
        style = TextStyle(
            fontFamily = fontFamily.text,
            fontSize = fontSize.sp
        )
    ).size.width

    Box(
        Modifier.fillMaxSize().onGloballyPositioned {
            val maxChars = (it.size.width / charWidthInPixels)
            val landscape = it.size.width > it.size.height
            onMeasured(maxChars, landscape)
        }
    )
}


@Composable
fun measureTextWidth(text: String, style: TextStyle): Dp {
    val textMeasurer = rememberTextMeasurer()
    val widthInPixels = textMeasurer.measure(text, style).size.width
    return with(LocalDensity.current) { widthInPixels.toDp() }
}


fun calculateSpeedFromDelay(fontSizePx: Float, timeBetweenNewlines: Int): Float {
    // Calculate scroll speed in px/s
    val scrollSpeed = fontSizePx / timeBetweenNewlines * 1000

    // Convert to scroll speed in px/25ms
    return scrollSpeed / 10f
}

fun Float.toSingleDecimalString(): String {
    val gerundetAlsInt = (this * 10).toInt()
    val gerundetAlsFloat = gerundetAlsInt.toFloat() / 10
    return gerundetAlsFloat.toString()

}

fun Int.toTransposedString(): String {
    return when {
        this > 0 -> "+$this"
        this < 0 -> "$this"
        else -> "$this"
    }

}

private val SONG_KEYS = setOf(
    Key.Spacebar, Key.Plus, Key.RightBracket, Key.Minus, Key.Slash, Key.U, Key.I, Key.PageDown, Key.PageUp,
)
