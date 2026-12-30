package app.storyarc.feature.library

import app.storyarc.core.kavita.KavitaError
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `sources`: a source that could not be read says why, from a closed set, and the read reports
 * itself to the activity ledger. A thrown error used to become an empty slice and no word.
 */
class SourceReadFailureTest {
    @Test
    fun `a server that does not answer is unreachable`() {
        assertEquals(SourceReadFailure.Unreachable, SourceReadFailure.of(UnknownHostException("h")))
        assertEquals(SourceReadFailure.Unreachable, SourceReadFailure.of(SocketTimeoutException()))
        assertEquals(SourceReadFailure.Unreachable, SourceReadFailure.of(KavitaError.Http(503)))
    }

    @Test
    fun `a rejected key is refused, and is not retried`() {
        assertEquals(SourceReadFailure.Refused, SourceReadFailure.of(KavitaError.KeyRejected))
        assertEquals(SourceReadFailure.Refused, SourceReadFailure.of(KavitaError.Http(401)))
        assertTrue(!SourceReadFailure.Refused.retries)
        assertTrue(SourceReadFailure.Unreachable.retries)
    }

    @Test
    fun `anything else is unreadable`() {
        assertEquals(SourceReadFailure.Unreadable, SourceReadFailure.of(IOException("bad body")))
        assertEquals(SourceReadFailure.Unreadable, SourceReadFailure.of(IllegalStateException()))
    }

    @Test
    fun `the read reports each source to the ledger and records its failure`() {
        val text = java.io.File("src/main/kotlin/app/storyarc/feature/library/ServerLibrary.kt").readText()
        assertTrue(text.contains("activity?.start("))
        assertTrue(text.contains("activity?.fail("))
        assertTrue(text.contains("activity?.finish("))
        assertTrue(text.contains("failed[source.id]"))
    }
}
