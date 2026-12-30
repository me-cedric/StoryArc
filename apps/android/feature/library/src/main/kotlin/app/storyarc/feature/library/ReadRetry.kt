package app.storyarc.feature.library

import app.storyarc.core.model.SourceProbe
import kotlinx.coroutines.delay

/**
 * When a server read that failed is asked again.
 *
 * A first read that stalls once used to be final: the source kept saying "connecting" and
 * nothing asked it again until the network changed or the app came back to the foreground. A
 * read that failed for a reason a second try can cure ([SourceReadFailure.retries]) now waits
 * on the same schedule the source probe uses, [SourceProbe.delayAfter], and reads again.
 *
 * Bounded, unlike the probe loop: a probe is a cheap question, and a read is the whole
 * library. Five tries wait 5, 10, 20, 40 and 80 seconds, then the reader's own Try again (or
 * the next trigger) is what asks.
 */
internal object ReadRetry {
    const val ATTEMPTS = 5

    /**
     * Waits, then calls [read], until it answers that nothing is left to retry or the
     * attempts are used. [wait] is a parameter so a test runs it without a clock.
     */
    suspend fun whileFailing(
        wait: suspend (millis: Long) -> Unit = { delay(it) },
        read: suspend () -> Boolean,
    ) {
        for (failure in 1..ATTEMPTS) {
            wait(SourceProbe.delayAfter(failure))
            if (!read()) return
        }
    }
}
