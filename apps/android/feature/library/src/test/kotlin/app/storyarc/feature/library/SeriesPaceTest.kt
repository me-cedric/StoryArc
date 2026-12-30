package app.storyarc.feature.library

import app.storyarc.core.kavita.KavitaError
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `source-lifecycle`: a Kavita page reads four series at a time, in the page's own order, and a
 * 429 lowers the width to one for the rest of that read. Twin of iOS `SeriesPaceTests`.
 */
class SeriesPaceTest {
    private class Gauge {
        private val now = AtomicInteger()
        val highest = AtomicInteger()
        suspend fun hold() {
            val here = now.incrementAndGet()
            highest.accumulateAndGet(here) { a, b -> maxOf(a, b) }
            delay(15)
            now.decrementAndGet()
        }
    }

    @Test
    fun `no more than four series are read at once`() = runBlocking {
        val gauge = Gauge()

        SeriesPace().map((1..12).toList()) { gauge.hold() }

        assertEquals(SeriesPace.WIDTH, gauge.highest.get())
    }

    @Test
    fun `answers come back in the page's order`() = runBlocking {
        val order = SeriesPace().map((1..12).toList()) { each ->
            delay((13 - each) * 3L)
            each
        }

        assertEquals((1..12).toList(), order)
    }

    @Test
    fun `a 429 lowers the width to one for the rest of the read`() = runBlocking {
        val pace = SeriesPace()
        val laterGauge = Gauge()

        pace.map((1..12).toList()) { each ->
            if (each == 1) {
                runCatching { pace.watch { throw KavitaError.Http(429) } }
            } else if (pace.throttled) {
                laterGauge.hold()
            } else {
                delay(15)
            }
        }

        assertTrue(pace.throttled)
        assertEquals(1, laterGauge.highest.get())
    }

    @Test
    fun `any other failure leaves the width alone`() = runBlocking {
        val pace = SeriesPace()

        runCatching { pace.watch { throw KavitaError.Http(500) } }

        assertFalse(pace.throttled)
    }
}
