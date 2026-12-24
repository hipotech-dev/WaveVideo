package com.hipotech.wavevideo

import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performSemanticsAction
import androidx.room.Room
import com.hipotech.wavevideo.data.FavoriteEntity
import com.hipotech.wavevideo.data.MediaEntity
import com.hipotech.wavevideo.data.PlaylistEntity
import com.hipotech.wavevideo.data.WaveDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** Real decoding of the small fixture files on the test device. */
@RunWith(AndroidJUnit4::class)
class PlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun play(asset: String): Pair<Boolean, PlaybackException?> {
        val file = File(instrumentation.targetContext.cacheDir, asset)
        instrumentation.context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
        val done = CountDownLatch(1)
        var ended = false
        var failure: PlaybackException? = null
        var player: ExoPlayer? = null
        instrumentation.runOnMainSync {
            player = ExoPlayer.Builder(instrumentation.targetContext).build().apply {
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) {
                            ended = true
                            done.countDown()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        failure = error
                        done.countDown()
                    }
                })
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                prepare()
                play()
            }
        }
        done.await(30, TimeUnit.SECONDS)
        instrumentation.runOnMainSync { player?.release() }
        return ended to failure
    }

    private fun assertPlays(asset: String) {
        val (ended, failure) = play(asset)
        assertNull(failure?.errorCodeName, failure)
        assertTrue("$asset did not finish", ended)
    }

    @Test fun playsMp4() = assertPlays("sample.mp4")
    @Test fun playsMkv() = assertPlays("sample.mkv")
    @Test fun playsWebm() = assertPlays("sample.webm")

    @Test fun corruptFileReportsAnError() {
        val (ended, failure) = play("corrupt.mp4")
        assertEquals(false, ended)
        assertNotNull(failure)
    }
}

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun awaitText(text: String) = compose.waitUntil(15_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun everySectionOpens() {
        awaitText("WAVEVIDEO")
        mapOf(
            "Library" to "Any format",
            "Folders" to "No folders yet",
            "Playlists" to "New playlist",
            "Favorites" to "Search favorites",
            "Search" to "Search your library",
            "Settings" to "Default landing page",
        ).forEach { (item, expected) ->
            compose.onAllNodesWithText(item)[0].performClick()
            awaitText(expected)
        }
    }

    @Test fun remoteCanOpenASection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun press(key: Int) {
            instrumentation.sendKeyDownUpSync(key)
            compose.waitForIdle()
        }
        fun awaitFocus(step: String, node: () -> SemanticsNodeInteraction) {
            compose.waitUntil(step, 15_000) { runCatching { node().assertIsFocused() }.isSuccess }
        }
        awaitText("WAVEVIDEO")
        // A real key press leaves touch mode, as the first press on a TV remote does.
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        val menuItem = { compose.onAllNodesWithText("Settings")[0] }
        menuItem().performSemanticsAction(SemanticsActions.RequestFocus)
        awaitFocus("Settings menu item takes focus") { menuItem() }

        press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil("OK opens Settings", 15_000) {
            compose.onAllNodesWithText("Default landing page").fetchSemanticsNodes().isNotEmpty()
        }
        awaitFocus("focus moves to the first setting") { compose.onNodeWithText("Default landing page") }

        press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil("OK opens the choice dialog", 15_000) {
            compose.onAllNodesWithText("Close").fetchSemanticsNodes().isNotEmpty()
        }
    }
}

/** Database rules that protect user data. */
@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        WaveDatabase::class.java,
    ).build()

    @After fun close() = db.close()

    private fun media(uri: String) = MediaEntity(
        uri = uri, source = "store:test", name = "a.mp4", folder = "Movies", mimeType = "video/mp4", sizeBytes = 1,
        durationMs = 1, width = 1, height = 1, frameRate = null, videoCodec = null, audioCodec = null,
        audioTracks = null, subtitleTracks = null, thumbnailPath = null, dateAdded = 1, lastModified = 1, available = true,
    )

    @Test fun favoritesAndPlaylistsSurviveMediaUpdatesAndPlaylistDeletion() = runBlocking {
        val id = db.media().insert(media("content://one"))
        db.media().addFavorite(FavoriteEntity(id, 1))
        val list = db.playlists().create(PlaylistEntity(name = "Night", createdAt = 1))
        db.playlists().append(list, id)

        db.media().update(media("content://one").copy(id = id, available = false))
        assertTrue(db.media().observeAll().first().single().favorite)
        assertEquals(listOf(id), db.playlists().observeItems(list).first())

        db.playlists().delete(list)
        assertEquals(1, db.media().all().size)
    }
}
