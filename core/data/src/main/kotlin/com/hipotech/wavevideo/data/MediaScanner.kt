package com.hipotech.wavevideo.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.hipotech.wavevideo.model.Formats
import com.hipotech.wavevideo.model.ScanProgress
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

enum class MediaAccess { FULL, PARTIAL, NONE }

fun mediaPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 ->
        arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

fun mediaAccess(context: Context): MediaAccess {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    return when {
        granted(mediaPermissions().first()) -> MediaAccess.FULL
        Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccess.PARTIAL
        else -> MediaAccess.NONE
    }
}

private data class Candidate(
    val uri: String,
    val source: String,
    val name: String,
    val folder: String,
    val mime: String?,
    val size: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val added: Long,
    val modified: Long,
)

private class Enumeration(val candidates: List<Candidate>, val completeSources: Set<String>)

@Singleton
class MediaScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: WaveDatabase,
    private val settings: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var again = false
    private val state = MutableStateFlow(ScanProgress())
    val progress = state.asStateFlow()
    private val thumbnailDir get() = File(context.cacheDir, "thumbs")

    /** Starts a scan unless one is already running. */
    @Synchronized
    fun scan(): Job {
        job?.takeIf { it.isActive }?.let {
            again = true
            return it
        }
        again = false
        return scope.launch {
            do {
                runScan()
            } while (takeRequest())
        }.also { job = it }
    }

    @Synchronized
    private fun takeRequest(): Boolean {
        val repeat = again
        again = false
        // Cleared under the same lock, so a request arriving now starts a new scan.
        if (!repeat) job = null
        return repeat
    }

    fun cancel() {
        job?.cancel()
    }

    fun thumbnailBytes(): Long = thumbnailDir.listFiles()?.sumOf { it.length() } ?: 0

    suspend fun clearThumbnails() = withContext(Dispatchers.IO) {
        thumbnailDir.deleteRecursively()
        db.media().clearThumbnails()
    }

    private suspend fun runScan() {
        val started = System.currentTimeMillis()
        state.value = ScanProgress(running = true, message = "Looking for videos")
        var cancelled = false
        try {
            val options = settings.current()
            val access = mediaAccess(context)
            val errors = AtomicInteger()
            val store = if (access == MediaAccess.NONE) Enumeration(emptyList(), emptySet()) else queryMediaStore(errors)
            val saf = queryFolders(options.scanHidden, errors)
            val known = db.media().all().associateBy { it.uri }

            // The same file can appear in MediaStore and in a user-added folder.
            val seenKeys = store.candidates.mapTo(HashSet()) { "${it.name}|${it.size}" }
            val unique = store.candidates.toMutableList()
            var skipped = 0
            saf.candidates.forEach { if (seenKeys.add("${it.name}|${it.size}")) unique += it else skipped++ }
            state.update { it.copy(discovered = unique.size + skipped, skipped = skipped, message = "Reading details") }

            val indexed = AtomicInteger()
            val permits = Semaphore(3)
            coroutineScope {
                unique.chunked(50).forEach { chunk ->
                    chunk.map { c ->
                        async {
                            permits.withPermit {
                                try {
                                    index(c, known[c.uri], options.thumbnails, errors)
                                    indexed.incrementAndGet()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    errors.incrementAndGet()
                                    Diagnostics.log("scan", "index failed: ${e.javaClass.simpleName} ${e.message}")
                                }
                                state.update { it.copy(indexed = indexed.get(), errors = errors.get()) }
                            }
                        }
                    }.awaitAll()
                }
            }
            currentCoroutineContext().ensureActive()

            // Mark missing only where this scan could really see the whole source.
            val found = unique.mapTo(HashSet()) { it.uri }
            val complete = store.completeSources + saf.completeSources
            val safRoots = db.meta().folders("saf").map { "saf:${it.value}" }.toSet()
            val missing = known.values.filter { old ->
                old.available && old.uri !in found && when {
                    old.source.startsWith("saf:") -> old.source in complete || old.source !in safRoots
                    // A MediaStore volume that vanished (USB removed) is missing when access is full.
                    else -> access == MediaAccess.FULL && (old.source in complete || old.source !in store.completeSources)
                }
            }.map { it.id }
            missing.chunked(500).forEach { db.media().setAvailable(it, false) }
            state.update { it.copy(running = false, errors = errors.get(), message = "Scan complete") }
        } catch (e: CancellationException) {
            cancelled = true
            state.update { it.copy(running = false, message = "Scan cancelled") }
            throw e
        } catch (e: Exception) {
            Diagnostics.log("scan", "failed: ${e.javaClass.simpleName} ${e.message}")
            state.update { it.copy(running = false, errors = it.errors + 1, message = "Scan failed. Try again.") }
        } finally {
            withContext(NonCancellable) {
                val p = state.value
                db.meta().addScan(
                    ScanHistoryEntity(
                        startedAt = started, finishedAt = System.currentTimeMillis(), discovered = p.discovered,
                        indexed = p.indexed, skipped = p.skipped, errors = p.errors, cancelled = cancelled,
                    ),
                )
                Diagnostics.log("scan", "${p.message} in ${System.currentTimeMillis() - started} ms, ${p.indexed} indexed")
            }
        }
    }

    private suspend fun queryMediaStore(errors: AtomicInteger): Enumeration {
        val volumes = if (Build.VERSION.SDK_INT >= 29) MediaStore.getExternalVolumeNames(context) else setOf("external")
        val result = mutableListOf<Candidate>()
        val complete = mutableSetOf<String>()
        @Suppress("DEPRECATION")
        val pathColumn = if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.RELATIVE_PATH else MediaStore.Video.Media.DATA
        val projection = arrayOf(
            MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.DATE_MODIFIED,
            pathColumn,
        )
        for (volume in volumes) {
            val collection = MediaStore.Video.Media.getContentUri(volume)
            try {
                val cursor = context.contentResolver.query(collection, projection, null, null, null) ?: continue
                cursor.use { c ->
                    while (c.moveToNext()) {
                        currentCoroutineContext().ensureActive()
                        val name = c.getString(1) ?: continue
                        val path = c.getString(9).orEmpty()
                        val folder = if (Build.VERSION.SDK_INT >= 29) {
                            path.trim('/')
                        } else {
                            path.substringBeforeLast('/').removePrefix("/storage/emulated/0").trim('/')
                        }.ifEmpty { "Storage" }
                        val prefix = if (volume == "external" || volume == "external_primary") "" else "$volume/"
                        result += Candidate(
                            uri = ContentUris.withAppendedId(collection, c.getLong(0)).toString(),
                            source = "store:$volume", name = name, folder = prefix + folder, mime = c.getString(2),
                            size = c.getLong(3), durationMs = c.getLong(4), width = c.getInt(5), height = c.getInt(6),
                            added = c.getLong(7) * 1000, modified = c.getLong(8) * 1000,
                        )
                    }
                }
                complete += "store:$volume"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors.incrementAndGet()
                Diagnostics.log("scan", "volume query failed: ${e.javaClass.simpleName}")
            }
        }
        return Enumeration(result, complete)
    }

    private suspend fun queryFolders(includeHidden: Boolean, errors: AtomicInteger): Enumeration {
        val result = mutableListOf<Candidate>()
        val complete = mutableSetOf<String>()
        for (root in db.meta().folders("saf")) {
            val tree = Uri.parse(root.value)
            val source = "saf:${root.value}"
            var ok = true
            val queue = ArrayDeque<Pair<String, String>>()
            try {
                queue.add(DocumentsContract.getTreeDocumentId(tree) to root.label)
            } catch (e: IllegalArgumentException) {
                errors.incrementAndGet()
                continue
            }
            while (queue.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val (documentId, folder) = queue.removeFirst()
                val columns = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                )
                try {
                    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
                    val cursor = context.contentResolver.query(children, columns, null, null, null)
                    if (cursor == null) {
                        ok = false
                        continue
                    }
                    cursor.use { c ->
                        while (c.moveToNext()) {
                            val id = c.getString(0)
                            val name = c.getString(1) ?: continue
                            val mime = c.getString(2)
                            if (!includeHidden && name.startsWith(".")) continue
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                queue.add(id to "$folder/$name")
                            } else if (mime?.startsWith("video/") == true || Formats.isVideoFile(name)) {
                                val modified = c.getLong(4)
                                result += Candidate(
                                    uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                                    source = source, name = name, folder = folder, mime = mime, size = c.getLong(3),
                                    durationMs = 0, width = 0, height = 0, added = modified, modified = modified,
                                )
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ok = false
                    errors.incrementAndGet()
                    Diagnostics.log("scan", "folder query failed: ${e.javaClass.simpleName}")
                }
            }
            if (ok) complete += source
        }
        return Enumeration(result, complete)
    }

    private suspend fun index(c: Candidate, old: MediaEntity?, thumbnails: Boolean, errors: AtomicInteger) {
        val unchanged = old != null && old.sizeBytes == c.size && old.lastModified == c.modified
        val needsThumbnail = thumbnails && old?.thumbnailPath?.let { File(it).exists() } != true
        if (old != null && unchanged && !needsThumbnail) {
            if (!old.available || old.folder != c.folder || old.name != c.name) {
                db.media().update(old.copy(available = true, folder = c.folder, name = c.name, source = c.source))
            }
            return
        }
        var entity = MediaEntity(
            id = old?.id ?: 0, uri = c.uri, source = c.source, name = c.name, folder = c.folder, mimeType = c.mime,
            sizeBytes = c.size, durationMs = c.durationMs, width = c.width, height = c.height,
            frameRate = old?.frameRate, videoCodec = old?.videoCodec, audioCodec = old?.audioCodec,
            audioTracks = old?.audioTracks, subtitleTracks = old?.subtitleTracks, thumbnailPath = old?.thumbnailPath,
            dateAdded = old?.dateAdded ?: c.added, lastModified = c.modified, available = true,
        )
        entity = probe(entity, thumbnails, errors)
        if (old == null) db.media().insert(entity) else db.media().update(entity)
    }

    /** Unreadable files are still listed, with unknown details, so playback can explain the problem. */
    private fun probe(entity: MediaEntity, thumbnails: Boolean, errors: AtomicInteger): MediaEntity {
        var result = entity
        val uri = Uri.parse(entity.uri)
        var failed = false

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var audio = 0
            var text = 0
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                when {
                    mime.startsWith("video/") -> {
                        val rate = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                                .recoverCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrNull()
                        } else {
                            null
                        }
                        result = result.copy(videoCodec = mime.substringAfter('/'), frameRate = rate)
                    }
                    mime.startsWith("audio/") -> {
                        audio++
                        result = result.copy(audioCodec = mime.substringAfter('/'))
                    }
                    mime.startsWith("text/") || mime.startsWith("application/") -> text++
                }
            }
            result = result.copy(audioTracks = audio, subtitleTracks = text)
        } catch (e: Exception) {
            failed = true
        } finally {
            extractor.release()
        }

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            fun meta(key: Int) = retriever.extractMetadata(key)?.toLongOrNull()
            val duration = meta(MediaMetadataRetriever.METADATA_KEY_DURATION) ?: result.durationMs
            var width = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: result.width
            var height = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: result.height
            val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
            if (rotation == 90 || rotation == 270) width = height.also { height = width }
            result = result.copy(durationMs = duration, width = width, height = height)
            if (thumbnails) result = result.copy(thumbnailPath = thumbnail(retriever, entity, duration))
        } catch (e: Exception) {
            failed = true
        } finally {
            runCatching { retriever.release() }
        }
        if (failed) errors.incrementAndGet()
        return result
    }

    private fun thumbnail(retriever: MediaMetadataRetriever, entity: MediaEntity, durationMs: Long): String? {
        val timeUs = minOf(durationMs / 10, 10_000L) * 1000
        val option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        val frame = if (Build.VERSION.SDK_INT >= 27) {
            retriever.getScaledFrameAtTime(timeUs, option, 480, 270)
        } else {
            retriever.getFrameAtTime(timeUs, option)?.let { full ->
                val height = (480f * full.height / full.width).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(full, 480, height, true)
            }
        } ?: return null
        thumbnailDir.mkdirs()
        val key = UUID.nameUUIDFromBytes("${entity.uri}|${entity.lastModified}".toByteArray())
        val file = File(thumbnailDir, "$key.jpg")
        file.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        frame.recycle()
        return file.absolutePath
    }
}
