package app.storyarc.feature.library

import app.storyarc.core.kavita.KavitaError
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * How many of a Kavita page's series are read at once.
 *
 * A page costs one request per series for its volumes and one for its status, up to sixty
 * series, and used to run them one after the other. Up to [WIDTH] series now run together, and
 * the results come back in the order the page listed them, so the shelf's sort never depends
 * on which request answered first.
 *
 * A server that answers 429 is saying it is being asked too fast. From then on the rest of this
 * read goes one request at a time, so the same source is not asked faster than it asked us to.
 * Each read makes its own [SeriesPace]: the next read starts wide again.
 */
internal class SeriesPace(width: Int = WIDTH) {
    private val gate = Semaphore(width)
    private val serial = Mutex()

    @Volatile
    var throttled = false
        private set

    /** [transform] over every item, at most the pace's width at once, in the order given. */
    suspend fun <T, R> map(items: List<T>, transform: suspend (T) -> R): List<R> = coroutineScope {
        items.map { item ->
            async { gate.withPermit { if (throttled) serial.withLock { transform(item) } else transform(item) } }
        }.awaitAll()
    }

    /** Runs [request] and notes a 429 from the server, then passes the answer or error on. */
    suspend fun <R> watch(request: suspend () -> R): R = try {
        request()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        if (error is KavitaError.Http && error.status == TOO_MANY_REQUESTS) throttled = true
        throw error
    }

    companion object {
        const val WIDTH = 4
        private const val TOO_MANY_REQUESTS = 429
    }
}
