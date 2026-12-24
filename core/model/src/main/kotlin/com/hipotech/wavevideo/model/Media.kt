package com.hipotech.wavevideo.model

data class Video(
    val id: Long,
    val uri: String,
    val name: String,
    val folder: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val frameRate: Float?,
    val videoCodec: String?,
    val audioCodec: String?,
    val audioTracks: Int?,
    val subtitleTracks: Int?,
    val thumbnailPath: String?,
    val dateAdded: Long,
    val lastModified: Long,
    val available: Boolean,
    val favorite: Boolean,
    val positionMs: Long,
    val lastPlayed: Long?,
    val playCount: Int,
    val completed: Boolean,
) {
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
    val title: String get() = name.substringBeforeLast('.')
    val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

data class Playlist(
    val id: Long,
    val name: String,
    val count: Int,
    val durationMs: Long,
    val lastMediaId: Long?,
)

data class ScanProgress(
    val running: Boolean = false,
    val discovered: Int = 0,
    val indexed: Int = 0,
    val skipped: Int = 0,
    val errors: Int = 0,
    val message: String = "",
)

enum class SortOrder(val label: String) {
    NAME_ASC("Name A–Z"),
    NAME_DESC("Name Z–A"),
    DATE_ADDED("Date added"),
    DATE_MODIFIED("Date modified"),
    DURATION("Duration"),
    SIZE("File size"),
    LAST_PLAYED("Last played"),
}

enum class Category(val label: String) {
    ALL("All videos"),
    RECENTLY_ADDED("Recently added"),
    RECENTLY_PLAYED("Recently played"),
    CONTINUE("Continue watching"),
    FAVORITES("Favorites"),
    LARGE("Large files"),
    LONG("Long videos"),
    COMPLETED("Recently completed"),
}

enum class DurationFilter(val label: String) { ANY("Any length"), SHORT("Under 10 min"), MEDIUM("10–60 min"), LONG("Over 60 min") }

enum class ResolutionFilter(val label: String) { ANY("Any resolution"), SD("Below 720p"), HD("720p–1080p"), UHD("Above 1080p") }

enum class WatchedFilter(val label: String) { ANY("Watched or not"), WATCHED("Watched"), UNWATCHED("Unwatched") }

data class LibraryFilter(
    val extension: String? = null,
    val folder: String? = null,
    val duration: DurationFilter = DurationFilter.ANY,
    val resolution: ResolutionFilter = ResolutionFilter.ANY,
    val watched: WatchedFilter = WatchedFilter.ANY,
    val favoritesOnly: Boolean = false,
)
