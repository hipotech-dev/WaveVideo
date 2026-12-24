package com.hipotech.wavevideo.model

import org.junit.Assert.assertEquals
import org.junit.Test

private fun item(id: Long, folder: String = "Movies", favorite: Boolean = false, available: Boolean = true) = Video(
    id, "content://v/$id", "v$id.mp4", folder, "video/mp4", 1, 60_000, 1920, 1080, null, null, null, null, null,
    null, id, id, available, favorite, 0, null, 0, false,
)

class QueueBuilderTest {
    private val videos = listOf(
        item(3), item(1, favorite = true), item(2, folder = "Trips"), item(4, available = false),
    )

    private fun build(context: String, requested: Long, playlist: List<Long> = emptyList(), seed: Long? = null) =
        QueueBuilder.build(videos, context, playlist, SortOrder.NAME_ASC, requested, seed)

    @Test fun allVideosFollowTheSortOrderAndSkipMissingFiles() = assertEquals(listOf(1L, 2L, 3L), build("all", 2))

    @Test fun folderAndFavoritesAreLimitedToTheirVideos() {
        assertEquals(listOf(2L), build("folder:Trips", 2))
        assertEquals(listOf(1L), build("favorites", 1))
    }

    @Test fun playlistKeepsItsOwnOrder() = assertEquals(listOf(3L, 1L), build("playlist:7", 1, listOf(3, 4, 1)))

    @Test fun requestedVideoIsAlwaysQueued() = assertEquals(listOf(3L, 2L), build("folder:Trips", 3))

    @Test fun shuffleStartsWithTheRequestedVideoAndKeepsTheRest() {
        val queue = build("all", 2, seed = 42)
        assertEquals(2L, queue.first())
        assertEquals(listOf(1L, 2L, 3L), queue.sorted())
    }
}
