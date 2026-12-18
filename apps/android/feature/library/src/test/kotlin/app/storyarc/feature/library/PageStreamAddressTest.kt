package app.storyarc.feature.library

import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.OpdsPageStream
import app.storyarc.core.format.PublicationAccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** An OPDS-PSE stream as an address. iOS's `PageStreamAddressTests` asserts the same cases. */
class PageStreamAddressTest {

    private val stream = OpdsPageStream.of("https://h.example/pse/7/{pageNumber}?w={maxWidth}&k=a%20b&x=1", 9)!!

    @Test
    fun anAddressRoundTrips() {
        assertEquals(stream, PageStreamAddress.stream(PageStreamAddress.make(stream)))
    }

    @Test
    fun anotherSchemeIsNotAStream() {
        assertNull(PageStreamAddress.stream("https://h.example/a.cbz"))
    }

    @Test
    fun anAddressWithABadCountOrTemplateIsNotAStream() {
        assertNull(PageStreamAddress.stream("storyarc-pse://stream?count=3"))
        assertNull(PageStreamAddress.stream("storyarc-pse://stream?count=0&template=https%3A%2F%2Fh%2Fp%2F%7BpageNumber%7D"))
        assertNull(PageStreamAddress.stream("storyarc-pse://stream?count=3&template=file%3A%2F%2F%2Fp%2F%7BpageNumber%7D"))
    }

    @Test
    fun theOpenedArchiveHasThePagesOfTheCount() = runBlocking {
        PageStreamAddress.register(SourceRangeTransport(CertificatePins(), null) { emptyList() })
        val archive = PublicationAccess.registeredArchive(PageStreamAddress.make(stream))
        assertEquals(9, archive?.pages?.size)
    }
}
