package app.storyarc.feature.library

import android.content.Context
import app.storyarc.core.kavita.KavitaClient
import app.storyarc.core.kavita.KavitaError
import app.storyarc.core.persistence.DownloadStore
import app.storyarc.core.persistence.KavitaProgressStore
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Why a chapter did not open. A closed set, so every reason owes the reader its own sentence.
 *
 * One sentence, "the server did not send it", used to stand for all of these, and it blamed
 * the server for a device that had run out of memory.
 */
internal enum class EntryFailure(val message: Int) {
    Unreachable(R.string.kavita_open_unreachable),
    Refused(R.string.kavita_open_refused),
    NotFound(R.string.kavita_open_not_found),
    OutOfSpace(R.string.kavita_open_out_of_space),
    OutOfMemory(R.string.kavita_open_out_of_memory),
    Interrupted(R.string.kavita_open_interrupted),
    Unreadable(R.string.kavita_open_unreadable),
    ;

    companion object {
        fun of(error: Throwable): EntryFailure = when {
            error is OutOfMemoryError -> OutOfMemory
            error is KavitaError.KeyRejected -> Refused
            error is KavitaError.Untrusted -> Refused
            error is KavitaError.Http -> when (error.status) {
                401, 403 -> Refused
                404 -> NotFound
                else -> Unreachable
            }
            error is KavitaError -> Unreachable
            error is java.net.UnknownHostException -> Unreachable
            error is java.net.SocketTimeoutException -> Unreachable
            error is java.net.ConnectException -> Unreachable
            error is IOException && error.message.orEmpty().let {
                it.contains("ENOSPC") || it.contains("No space left")
            } -> OutOfSpace
            else -> Interrupted
        }
    }
}

/**
 * A chapter's file in the cache, when one finished arriving on an earlier try.
 *
 * A file only gets its final name once the whole body is on disk, so one that exists is whole.
 */
internal fun cachedChapter(context: Context, chapterId: Int): File? =
    File(context.cacheDir, "kavita")
        .listFiles { file -> file.name.startsWith("chapter-$chapterId.") && !file.name.endsWith(".part") }
        ?.firstOrNull { it.length() > 0 }

/**
 * Streams a chapter to the cache and returns the finished file, or throws why it could not.
 *
 * To disk rather than into memory: a chapter is a whole archive, and a release build holding
 * one in a byte array is how a large issue ran the app out of memory. The file is written
 * under a `.part` name and renamed when complete, so no one ever reads half of it.
 */
internal suspend fun streamChapter(
    context: Context,
    client: KavitaClient,
    chapterId: Int,
    onProgress: (received: Long, total: Long) -> Unit = { _, _ -> },
): File {
    cachedChapter(context, chapterId)?.let { return it }
    return withContext(Dispatchers.IO) {
        val part = File(kavitaCacheFile(context, chapterId, null).parentFile, "chapter-$chapterId.part")
        val mediaType = client.chapterToFile(chapterId, part, onProgress)
        val target = kavitaCacheFile(context, chapterId, mediaType)
        target.delete()
        if (!part.renameTo(target)) {
            part.delete()
            throw IOException("could not move the chapter into place")
        }
        target
    }
}

/**
 * The file of a chapter this device keeps offline, or null.
 *
 * A chapter the download queue finished is a publication this device has opened under its own
 * id, so [KavitaProgressStore] names it by chapter. Opening it again asks the server for nothing.
 */
internal fun keptChapterFile(context: Context, progress: KavitaProgressStore, chapterId: Int): File? {
    val id = progress.publicationForChapter(chapterId) ?: return null
    val store = DownloadStore.open(context)
    val kept = store.library().finished.firstOrNull { it.id == id } ?: return null
    return store.location(kept).takeIf { it.isFile }
}

/** What [streamChapter] threw, as a reason; cancellation is not a failure and passes through. */
internal inline fun <T> failing(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Throwable) {
    Result.failure(error)
}
