package com.hipotech.wavevideo.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.hipotech.wavevideo.data.AppSettings
import com.hipotech.wavevideo.data.Diagnostics
import com.hipotech.wavevideo.data.LibraryRepository
import com.hipotech.wavevideo.data.MediaAccess
import com.hipotech.wavevideo.data.mediaAccess
import com.hipotech.wavevideo.data.MediaScanner
import com.hipotech.wavevideo.data.ScanWorker
import com.hipotech.wavevideo.data.SettingsRepository
import com.hipotech.wavevideo.model.Formats
import com.hipotech.wavevideo.model.ResumeMode
import com.hipotech.wavevideo.model.SortOrder
import com.hipotech.wavevideo.ui.ChoiceDialog
import com.hipotech.wavevideo.ui.ScreenTitle
import com.hipotech.wavevideo.ui.Wave
import com.hipotech.wavevideo.ui.rememberFocusMemory
import com.hipotech.wavevideo.ui.remembersFocus
import com.hipotech.wavevideo.ui.tvClickable
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val scanner: MediaScanner,
) : ViewModel() {
    val settings = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val folders = repository.folders.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val videos = repository.videos.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val lastScan = repository.lastScan.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val scan = scanner.progress

    fun update(change: (AppSettings) -> AppSettings) = viewModelScope.launch {
        settingsRepository.update(change)
        ScanWorker.schedule(context, settingsRepository.current().autoScan)
    }

    fun rescan() {
        scanner.scan()
    }

    fun clearThumbnails() = viewModelScope.launch { scanner.clearThumbnails() }
    fun clearHistory() = viewModelScope.launch { repository.clearHistory() }
    fun thumbnailBytes() = scanner.thumbnailBytes()
    fun databaseBytes() = context.getDatabasePath("wavevideo.db").length()

    fun addFolder(uri: Uri) {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            try {
                context.contentResolver.takePersistableUriPermission(uri, read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (e: SecurityException) {
                context.contentResolver.takePersistableUriPermission(uri, read)
            }
        } catch (e: SecurityException) {
            Diagnostics.log("folders", "permission not persisted")
            return
        }
        val name = DocumentFile.fromTreeUri(context, uri)?.name ?: "Folder"
        viewModelScope.launch {
            repository.addFolder("saf", uri.toString(), name)
            scanner.scan()
        }
    }

    fun removeFolder(value: String) = viewModelScope.launch {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(Uri.parse(value), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        repository.removeFolder("saf", value)
        scanner.scan()
    }

    fun exclude(folder: String) = viewModelScope.launch { repository.addFolder("excluded", folder, folder) }
    fun include(folder: String) = viewModelScope.launch { repository.removeFolder("excluded", folder) }
}

private class Choice(val title: String, val options: List<String>, val selected: Int, val message: String? = null, val pick: (Int) -> Unit)

private val startPages = listOf("home", "library", "folders", "playlists", "favorites")
private val seekOptions = listOf(5, 10, 15, 30, 60)
private val hideOptions = listOf(3, 5, 8, 15)
private val scaleOptions = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
private val colorOptions = listOf("White" to -1, "Yellow" to 0xFFFFE066.toInt(), "Cyan" to 0xFF27C6F5.toInt(), "Green" to 0xFF43D9A3.toInt())
private val opacityOptions = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
private val positionOptions = listOf("Low" to 0.03f, "Normal" to 0.08f, "Raised" to 0.18f, "High" to 0.3f)
private val languages = listOf(
    "Automatic" to "", "English" to "en", "Swahili" to "sw", "French" to "fr", "Spanish" to "es",
    "Arabic" to "ar", "Hindi" to "hi", "Chinese" to "zh",
)
private val aspects = listOf("Fit", "Fill (crop)", "Zoom 125%", "Stretch", "Original size")
private val rotations = listOf("Follow system", "Landscape", "Follow sensor")
private val playbackSpeeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

private const val PRIVACY = "WaveVideo has no internet permission, no accounts and no analytics. " +
    "Video names, folders and viewing history stay in the app's private storage on this device."
private const val LICENSES = "AndroidX (including Media3, Compose, Room, WorkManager), Kotlin, Kotlin Coroutines, " +
    "Dagger Hilt and Coil are used under the Apache License 2.0.\nhttps://www.apache.org/licenses/LICENSE-2.0"

@Composable
fun SettingsScreen(versionName: String, versionCode: Int, onScanPermission: () -> Unit, model: SettingsViewModel = hiltViewModel()) {
    val s by model.settings.collectAsStateWithLifecycle()
    val folders by model.folders.collectAsStateWithLifecycle()
    val videos by model.videos.collectAsStateWithLifecycle()
    val lastScan by model.lastScan.collectAsStateWithLifecycle()
    val scan by model.scan.collectAsStateWithLifecycle()
    var choice by remember { mutableStateOf<Choice?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val memory = rememberFocusMemory()
    val context = LocalContext.current
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(model::addFolder) }

    fun LazyListScope.header(text: String) = item { Text(text, color = Wave.Cyan, fontSize = 18.sp) }
    fun LazyListScope.row(title: String, value: String = "", default: Boolean = false, key: String = title, onClick: () -> Unit) = item(key = key) {
        Column(Modifier.fillMaxWidth().remembersFocus(memory, key, default).tvClickable(zoom = 1.01f, onClick = onClick).padding(14.dp)) {
            Text(title, fontSize = 17.sp)
            if (value.isNotEmpty()) Text(value, color = Wave.Muted)
        }
    }
    fun LazyListScope.toggle(title: String, on: Boolean, change: (AppSettings) -> AppSettings) =
        row(title, if (on) "On" else "Off") { model.update(change) }
    fun <T> LazyListScope.pick(
        title: String,
        options: List<T>,
        current: T,
        label: (T) -> String,
        default: Boolean = false,
        change: (AppSettings, T) -> AppSettings,
    ) = row(title, label(current), default) {
        choice = Choice(title, options.map(label), options.indexOf(current)) { i -> model.update { change(it, options[i]) } }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        ScreenTitle("Settings")
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            header("General")
            pick("Default landing page", startPages, s.startPage, { it.replaceFirstChar(Char::uppercase) }, true) { a, v -> a.copy(startPage = v) }
            toggle("Pure black background", s.pureBlack) { it.copy(pureBlack = !it.pureBlack) }
            toggle("Grid view", s.gridView) { it.copy(gridView = !it.gridView) }

            header("Library")
            toggle("Scan automatically (at launch and in background)", s.autoScan) { it.copy(autoScan = !it.autoScan) }
            row("Scan now", if (scan.running) "${scan.indexed} of ${scan.discovered}" else scan.message) {
                if (mediaAccess(context) != MediaAccess.FULL) onScanPermission()
                model.rescan()
            }
            row("Add a folder", "Choose a folder or USB drive with the system picker") {
                try {
                    folderPicker.launch(null)
                } catch (e: ActivityNotFoundException) {
                    notice = "This device has no folder picker, which is common on Android TV. " +
                        "Allow video access instead: it includes shared storage and drives Android has indexed."
                }
            }
            folders.filter { it.kind == "saf" }.forEach { folder ->
                row("Remove folder: ${folder.label}", key = folder.value) { model.removeFolder(folder.value) }
            }
            row("Exclude a library folder") {
                val names = videos.map { it.folder }.distinct().sorted()
                choice = Choice("Exclude folder", names, -1, if (names.isEmpty()) "No folders yet." else null) { model.exclude(names[it]) }
            }
            folders.filter { it.kind == "excluded" }.forEach { folder ->
                row("Stop excluding: ${folder.label}") { model.include(folder.value) }
            }
            toggle("Include hidden files in added folders", s.scanHidden) { it.copy(scanHidden = !it.scanHidden) }
            toggle("Generate thumbnails", s.thumbnails) { it.copy(thumbnails = !it.thumbnails) }
            pick("Default sorting", SortOrder.entries, s.sort, { it.label }) { a, v -> a.copy(sort = v) }

            header("Player")
            pick("Default speed", playbackSpeeds, s.speed, { "${it}x" }) { a, v -> a.copy(speed = v) }
            pick("Resume behaviour", ResumeMode.entries, s.resume, { it.label }) { a, v -> a.copy(resume = v) }
            pick("Seek interval", seekOptions, s.seekSeconds, { "$it seconds" }) { a, v -> a.copy(seekSeconds = v) }
            pick("Hide controls after", hideOptions, s.autoHideSeconds, { "$it seconds" }) { a, v -> a.copy(autoHideSeconds = v) }
            pick("Default picture size", aspects.indices.toList(), s.aspect, { aspects[it] }) { a, v -> a.copy(aspect = v) }
            toggle("Prefer software decoder", s.preferSoftwareDecoder) { it.copy(preferSoftwareDecoder = !it.preferSoftwareDecoder) }
            toggle("Play next video automatically", s.autoPlayNext) { it.copy(autoPlayNext = !it.autoPlayNext) }
            toggle("Mini-player while browsing", s.miniPlayer) { it.copy(miniPlayer = !it.miniPlayer) }
            toggle("Keep audio playing in background", s.backgroundAudio) { it.copy(backgroundAudio = !it.backgroundAudio) }
            pick("Screen rotation", rotations.indices.toList(), s.rotation, { rotations[it] }) { a, v -> a.copy(rotation = v) }

            header("Subtitles")
            pick("Preferred language", languages.map { it.second }, s.subtitleLanguage, { code -> languages.firstOrNull { it.second == code }?.first ?: code }) { a, v -> a.copy(subtitleLanguage = v) }
            pick("Text size", scaleOptions, s.subtitleScale, { "${(it * 100).toInt()}%" }) { a, v -> a.copy(subtitleScale = v) }
            pick("Text color", colorOptions.map { it.second }, s.subtitleColor, { c -> colorOptions.firstOrNull { it.second == c }?.first ?: "Custom" }) { a, v -> a.copy(subtitleColor = v) }
            pick("Background opacity", opacityOptions, s.subtitleBackground, { "${(it * 100).toInt()}%" }) { a, v -> a.copy(subtitleBackground = v) }
            pick("Position", positionOptions.map { it.second }, s.subtitlePosition, { p -> positionOptions.firstOrNull { it.second == p }?.first ?: "Custom" }) { a, v -> a.copy(subtitlePosition = v) }

            header("Storage")
            row("Indexed videos", "${videos.count { it.available }} available, ${videos.count { !it.available }} unavailable") {}
            row(
                "Last scan",
                lastScan?.let { "${it.indexed} indexed, ${it.skipped} skipped, ${it.errors} errors, ${(it.finishedAt - it.startedAt) / 1000} s" } ?: "Never",
            ) {}
            row("Database size", Formats.size(model.databaseBytes())) {}
            row("Clear thumbnails", Formats.size(model.thumbnailBytes())) { model.clearThumbnails() }
            row("Clear watch history") {
                choice = Choice("Clear watch history?", listOf("Keep", "Clear"), -1) { if (it == 1) model.clearHistory() }
            }

            header("About")
            row("Version", "$versionName (build $versionCode)") {}
            row("Privacy") { notice = PRIVACY }
            row("Licenses") { notice = LICENSES }
            row("Diagnostics", "Recent events, with file paths removed") {
                notice = Diagnostics.entries().take(40).joinToString("\n").ifEmpty { "No events recorded." }
            }
        }
    }
    choice?.let { c ->
        ChoiceDialog(c.title, c.options, c.selected, c.message, onDismiss = { choice = null }) {
            choice = null
            c.pick(it)
        }
    }
    notice?.let { ChoiceDialog("WaveVideo", listOf("OK"), message = it, onDismiss = { notice = null }) { notice = null } }
}
