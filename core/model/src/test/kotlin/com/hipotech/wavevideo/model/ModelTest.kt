package com.hipotech.wavevideo.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun video(
    id: Long, name: String, durationMs: Long = 60_000, position: Long = 0, played: Long? = null,
    completed: Boolean = false, available: Boolean = true, width: Int = 1920, height: Int = 1080,
    size: Long = 1000, folder: String = "Movies", favorite: Boolean = false,
) = Video(
    id, "content://v/$id", name, folder, "video/mp4", size, durationMs, width, height, null, null, null, null, null,
    null, id, id, available, favorite, position, played, if (played == null) 0 else 1, completed,
)

class ModelTest {
    private val list = listOf(
        video(1, "beta.mp4", position = 20_000, played = 5),
        video(2, "Alpha.mkv", durationMs = 2 * LibraryLogic.LONG_MS, favorite = true),
        video(3, "gone.mp4", available = false, position = 30_000, played = 9),
        video(4, "done.webm", completed = true, played = 7, width = 640, height = 480, folder = "Trips"),
    )

    @Test fun sortsByNameIgnoringCase() =
        assertEquals(listOf(2L, 1L, 4L, 3L), LibraryLogic.sort(list, SortOrder.NAME_ASC).map { it.id })

    @Test fun continueWatchingSkipsMissingAndFinished() =
        assertEquals(listOf(1L), LibraryLogic.category(list, Category.CONTINUE).map { it.id })

    @Test fun filtersByResolutionAndExtension() {
        assertEquals(listOf(4L), LibraryLogic.filter(list, LibraryFilter(resolution = ResolutionFilter.SD)).map { it.id })
        assertEquals(listOf(2L), LibraryLogic.filter(list, LibraryFilter(extension = "mkv")).map { it.id })
    }

    @Test fun searchMatchesPartialWordsFoldersAndPlaylists() {
        assertEquals(listOf(2L), LibraryLogic.search(list, "ALPH").map { it.id })
        assertEquals(listOf(4L), LibraryLogic.search(list, "trip webm").map { it.id })
        assertEquals(listOf(1L), LibraryLogic.search(list, "kids", mapOf(1L to listOf("Kids night"))).map { it.id })
        assertTrue(LibraryLogic.search(list, "  ").isEmpty())
    }

    @Test fun resumeRules() {
        assertEquals(0L, PlaybackRules.storedPosition(5_000, 100_000))
        assertEquals(0L, PlaybackRules.storedPosition(96_000, 100_000))
        assertEquals(50_000L, PlaybackRules.storedPosition(50_000, 100_000))
        assertEquals(StartDecision.ASK, PlaybackRules.start(50_000, ResumeMode.ASK))
        assertEquals(StartDecision.FROM_START, PlaybackRules.start(50_000, ResumeMode.NEVER))
    }

    @Test fun queueAdvances() {
        assertEquals(1, PlaybackRules.nextIndex(0, 2, RepeatSetting.OFF))
        assertNull(PlaybackRules.nextIndex(1, 2, RepeatSetting.OFF))
        assertEquals(0, PlaybackRules.nextIndex(1, 2, RepeatSetting.ALL))
        assertEquals(1, PlaybackRules.nextIndex(1, 2, RepeatSetting.ONE))
    }

    @Test fun reorders() {
        assertEquals(listOf("b", "a", "c"), PlaybackRules.move(listOf("a", "b", "c"), 1, 0))
        assertEquals(listOf("a"), PlaybackRules.move(listOf("a"), 0, 3))
    }

    @Test fun shiftsSrtVttAndAss() {
        assertEquals("00:00:02,500 --> 00:00:04,000", SubtitleShifter.shift("00:00:01,000 --> 00:00:02,500", 1500))
        assertEquals("00:00.000 --> 00:01.000", SubtitleShifter.shift("00:01.000 --> 00:03.000", -2000))
        assertEquals(
            "Dialogue: 0,0:00:02.00,0:00:03.00,Default,,0,0,0,,Hi",
            SubtitleShifter.shift("Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,Hi", 1000),
        )
    }

    @Test fun formatsAndRedacts() {
        assertEquals("1:01:05", Formats.duration(3_665_000))
        assertEquals("2:05", Formats.duration(125_000))
        assertTrue(Formats.isVideoFile("A.MKV"))
        assertEquals("open <uri> failed", Formats.redact("open content://media/1 failed"))
        assertEquals("open <path>", Formats.redact("open /storage/emulated/0/My Films/a.mp4"))
    }
}
