package com.hipotech.wavevideo.model

object LibraryLogic {
    const val LARGE_BYTES = 1_000_000_000L
    const val LONG_MS = 60 * 60_000L

    fun category(videos: List<Video>, category: Category): List<Video> {
        val list = videos.filter { it.available }
        return when (category) {
            Category.ALL -> list
            Category.RECENTLY_ADDED -> list.sortedByDescending { it.dateAdded }.take(50)
            Category.RECENTLY_PLAYED -> list.filter { it.lastPlayed != null }.sortedByDescending { it.lastPlayed }.take(50)
            Category.CONTINUE -> continueWatching(list)
            Category.FAVORITES -> list.filter { it.favorite }
            Category.LARGE -> list.filter { it.sizeBytes >= LARGE_BYTES }.sortedByDescending { it.sizeBytes }
            Category.LONG -> list.filter { it.durationMs >= LONG_MS }.sortedByDescending { it.durationMs }
            Category.COMPLETED -> list.filter { it.completed }.sortedByDescending { it.lastPlayed }
        }
    }

    fun continueWatching(videos: List<Video>): List<Video> =
        videos.filter { it.available && !it.completed && it.positionMs > 0 }.sortedByDescending { it.lastPlayed }

    fun sort(videos: List<Video>, order: SortOrder): List<Video> = when (order) {
        SortOrder.NAME_ASC -> videos.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        SortOrder.NAME_DESC -> videos.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER.reversed()) { it.name })
        SortOrder.DATE_ADDED -> videos.sortedByDescending { it.dateAdded }
        SortOrder.DATE_MODIFIED -> videos.sortedByDescending { it.lastModified }
        SortOrder.DURATION -> videos.sortedByDescending { it.durationMs }
        SortOrder.SIZE -> videos.sortedByDescending { it.sizeBytes }
        SortOrder.LAST_PLAYED -> videos.sortedByDescending { it.lastPlayed ?: 0L }
    }

    fun filter(videos: List<Video>, f: LibraryFilter): List<Video> = videos.filter { v ->
        (f.extension == null || v.extension == f.extension) &&
            (f.folder == null || v.folder == f.folder) &&
            (!f.favoritesOnly || v.favorite) &&
            when (f.duration) {
                DurationFilter.ANY -> true
                DurationFilter.SHORT -> v.durationMs < 10 * 60_000L
                DurationFilter.MEDIUM -> v.durationMs in 10 * 60_000L..LONG_MS
                DurationFilter.LONG -> v.durationMs > LONG_MS
            } &&
            // The shorter side is used so portrait videos classify correctly.
            minOf(v.width, v.height).let { side ->
                when (f.resolution) {
                    ResolutionFilter.ANY -> true
                    ResolutionFilter.SD -> side in 1 until 720
                    ResolutionFilter.HD -> side in 720..1080
                    ResolutionFilter.UHD -> side > 1080
                }
            } &&
            when (f.watched) {
                WatchedFilter.ANY -> true
                WatchedFilter.WATCHED -> v.playCount > 0 || v.completed
                WatchedFilter.UNWATCHED -> v.playCount == 0 && !v.completed
            }
    }

    /** Case-insensitive, every word must appear in the file name, folder or a playlist name. */
    fun search(videos: List<Video>, query: String, playlistNames: Map<Long, List<String>> = emptyMap()): List<Video> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return videos.filter { v ->
            val haystack = buildString {
                append(v.name).append(' ').append(v.folder).append(' ').append(v.mimeType.orEmpty())
                playlistNames[v.id]?.forEach { append(' ').append(it) }
            }.lowercase()
            v.available && words.all { it in haystack }
        }
    }
}
