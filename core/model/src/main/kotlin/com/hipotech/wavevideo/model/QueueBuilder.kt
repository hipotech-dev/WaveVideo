package com.hipotech.wavevideo.model

object QueueBuilder {
    /**
     * The ids to play, in order. [context] is "all", "favorites", "folder:<name>" or "playlist:<id>";
     * [playlistIds] is only used for playlists. The requested video is always part of the result.
     */
    fun build(
        videos: List<Video>,
        context: String,
        playlistIds: List<Long>,
        sort: SortOrder,
        requested: Long,
        shuffleSeed: Long?,
    ): List<Long> {
        val available = videos.filter { it.available }
        val base = when {
            context.startsWith("playlist:") -> {
                val playable = available.mapTo(HashSet()) { it.id }
                playlistIds.filter { it in playable }
            }
            context.startsWith("folder:") ->
                LibraryLogic.sort(available.filter { it.folder == context.removePrefix("folder:") }, sort).map { it.id }
            context == "favorites" -> LibraryLogic.sort(available.filter { it.favorite }, sort).map { it.id }
            else -> LibraryLogic.sort(available, sort).map { it.id }
        }
        val ids = if (requested in base) base else listOf(requested) + base
        if (shuffleSeed == null) return ids
        return listOf(requested) + ids.filter { it != requested }.shuffled(java.util.Random(shuffleSeed))
    }
}
