package com.hipotech.wavevideo.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hipotech.wavevideo.model.ResumeMode
import com.hipotech.wavevideo.model.SortOrder
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class AppSettings(
    val autoScan: Boolean = true,
    val scanHidden: Boolean = false,
    val thumbnails: Boolean = true,
    val gridView: Boolean = true,
    val sort: SortOrder = SortOrder.NAME_ASC,
    val startPage: String = "home",
    val pureBlack: Boolean = false,
    val speed: Float = 1f,
    val resume: ResumeMode = ResumeMode.ASK,
    val seekSeconds: Int = 10,
    val autoHideSeconds: Int = 5,
    val aspect: Int = 0,
    val preferSoftwareDecoder: Boolean = false,
    val autoPlayNext: Boolean = true,
    val rotation: Int = 0,
    val backgroundAudio: Boolean = false,
    val miniPlayer: Boolean = true,
    val subtitleLanguage: String = "",
    val subtitleScale: Float = 1f,
    val subtitleColor: Int = -1,
    val subtitleBackground: Float = 0.5f,
    val subtitlePosition: Float = 0.08f,
)

private val Context.dataStore by preferencesDataStore("settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    val settings = context.dataStore.data.map(::read)

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(change: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val s = change(read(prefs))
            mapOf(
                "autoScan" to s.autoScan, "scanHidden" to s.scanHidden, "thumbnails" to s.thumbnails,
                "gridView" to s.gridView, "sort" to s.sort.name, "startPage" to s.startPage, "pureBlack" to s.pureBlack,
                "speed" to s.speed, "resume" to s.resume.name, "seekSeconds" to s.seekSeconds,
                "autoHideSeconds" to s.autoHideSeconds, "aspect" to s.aspect,
                "preferSoftwareDecoder" to s.preferSoftwareDecoder, "autoPlayNext" to s.autoPlayNext,
                "rotation" to s.rotation, "backgroundAudio" to s.backgroundAudio, "miniPlayer" to s.miniPlayer,
                "subtitleLanguage" to s.subtitleLanguage, "subtitleScale" to s.subtitleScale,
                "subtitleColor" to s.subtitleColor, "subtitleBackground" to s.subtitleBackground,
                "subtitlePosition" to s.subtitlePosition,
            ).forEach { (key, value) -> prefs[stringPreferencesKey(key)] = value.toString() }
        }
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        fun get(key: String) = p[stringPreferencesKey(key)]
        fun bool(key: String, default: Boolean) = get(key)?.toBooleanStrictOrNull() ?: default
        fun int(key: String, default: Int) = get(key)?.toIntOrNull() ?: default
        fun float(key: String, default: Float) = get(key)?.toFloatOrNull() ?: default
        return AppSettings(
            autoScan = bool("autoScan", d.autoScan),
            scanHidden = bool("scanHidden", d.scanHidden),
            thumbnails = bool("thumbnails", d.thumbnails),
            gridView = bool("gridView", d.gridView),
            sort = SortOrder.entries.firstOrNull { it.name == get("sort") } ?: d.sort,
            startPage = get("startPage") ?: d.startPage,
            pureBlack = bool("pureBlack", d.pureBlack),
            speed = float("speed", d.speed),
            resume = ResumeMode.entries.firstOrNull { it.name == get("resume") } ?: d.resume,
            seekSeconds = int("seekSeconds", d.seekSeconds),
            autoHideSeconds = int("autoHideSeconds", d.autoHideSeconds),
            aspect = int("aspect", d.aspect),
            preferSoftwareDecoder = bool("preferSoftwareDecoder", d.preferSoftwareDecoder),
            autoPlayNext = bool("autoPlayNext", d.autoPlayNext),
            rotation = int("rotation", d.rotation),
            backgroundAudio = bool("backgroundAudio", d.backgroundAudio),
            miniPlayer = bool("miniPlayer", d.miniPlayer),
            subtitleLanguage = get("subtitleLanguage") ?: d.subtitleLanguage,
            subtitleScale = float("subtitleScale", d.subtitleScale),
            subtitleColor = int("subtitleColor", d.subtitleColor),
            subtitleBackground = float("subtitleBackground", d.subtitleBackground),
            subtitlePosition = float("subtitlePosition", d.subtitlePosition),
        )
    }
}
