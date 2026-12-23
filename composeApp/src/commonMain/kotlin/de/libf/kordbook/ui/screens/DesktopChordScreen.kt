package de.libf.kordbook.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material3.Divider
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.libf.kordbook.data.model.Chords
import de.libf.kordbook.data.model.SearchResult
import de.libf.kordbook.data.model.toSearchResults
import de.libf.kordbook.data.tools.KeyEventDispatcher
import androidx.compose.ui.text.font.FontFamily
import de.libf.kordbook.resources.Res
import de.libf.kordbook.resources.collapse
import de.libf.kordbook.resources.expand
import de.libf.kordbook.resources.martianmono_bold
import de.libf.kordbook.resources.martianmono_light
import de.libf.kordbook.resources.martianmono_medium
import de.libf.kordbook.resources.martianmono_regular
import de.libf.kordbook.data.sync.SyncManager
import de.libf.kordbook.ui.components.autoScroll
import de.libf.kordbook.ui.components.AutoScrollControl
import de.libf.kordbook.ui.components.LineMap
import de.libf.kordbook.ui.components.SyncControls
import de.libf.kordbook.ui.components.syncedPlayback
import de.libf.kordbook.ui.components.ChordList
import de.libf.kordbook.ui.components.ChordsFontFamily
import de.libf.kordbook.ui.components.FavoriteControl
import de.libf.kordbook.ui.components.FontSizeControl
import de.libf.kordbook.ui.components.RelatedItem
import de.libf.kordbook.ui.components.TransposeControls
import de.libf.kordbook.ui.components.VersionItem
import de.libf.kordbook.ui.viewmodel.DesktopScreenViewModel
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.painterResource
import io.github.aakira.napier.Napier
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Clock
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject


@Composable
fun DesktopChordScreen(
    keyEventDispatcher: KeyEventDispatcher,
    modifier: Modifier = Modifier,
) {
    val viewModel = koinInject<DesktopScreenViewModel>()

    val sidebarWidth = 300.dp

    val chordFontFamily = ChordsFontFamily(
        metaName = FontFamily(Font(Res.font.martianmono_bold)),
        metaValue = FontFamily(Font(Res.font.martianmono_medium)),
        comment = FontFamily(Font(Res.font.martianmono_light)),
        section = FontFamily(Font(Res.font.martianmono_medium)),
        chord = FontFamily(Font(Res.font.martianmono_bold)),
        text = FontFamily(Font(Res.font.martianmono_regular)),
        title = FontFamily(Font(Res.font.martianmono_bold)),
        subtitle = FontFamily(Font(Res.font.martianmono_medium)),
    )

    //val chordList by viewModel.chordList.collectAsStateWithLifecycle(emptyMap())
    val chordList by viewModel.chordList.collectAsStateWithLifecycle()
    val searchSuggestions by viewModel.searchSuggestions.collectAsStateWithLifecycle()
    val listLoading by viewModel.listLoading.collectAsStateWithLifecycle()

    val chords by viewModel.chordsToDisplay.collectAsStateWithLifecycle()
    val chordsSaved by viewModel.displayedChordsSaved.collectAsStateWithLifecycle(false)

    val sidebarExpanded = remember { mutableStateOf(true) }
    var songListExpanded by remember { mutableStateOf(true) }

    val sync: SyncManager = koinInject()
    val viewOnly by sync.viewOnly.collectAsStateWithLifecycle()


    val autoScrollEnabled = remember { mutableStateOf(true) }
    val autoScrollSpeed = remember { mutableStateOf(0f) }
    var fastScrollState by remember { mutableStateOf(0) }
    var lastScrollSpeed by remember { mutableStateOf(1f) }

    val lazyListState = rememberLazyListState()
    val transposing = remember { mutableStateOf(0) }
    val fontSizeSp = remember { mutableStateOf(16) }

    val focusRequester = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    // While the search field is focused, keystrokes are text input, not shortcuts.
    var searchFocused by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }
    // Bumped by G; focuses the search bar once the song list is composed.
    var searchFocusRequest by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    fun handleKeypress(it: KeyEvent): Boolean {
        // Don't treat typing in the search bar (e.g. a space) as action shortcuts.
        if(searchFocused) return false

        // Page keys act on KeyDown so holding them repeats.
        val isPageKey = it.key == Key.PageDown || it.key == Key.PageUp
        if(it.type == KeyEventType.KeyDown &&
            it.key != Key.S && it.key != Key.DirectionDown &&
            it.key != Key.W && it.key != Key.DirectionUp && !isPageKey) return true
        if(it.type == KeyEventType.KeyUp && isPageKey) return true

        Napier.d(it.toString());

        if (viewOnly && it.key != Key.Backslash && it.key != Key.F && it.key != Key.T) return true

        when(it.key) {
            Key.Spacebar -> {
                if(autoScrollSpeed.value != 0f) {
                    lastScrollSpeed = autoScrollSpeed.value
                    autoScrollSpeed.value = 0f
                } else {
                    autoScrollSpeed.value = lastScrollSpeed
                }
            }

            Key.Backslash -> {
                sidebarExpanded.value = !sidebarExpanded.value
            }

            Key.F -> {
                sidebarExpanded.value = false
                songListExpanded = false
            }

            Key.G -> {
                songListExpanded = true
                searchFocusRequest++
            }

            Key.T -> {
                sidebarExpanded.value = true
            }

            Key.PageDown,
            Key.PageUp -> {
                val page = lazyListState.layoutInfo.viewportSize.height * 0.8f
                scope.launch { lazyListState.animateScrollBy(if (it.key == Key.PageDown) page else -page) }
            }

            Key.RightBracket,
            Key.Plus -> {
                autoScrollSpeed.value += 0.1f
            }

            Key.Slash,
            Key.Minus -> {
                autoScrollSpeed.value -= 0.1f
            }

            Key.U -> {
                transposing.value += 1
            }

            Key.I -> {
                transposing.value -= 1
            }

            Key.DirectionDown,
            Key.S -> {
                fastScrollState = (it.type == KeyEventType.KeyDown).toInt()
            }

            Key.DirectionUp,
            Key.W -> {
                fastScrollState = -(it.type == KeyEventType.KeyDown).toInt()
            }

            else -> { }
        }
        return true
    }

    val lineMap = remember(chords) { LineMap.identity(chords.chords) }
    val runsAutoScroll by syncedPlayback(chords.url, lineMap, lazyListState, transposing, autoScrollSpeed)

    LaunchedEffect(chordsSaved) {
        println("Chords saved changed to $chordsSaved")
    }

    LaunchedEffect(chords) {
        // While synced, the shared state already resets these on a song change.
        if (sync.linked.value) return@LaunchedEffect
        autoScrollSpeed.value = 0f
        transposing.value = 0
        lazyListState.scrollToItem(0)
    }

    LaunchedEffect(searchFocusRequest) {
        if (searchFocusRequest > 0) searchFocusRequester.requestFocus()
    }

    LaunchedEffect(fastScrollState) {
        println("fastScrollState changed to $fastScrollState")
        if(fastScrollState != 0) {
            coroutineScope {
                while(isActive) {
                    lazyListState.scrollBy(30f * fastScrollState)
                    delay(15)
                }
            }
        }
    }

    LaunchedEffect(autoScrollSpeed.value, autoScrollEnabled.value, runsAutoScroll) {
        if (autoScrollEnabled.value && runsAutoScroll) {
            lazyListState.autoScroll { autoScrollSpeed.value }
        }
    }

    // Two column layout
    Row(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .onFocusChanged {
                hasFocus = it.hasFocus
            }
            .focusable(true)
            // Handle Space before focused children: a clicked button or the toolbox toggle would press itself again.
            .onPreviewKeyEvent { !viewOnly && it.key == Key.Spacebar && handleKeypress(it) }
            .onKeyEvent(::handleKeypress),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (!viewOnly) {
            if (songListExpanded) ChordList(
                modifier = Modifier.width(sidebarWidth).fillMaxHeight(),
                chordList = chordList,
                fontFamily = chordFontFamily,
                onChordSelected = viewModel::onSearchResultSelected, /* If we searched for chords, find the best version */
                onQueryChanged = viewModel::updateSearchSuggestions,
                suggestions = searchSuggestions,
                onSearch = { viewModel.setSearchQuery(it); true },
                isLoading = listLoading,
                actions = { SyncControls() },
                onSearchFocusChanged = { searchFocused = it },
                searchFocusRequester = searchFocusRequester,
            )

            Column(
                modifier = Modifier.fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Not focusable, so Space keeps toggling auto-scroll instead of pressing this button.
                IconButton(
                    onClick = { songListExpanded = !songListExpanded },
                    modifier = Modifier.focusProperties { canFocus = false },
                ) {
                    Icon(
                        if (songListExpanded) Icons.Rounded.KeyboardArrowLeft else Icons.Rounded.KeyboardArrowRight,
                        contentDescription = "Songliste ein-/ausklappen",
                    )
                }
                Divider(Modifier.width(1.dp).weight(1f))
            }
        }

        Box {
            ChordView(
                chords = chords,
                lazyListState = lazyListState,
                transposeBy = transposing.value,
                fontSize = fontSizeSp.value,
                fontFamily = chordFontFamily,
                userScrollEnabled = !viewOnly,
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxSize(),
            )

            ChordViewSidebar(
                chords = chords,
                fontSize = fontSizeSp,
                scrollEnabled = autoScrollEnabled,
                scrollSpeed = autoScrollSpeed,
                transposing = transposing,
                modifier = Modifier.width(sidebarWidth).fillMaxHeight().align(Alignment.TopEnd),
                onChordSelected = viewModel::onSearchResultSelected,
                onSaveChordsClicked = {
                    /*if (chordsSaved) {
                        viewModel.deleteChords(chords)
                    } else {*/
                        viewModel.saveChords(chords)
                    //}
                },
                onDeleteChordsClicked = {
                    viewModel.deleteChords(chords)
                },
                fontFamily = chordFontFamily,
                currentChordsSaved = chordsSaved,
                expanded = sidebarExpanded,
                viewOnly = viewOnly,
                showSyncControls = viewOnly,
            )
        }
    }

    if (!hasFocus) {
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }
    }
}

private fun Boolean.toInt(): Int {
    return if(this) 1 else 0
}


@Composable
fun ChordView(
    chords: Chords,
    lazyListState: LazyListState,
    fontFamily: ChordsFontFamily = ChordsFontFamily.default,
    transposeBy: Int = 0,
    fontSize: Int = 16,
    userScrollEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier) {
        chords.Viewer(
            lazyListState = lazyListState,
            transposeBy = transposeBy,
            fontSize = fontSize,
            fontFamily = fontFamily,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
            userScrollEnabled = userScrollEnabled,
        )
    }
}

@Composable
fun ChordViewSidebar(
    chords: Chords,
    fontSize: MutableState<Int>,
    scrollSpeed: MutableState<Float>,
    scrollEnabled: MutableState<Boolean>,
    transposing: MutableState<Int>,
    expanded: MutableState<Boolean>,
    modifier: Modifier,
    currentChordsSaved: Boolean?,
    viewOnly: Boolean = false,
    /** The sync button sits in the song list's search bar; view-only mode has no list, so it shows here. */
    showSyncControls: Boolean = false,
    onChordSelected: (SearchResult, Boolean) -> Unit = { _, _ -> },
    onSaveChordsClicked: () -> Unit = {},
    onDeleteChordsClicked: () -> Unit = {},
    fontFamily: ChordsFontFamily = ChordsFontFamily.default,
) {
    var recommendedExpanded by remember { mutableStateOf(false) }
    //var barExpanded by remember { mutableStateOf(true) }
    //var versionsExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth().fillMaxHeight(),
        horizontalAlignment = Alignment.End
    ) {
        ElevatedCard(
            // Default elevated-card container (surfaceContainerLow) is nearly the
            // background in dark mode; use surfaceVariant so the toolbox stands out.
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
            modifier = Modifier
                .animateContentSize()
                .alpha(if(expanded.value) 1.0f else 0.2f)
                .padding(8.dp)
                .fillMaxWidth(if(expanded.value) 1.0f else 0.2f)
        ) {
            Column(
                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp, start = 16.dp, end = 16.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded.value = !expanded.value }
                ) {
                    Crossfade(expanded.value) {
                        Icon(
                            if(it) painterResource(Res.drawable.collapse) else painterResource(Res.drawable.expand),
                            contentDescription = "Expand/collapse recommendations",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                if(!expanded.value) return@Column;

                if (showSyncControls) SyncControls(modifier = Modifier.align(Alignment.End))


                SidebarControls(
                    fontSize = fontSize,
                    scrollSpeed = scrollSpeed,
                    scrollEnabled = scrollEnabled,
                    transposing = transposing,
                    currentChordsSaved = currentChordsSaved,
                    onSaveChordsClicked = onSaveChordsClicked,
                    onDeleteChordsClicked = onDeleteChordsClicked,
                    viewOnly = viewOnly,
                )

                if (viewOnly) return@Column

                Divider()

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
                            fontFamily = fontFamily,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (alternativeChord.version == chords.version) return@clickable
                                    onChordSelected(alternativeChord, false)
                                },
                            maxVotesPad = maxVotesPad
                        )
                    }

                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Divider(modifier = Modifier.weight(1f).padding(end = 8.dp))

                            Crossfade(recommendedExpanded) {
                                Icon(
                                    if(it) painterResource(Res.drawable.collapse) else painterResource(Res.drawable.expand),
                                    contentDescription = "Expand/collapse recommendations",
                                    modifier = Modifier
                                        .clickable {
                                            recommendedExpanded = !recommendedExpanded
                                        }.size(16.dp)
                                )
                            }
                        }
                    }

                    if(recommendedExpanded) {
                        items(chords.related.toSearchResults()) {
                            RelatedItem(
                                result = it,
                                modifier = Modifier.clickable {
                                    onChordSelected(it, true)
                                }
                            )
                        }
                    }

                }

            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarControls(
    fontSize: MutableState<Int>,
    scrollSpeed: MutableState<Float>,
    scrollEnabled: MutableState<Boolean>,
    transposing: MutableState<Int>,
    currentChordsSaved: Boolean? = null,
    onSaveChordsClicked: () -> Unit = {},
    onDeleteChordsClicked: () -> Unit = {},
    viewOnly: Boolean = false,
    modifier: Modifier = Modifier
) {
    var lastAutoscrollClick by remember { mutableStateOf(0L) }
    val fontSizePx = with(LocalDensity.current) { fontSize.value.sp.toPx() }

    Column(modifier = modifier) {
        if (currentChordsSaved != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Speichern:",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )

                FavoriteControl(
                    currentChordsSaved = currentChordsSaved,
                    onSaveChordsClicked = onSaveChordsClicked
                )

                IconButton(
                    onClick = onDeleteChordsClicked,
                    modifier = Modifier
                ) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "Search",
                    )
                }
            }
        }


        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Textgröße:",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )

            FontSizeControl(fontSize = fontSize)
        }

        if (viewOnly) return@Column

        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {

            Row(
                modifier = Modifier.clickable {
                    if (lastAutoscrollClick == 0L) {
                        lastAutoscrollClick = Clock.System.now().toEpochMilliseconds()
                        scrollEnabled.value = false
                    } else {
                        val timeBetweenScrolls =
                            Clock.System.now().toEpochMilliseconds() - lastAutoscrollClick
                        scrollSpeed.value =
                            calculateSpeedFromDelay(fontSizePx, timeBetweenScrolls.toInt())
                        lastAutoscrollClick = 0
                        scrollEnabled.value = true
                    }
                }.height(40.dp).weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Auto-Scroll:",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier
                )
            }


            AutoScrollControl(
                scrollSpeed = scrollSpeed,
                scrollEnabled = scrollEnabled,
                modifier = Modifier
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Transpose:",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )

            TransposeControls(transposing = transposing)
        }
    }
}
