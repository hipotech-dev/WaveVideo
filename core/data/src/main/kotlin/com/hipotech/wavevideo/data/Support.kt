package com.hipotech.wavevideo.data

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.room.Room
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hipotech.wavevideo.model.Formats
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** In-memory log for the diagnostics screen. Paths and URIs are removed before storing. */
object Diagnostics {
    private val buffer = ArrayDeque<String>()

    @Synchronized
    fun log(tag: String, message: String) {
        val line = "$tag: ${Formats.redact(message)}"
        buffer.addLast(line)
        while (buffer.size > 200) buffer.removeFirst()
        Log.i("WaveVideo", line)
    }

    @Synchronized
    fun entries(): List<String> = buffer.toList().asReversed()
}

sealed interface DeleteOutcome {
    data object Done : DeleteOutcome

    /** Show the system dialog. If [retryAfter] is true, call delete again once the user agrees. */
    data class Confirm(val sender: IntentSender, val retryAfter: Boolean) : DeleteOutcome
    data class Failed(val reason: String) : DeleteOutcome
}

class FileDeleter @Inject constructor(@ApplicationContext private val context: Context) {
    suspend fun delete(uriString: String): DeleteOutcome = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        try {
            when {
                DocumentsContract.isDocumentUri(context, uri) ->
                    if (DocumentsContract.deleteDocument(context.contentResolver, uri)) {
                        DeleteOutcome.Done
                    } else {
                        DeleteOutcome.Failed("The storage provider refused to delete this file.")
                    }
                Build.VERSION.SDK_INT >= 30 ->
                    DeleteOutcome.Confirm(MediaStore.createDeleteRequest(context.contentResolver, listOf(uri)).intentSender, false)
                context.contentResolver.delete(uri, null, null) > 0 -> DeleteOutcome.Done
                else -> DeleteOutcome.Failed("The file could not be deleted.")
            }
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) {
                DeleteOutcome.Confirm(e.userAction.actionIntent.intentSender, true)
            } else {
                DeleteOutcome.Failed("Android did not allow deleting this file.")
            }
        } catch (e: Exception) {
            Diagnostics.log("delete", "failed: ${e.javaClass.simpleName}")
            DeleteOutcome.Failed("The file could not be deleted.")
        }
    }
}

class ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun scanner(): MediaScanner
    }

    override suspend fun doWork(): Result {
        EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).scanner().scan().join()
        return Result.success()
    }

    companion object {
        /** Android decides when this actually runs; it is a convenience, not a guarantee. */
        fun schedule(context: Context, enabled: Boolean) {
            val manager = WorkManager.getInstance(context)
            if (enabled) {
                val request = PeriodicWorkRequestBuilder<ScanWorker>(12, TimeUnit.HOURS).build()
                manager.enqueueUniquePeriodicWork("library-scan", ExistingPeriodicWorkPolicy.KEEP, request)
            } else {
                manager.cancelUniqueWork("library-scan")
            }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    // No destructive migration fallback: a schema change must ship with a real Migration.
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): WaveDatabase =
        Room.databaseBuilder(context, WaveDatabase::class.java, "wavevideo.db").build()
}

@Module
@InstallIn(SingletonComponent::class)
interface RepositoryModule {
    @Binds
    fun library(implementation: RoomLibraryRepository): LibraryRepository
}
