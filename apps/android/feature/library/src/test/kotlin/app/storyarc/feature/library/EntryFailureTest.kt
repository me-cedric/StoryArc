package app.storyarc.feature.library

import app.storyarc.core.kavita.KavitaError
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `kavita-server`: a reading-list entry that does not open names its reason from a closed set.
 * "The server did not send it" was the one sentence for every cause, and it hid an
 * out-of-memory failure of the app itself behind a blame of the server.
 */
class EntryFailureTest {
    @Test
    fun `an unreachable server is unreachable`() {
        assertEquals(EntryFailure.Unreachable, EntryFailure.of(UnknownHostException("host")))
        assertEquals(EntryFailure.Unreachable, EntryFailure.of(SocketTimeoutException()))
        assertEquals(EntryFailure.Unreachable, EntryFailure.of(ConnectException("refused")))
        assertEquals(EntryFailure.Unreachable, EntryFailure.of(KavitaError.Http(503)))
    }

    @Test
    fun `a rejected key or a forbidden download is refused`() {
        assertEquals(EntryFailure.Refused, EntryFailure.of(KavitaError.KeyRejected))
        assertEquals(EntryFailure.Refused, EntryFailure.of(KavitaError.Http(401)))
        assertEquals(EntryFailure.Refused, EntryFailure.of(KavitaError.Http(403)))
    }

    @Test
    fun `a chapter the server does not have is not found`() {
        assertEquals(EntryFailure.NotFound, EntryFailure.of(KavitaError.Http(404)))
    }

    @Test
    fun `the device running out of room or memory is the device's fault, not the server's`() {
        assertEquals(EntryFailure.OutOfSpace, EntryFailure.of(IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(EntryFailure.OutOfMemory, EntryFailure.of(OutOfMemoryError()))
    }

    @Test
    fun `a connection that drops part way is interrupted`() {
        assertEquals(EntryFailure.Interrupted, EntryFailure.of(IOException("unexpected end of stream")))
    }
}
