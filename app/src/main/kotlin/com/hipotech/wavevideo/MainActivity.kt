package com.hipotech.wavevideo

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.hipotech.wavevideo.data.AppSettings
import com.hipotech.wavevideo.data.Diagnostics
import com.hipotech.wavevideo.data.MediaAccess
import com.hipotech.wavevideo.data.MediaScanner
import com.hipotech.wavevideo.data.ScanWorker
import com.hipotech.wavevideo.data.SettingsRepository
import com.hipotech.wavevideo.data.mediaAccess
import com.hipotech.wavevideo.data.mediaPermissions
import com.hipotech.wavevideo.library.BrowseScreen
import com.hipotech.wavevideo.library.DetailsScreen
import com.hipotech.wavevideo.library.FoldersScreen
import com.hipotech.wavevideo.library.HomeScreen
import com.hipotech.wavevideo.library.LibraryActions
import com.hipotech.wavevideo.library.PlaylistScreen
import com.hipotech.wavevideo.library.PlaylistsScreen
import com.hipotech.wavevideo.library.SearchScreen
import com.hipotech.wavevideo.playback.PlayRequest
import com.hipotech.wavevideo.playback.PlaybackCoordinator
import com.hipotech.wavevideo.player.MiniPlayer
import com.hipotech.wavevideo.player.PlayerScreen
import com.hipotech.wavevideo.settings.SettingsScreen
import com.hipotech.wavevideo.ui.WaveTheme
import com.hipotech.wavevideo.ui.tvClickable
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@HiltAndroidApp
class WaveVideoApp : Application()

private data class Destination(val route: String, val label: String, val icon: ImageVector)

private val nowPlaying = Destination("player", "Now playing", Icons.Filled.PlayCircle)

private val destinations = listOf(
    Destination("home", "Home", Icons.Filled.Home),
    Destination("library", "Library", Icons.Filled.VideoLibrary),
    Destination("folders", "Folders", Icons.Filled.Folder),
    Destination("playlists", "Playlists", Icons.AutoMirrored.Filled.PlaylistPlay),
    Destination("favorites", "Favorites", Icons.Filled.Favorite),
    Destination("search", "Search", Icons.Filled.Search),
    Destination("settings", "Settings", Icons.Filled.Settings),
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var scanner: MediaScanner
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var playback: PlaybackCoordinator

    private var pendingRescan: Job? = null
    private var lastAccess: MediaAccess? = null
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            // MediaStore fires in bursts while files copy; wait for it to settle.
            pendingRescan?.cancel()
            pendingRescan = lifecycleScope.launch {
                delay(3_000)
                if (settings.current().autoScan) scanner.scan()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val started = SystemClock.elapsedRealtime()
        installSplashScreen()
        super.onCreate(savedInstanceState)
        contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        lifecycleScope.launch {
            val current = settings.current()
            ScanWorker.schedule(applicationContext, current.autoScan)
            if (current.autoScan && savedInstanceState == null) scanner.scan()
        }
        setContent {
            val current by settings.settings.collectAsStateWithLifecycle<AppSettings?>(null)
            val loaded = current ?: return@setContent
            val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                // Android stops showing the dialog after repeated refusals; send the user to app settings.
                val refusedForGood = mediaAccess(this) == MediaAccess.NONE &&
                    !shouldShowRequestPermissionRationale(mediaPermissions().first())
                if (refusedForGood) openAppSettings() else scanner.scan()
            }
            WaveTheme(loaded.pureBlack) {
                App(loaded.startPage, loaded.miniPlayer, playback) { permissions.launch(mediaPermissions()) }
            }
        }
        window.decorView.post { Diagnostics.log("perf", "activity start ${SystemClock.elapsedRealtime() - started} ms") }
    }

    override fun onResume() {
        super.onResume()
        // Access may have been changed in system settings while we were away.
        val access = mediaAccess(this)
        if (lastAccess != null && lastAccess != access) scanner.scan()
        lastAccess = access
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) playback.onAppBackgrounded()
    }

    // Media buttons keep working while browsing with the mini-player.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (playback.state.value.active) {
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> playback.togglePlay()
                KeyEvent.KEYCODE_MEDIA_PLAY -> playback.play()
                KeyEvent.KEYCODE_MEDIA_PAUSE -> playback.pause()
                KeyEvent.KEYCODE_MEDIA_NEXT -> playback.skip(1)
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> playback.skip(-1)
                else -> return super.onKeyDown(keyCode, event)
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Diagnostics.log("permission", "no app settings screen")
        }
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(observer)
        super.onDestroy()
    }
}

private fun NavHostController.section(route: String) = navigate(route) {
    popUpTo(graph.startDestinationId) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun App(startPage: String, miniPlayer: Boolean, playback: PlaybackCoordinator, onRequestAccess: () -> Unit) {
    val nav = rememberNavController()
    val start = remember { startPage }
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val actions = remember(nav) {
        object : LibraryActions {
            override fun details(id: Long) = nav.navigate("details/$id")
            override fun play(id: Long, context: String, shuffle: Boolean, restart: Boolean) {
                playback.start(PlayRequest(id, context, shuffle, restart))
                nav.navigate("player") { launchSingleTop = true }
            }
            override fun open(route: String) = nav.section(route)
            override fun folder(name: String) = nav.navigate("folder?name=${Uri.encode(name)}")
            override fun playlist(id: Long) = nav.navigate("playlist/$id")
            override fun requestAccess() = onRequestAccess()
        }
    }
    val fullScreen = route == "player"
    // Only the on/off flag is observed here, so position updates do not recompose the whole app.
    val sessionActive by remember { playback.state.map { it.active }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(playback.state.value.active)
    val showMini = miniPlayer && sessionActive && route != null && !fullScreen
    val expand = { nav.navigate("player") { launchSingleTop = true } }
    // Turning the setting off must not leave audio playing with no controls.
    // The route is null for the first frame, which must not count as having left the player.
    LaunchedEffect(miniPlayer, route) { if (!miniPlayer && route != null && !fullScreen) playback.close() }
    val exitPlayer = {
        if (nav.currentDestination?.route == "player") {
            val current = playback.state.value
            if (!miniPlayer || current.askResume || current.failure != null || current.ended) playback.close()
            nav.popBackStack()
        }
        Unit
    }

    BoxWithConstraints(Modifier.fillMaxSize().then(if (fullScreen) Modifier else Modifier.safeDrawingPadding())) {
        val wide = maxWidth >= 600.dp
        val content: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    NavHost(nav, startDestination = start) {
                        composable("home") { HomeScreen(actions) }
                        composable("library") { BrowseScreen(actions) }
                        composable("favorites") { BrowseScreen(actions, favorites = true) }
                        composable("folders") { FoldersScreen(actions) }
                        composable("playlists") { PlaylistsScreen(actions) }
                        composable("search") { SearchScreen(actions) }
                        composable("settings") {
                            SettingsScreen(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, onRequestAccess)
                        }
                        composable("folder?name={name}") { entry ->
                            BrowseScreen(actions, folder = entry.arguments?.getString("name").orEmpty())
                        }
                        composable("details/{id}", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                            DetailsScreen(entry.arguments?.getLong("id") ?: -1, actions, { nav.popBackStack() })
                        }
                        composable("playlist/{id}", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                            PlaylistScreen(entry.arguments?.getLong("id") ?: -1, actions, { nav.popBackStack() })
                        }
                        composable("player") { PlayerScreen(onExit = exitPlayer) }
                    }
                }
                if (showMini) MiniPlayer(playback, expand)
            }
        }
        val select = { destination: String -> nav.section(destination) }
        // Keep one Row/Column structure so entering the player does not recreate the NavHost.
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                if (!fullScreen) {
                    LazyColumn(
                        Modifier.width(188.dp).fillMaxHeight(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // A short route to the player that does not require scrolling past a long list.
                        if (showMini) item { NavItem(nowPlaying, false, Modifier.fillMaxWidth()) { expand() } }
                        items(destinations) { NavItem(it, route == it.route, Modifier.fillMaxWidth(), select) }
                    }
                }
                content(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                content(Modifier.weight(1f).fillMaxWidth())
                if (!fullScreen) {
                    LazyRow(contentPadding = PaddingValues(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(destinations) { NavItem(it, route == it.route, Modifier, select) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NavItem(destination: Destination, selected: Boolean, modifier: Modifier, select: (String) -> Unit) {
    Row(
        modifier.tvClickable(
            color = if (selected) com.hipotech.wavevideo.ui.Wave.Elevated else androidx.compose.ui.graphics.Color.Transparent,
        ) { select(destination.route) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(destination.icon, contentDescription = null, modifier = Modifier.size(24.dp))
        Text(destination.label)
    }
}
