import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.savedstate.read
import com.example.compose.AppTheme
import de.libf.kordbook.data.settings.AppSettings
import de.libf.kordbook.data.settings.ThemeMode
import androidx.compose.foundation.isSystemInDarkTheme
import de.libf.kordbook.data.ChordsDatabase
import de.libf.kordbook.data.DbChords
import de.libf.kordbook.data.model.LocalChordOrigin
import de.libf.kordbook.data.repository.ChordsRepository
import de.libf.kordbook.data.sources.local.SqlDataStore
import de.libf.kordbook.data.sources.remote.UltimateGuitarApiFetcher
import de.libf.kordbook.data.sync.InMemoryKeyValueStore
import de.libf.kordbook.data.sync.KeyValueStore
import de.libf.kordbook.data.sync.NoopServiceDiscovery
import de.libf.kordbook.data.sync.ServiceDiscovery
import de.libf.kordbook.data.sync.SyncManager
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import de.libf.kordbook.data.tools.KeyEventDispatcher
import de.libf.kordbook.ui.screens.DesktopChordScreen
import de.libf.kordbook.ui.viewmodel.DesktopScreenViewModel
import androidx.navigation.compose.currentBackStackEntryAsState
import org.koin.compose.koinInject
import de.libf.kordbook.resources.Res
import de.libf.kordbook.resources.martianmono_bold
import de.libf.kordbook.resources.martianmono_light
import de.libf.kordbook.resources.martianmono_medium
import de.libf.kordbook.resources.martianmono_regular
import de.libf.kordbook.ui.components.ChordsFontFamily
import de.libf.kordbook.ui.screens.ChordListScreen
import de.libf.kordbook.ui.screens.ChordsScreen
import de.libf.kordbook.ui.viewmodel.ChordDisplayViewModel
import de.libf.kordbook.ui.viewmodel.ChordListViewModel
import io.github.aakira.napier.DebugAntilog
import io.github.aakira.napier.Napier
import io.ktor.util.decodeBase64String
import io.ktor.util.encodeBase64
import org.jetbrains.compose.resources.Font
import org.koin.compose.KoinContext
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val commonModule = module {
    singleOf(::ChordListViewModel)
    single<LocalChordOrigin> { SqlDataStore() }
    singleOf(::ChordsRepository)
    singleOf(::UltimateGuitarApiFetcher)
    singleOf(::ChordDisplayViewModel)
    singleOf(::DesktopScreenViewModel)
    single { AppSettings(getOrNull<KeyValueStore>() ?: InMemoryKeyValueStore()) }
    single {
        SyncManager(
            get(),
            getOrNull<ServiceDiscovery>() ?: NoopServiceDiscovery,
            getOrNull<KeyValueStore>() ?: InMemoryKeyValueStore(),
        )
    }

    single {
        ChordsDatabase(
            driver = get(),
            DbChordsAdapter = DbChords.Adapter(
                relatedAdapter = SqlDataStore.ListOfStringsAdapter,
                versionsAdapter = SqlDataStore.ListOfStringsAdapter,
                formatAdapter = SqlDataStore.ChordFormatAdapter
            )
        )
    }
}

data object ROUTES {
    const val LIST = "/list"
    const val CHORD = "/chords/{best}/{url}"

    /**
     * Builds a CHORD route. The target url is base64-encoded (url-safe variant so it
     * survives navigation path-segment matching) and decoded again in the destination.
     */
    fun chord(url: String, best: Boolean): String =
        "/chords/$best/${url.encodeUrlSafeBase64()}"
}

/** ktor's [encodeBase64] uses the standard alphabet (`+` and `/`); make it path-safe. */
fun String.encodeUrlSafeBase64(): String =
    this.encodeBase64().replace('+', '-').replace('/', '_')

fun String.decodeUrlSafeBase64(): String =
    this.replace('-', '+').replace('_', '/').decodeBase64String()

@Composable
fun BaseApp(mainComposable: @Composable () -> Unit) {
    Napier.base(DebugAntilog())

    KoinContext {
        val settings: AppSettings = koinInject()
        val themeMode by settings.themeMode.collectAsState()
        AppTheme(
            useDarkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
        ) {
            // Paint the themed background + content color at the root so every entry
            // point (Android Activity, desktop Window) actually darkens in dark mode,
            // even screens that don't use a Scaffold (e.g. DesktopChordScreen).
            // Insets are applied inside the Surface so the background fills the
            // area behind the status bar / home indicator on iOS.
            Surface(modifier = Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    mainComposable()
                }
            }
        }
    }
}

@Composable
fun DefaultComposable() {
    val navController = rememberNavController()

    val fontFamily = ChordsFontFamily(
        metaName = FontFamily(Font(Res.font.martianmono_bold)),
        metaValue = FontFamily(Font(Res.font.martianmono_medium)),
        comment = FontFamily(Font(Res.font.martianmono_light)),
        section = FontFamily(Font(Res.font.martianmono_medium)),
        chord = FontFamily(Font(Res.font.martianmono_bold)),
        text = FontFamily(Font(Res.font.martianmono_regular)),
        title = FontFamily(Font(Res.font.martianmono_bold)),
        subtitle = FontFamily(Font(Res.font.martianmono_medium)),
    )

    // Another device switched the song while this one shows the list: open it here too.
    val sync: SyncManager = koinInject()
    val currentEntry by navController.currentBackStackEntryAsState()
    val onList = currentEntry?.destination?.route == ROUTES.LIST
    val viewOnly by sync.viewOnly.collectAsState()
    LaunchedEffect(onList, viewOnly) {
        if (!onList) return@LaunchedEffect
        // View-only devices can't pick songs, so they never stay on the list.
        val current = sync.shared.value.song
        if (viewOnly && current != null) {
            navController.navigate(ROUTES.chord(current.url, best = false))
            return@LaunchedEffect
        }
        sync.remoteSongOpened.collect { navController.navigate(ROUTES.chord(it.url, best = false)) }
    }

    Scaffold { _ ->
        NavHost(
            navController = navController,
            startDestination = ROUTES.LIST,
            enterTransition = { fadeIn() },
            exitTransition = { fadeOut() },
            popEnterTransition = { fadeIn() },
            popExitTransition = { fadeOut() },
        ) {
            composable(route = ROUTES.LIST) {
                ChordListScreen(
                    navController = navController,
                    chordFontFamily = fontFamily
                )
            }

            composable(
                route = ROUTES.CHORD,
                arguments = listOf(
                    navArgument("best") {
                        type = NavType.BoolType
                        defaultValue = true
                    },
                    navArgument("url") { type = NavType.StringType },
                ),
            ) { backStackEntry ->
                val url: String = backStackEntry.arguments
                    ?.read { getStringOrNull("url") }
                    ?.decodeUrlSafeBase64()
                    ?: ""
                val best: Boolean = backStackEntry.arguments
                    ?.read { if (contains("best")) getBoolean("best") else true }
                    ?: true
                ChordsScreen(
                    url = url,
                    findBest = best,
                    chordFontFamily = fontFamily,
                    navController = navController
                )
            }
        }
    }
}

@Composable
fun App() {
    BaseApp {
        // Tablets (smallest side >= 600dp, Android's sw600dp) get the desktop layout;
        // using the smallest side keeps phones in landscape on the phone layout.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (minOf(maxWidth, maxHeight) >= 600.dp) {
                val keyEventDispatcher = remember { KeyEventDispatcher() }
                DesktopChordScreen(keyEventDispatcher)
            } else {
                DefaultComposable()
            }
        }
    }
}
