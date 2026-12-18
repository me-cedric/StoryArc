package app.storyarc.core.kosync

import android.content.ContentResolver
import android.net.Uri
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.UntrustedCertificate
import app.storyarc.core.model.KosyncAccount
import app.storyarc.core.model.ProgressMergeOutcome
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import app.storyarc.core.persistence.CertificatePinStore
import app.storyarc.core.persistence.KosyncAccountStore
import app.storyarc.core.persistence.ProgressStore
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** How the configured server last answered. Never an error the reader has to dismiss. */
enum class KosyncStatus { IDLE, REACHABLE, UNREACHABLE, REFUSED }

/** What a pull decided: a record to keep, and a record to send. Either may be absent. */
internal data class KosyncSettled(val save: ReadingProgress?, val push: ReadingProgress?)

/**
 * Pull when a book opens and push when a position is saved, against the one server the reader
 * configured. iOS's `KosyncSync` is the same behaviour.
 *
 * The local store stays the authority and reading never waits on the server: a pull is capped
 * at [PULL_MILLIS], a push runs on its own scope, and every failure only changes [status].
 */
object KosyncSync {
    /** Set once at launch. Null means no server is configured and no request is made. */
    @Volatile var accounts: () -> KosyncAccount? = { null }

    /** Set once at launch to the app's one pin set. */
    @Volatile var pins: CertificatePins = CertificatePins()

    /** Where the account lives. Set once at launch; the Settings rows are hidden while it is null. */
    @Volatile var accountStore: KosyncAccountStore? = null

    /** Where accepted certificates are kept, so a pin outlives the process. */
    @Volatile var pinStore: CertificatePinStore? = null

    private val _status = MutableStateFlow(KosyncStatus.IDLE)
    val status: StateFlow<KosyncStatus> = _status.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val documents = ConcurrentHashMap<String, String>()
    // Paths whose server answered this session, or that had a local record when the book opened.
    private val pushable = ConcurrentHashMap.newKeySet<String>()
    private val sending = Mutex()
    private val generation = AtomicLong()
    private const val PULL_MILLIS = 4_000L

    /**
     * Whether the server accepts this account. Null when it does, else the reason. Also
     * moves [status], so the Settings row and the readers agree.
     */
    suspend fun check(account: KosyncAccount): KosyncError? =
        try {
            KosyncClient(account, pins).authorize()
            _status.value = KosyncStatus.REACHABLE
            null
        } catch (error: KosyncError) {
            note(error)
            error
        }

    /** Accepts one certificate the reader has seen described, and keeps the decision. */
    fun trust(certificate: UntrustedCertificate) {
        pins.pin(certificate.fingerprint, certificate.host)
        pinStore?.save(pins.all)
    }

    /**
     * Asks the server where the book is, and merges the answer into the local record by the
     * conflict rules. Call it just before the reader reads its recorded position.
     *
     * [fallback] stands in for a book with no local record yet, so the answer has a kind and a
     * length to be read against; nothing is saved unless the server is ahead.
     */
    suspend fun pull(
        progress: ProgressStore,
        resolver: ContentResolver,
        path: String,
        identity: PublicationIdentity,
        fallback: ReadingPosition,
        fragment: Int = 1,
    ) {
        val account = accounts() ?: return
        val document = documentId(resolver, path) ?: return
        val local = progress.progress(identity)
        val remote = ask(KosyncClient(account, pins), path, document, hadLocal = local != null) ?: return
        val settled = settle(remote, local, fallback, identity, System.currentTimeMillis())
        settled.save?.let { progress.save(it) }
        settled.push?.let { push(resolver, path, it, fragment) }
    }

    /**
     * The server's record, or null when it has none, does not answer or is too slow. An answer
     * of any kind, "no record" included, lets this session push the book. Without one the
     * reader would save position 0 and the push would send it over the real position.
     */
    internal suspend fun ask(client: KosyncClient, path: String, document: String, hadLocal: Boolean): KosyncRemote? {
        if (hadLocal) pushable.add(path)
        var answered = false
        val remote = try {
            withTimeoutOrNull(PULL_MILLIS) { client.progress(document).also { answered = true } }
        } catch (error: KosyncError) {
            note(error)
            return null
        }
        if (!answered) return null
        pushable.add(path)
        _status.value = KosyncStatus.REACHABLE
        return remote
    }

    internal fun mayPush(path: String): Boolean = path in pushable

    /** Sends a saved position, without waiting. A later save replaces one still waiting. */
    fun push(resolver: ContentResolver, path: String, record: ReadingProgress, fragment: Int = 1) {
        val account = accounts() ?: return
        if (!mayPush(path)) return
        val progress = KosyncProgress.progress(record.position, fragment) ?: return
        val mine = generation.incrementAndGet()
        scope.launch {
            sending.withLock {
                if (generation.get() != mine) return@withLock
                val document = documentId(resolver, path) ?: return@withLock
                try {
                    KosyncClient(account, pins).push(document, progress, record.position.fraction)
                    _status.value = KosyncStatus.REACHABLE
                } catch (error: KosyncError) {
                    note(error)
                }
            }
        }
    }

    internal fun settle(
        remote: KosyncRemote,
        local: ReadingProgress?,
        fallback: ReadingPosition,
        identity: PublicationIdentity,
        now: Long,
    ): KosyncSettled {
        val base = local ?: ReadingProgress(identity, fallback, updatedAtEpochMillis = 0)
        if (remote.percentage == base.position.fraction) return KosyncSettled(null, null)
        return when (val outcome = KosyncProgress.merge(remote, base)) {
            is ProgressMergeOutcome.AdoptRemote -> KosyncSettled(settled(outcome.progress, remote, now), null)
            is ProgressMergeOutcome.KeepLocalAndPush -> KosyncSettled(null, outcome.progress.takeIf { local != null })
            is ProgressMergeOutcome.Conflict -> settled(outcome.resolved, remote, now).let { KosyncSettled(it, it) }
        }
    }

    // The position came from the server or goes to it, so the next merge must not read it as a change.
    // A reflowable position the server moved has no locator of its own, only a fraction: a kept
    // locator would win on reopen and the adoption would not show.
    private fun settled(record: ReadingProgress, remote: KosyncRemote, now: Long): ReadingProgress {
        val said = record.position
        val position = if (said is ReadingPosition.Reflowable && said.progression == remote.percentage.coerceIn(0.0, 1.0)) {
            ReadingPosition.Reflowable(said.progression, "")
        } else {
            said
        }
        return record.copy(position = position, syncedPosition = position, updatedAtEpochMillis = now)
    }

    private fun note(error: KosyncError) {
        _status.value = if (error is KosyncError.Refused) KosyncStatus.REFUSED else KosyncStatus.UNREACHABLE
    }

    /** The book's name on the server, or null for a path this app cannot sample (a stream). */
    internal fun documentId(resolver: ContentResolver, path: String): String? {
        documents[path]?.let { return it }
        val named = runCatching {
            val channel = when {
                path.startsWith("content://") ->
                    resolver.openFileDescriptor(Uri.parse(path), "r")?.let { FileInputStream(it.fileDescriptor).channel }
                path.startsWith("/") -> RandomAccessFile(path, "r").channel
                else -> null
            }
            channel?.use { file -> KosyncDocumentId.make { offset, length -> sample(file, offset, length) } }
        }.getOrNull() ?: return null
        documents[path] = named
        return named
    }

    private fun sample(file: FileChannel, offset: Long, length: Int): ByteArray? {
        val buffer = ByteBuffer.allocate(length)
        val read = file.read(buffer, offset)
        return if (read <= 0) null else buffer.array().copyOf(read)
    }
}
