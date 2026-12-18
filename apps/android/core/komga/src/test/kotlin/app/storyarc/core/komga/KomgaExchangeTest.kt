package app.storyarc.core.komga

import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import app.storyarc.core.persistence.KomgaOrigin
import app.storyarc.core.persistence.serverIdentifier
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as iOS's `KomgaExchangeTests`. */
class KomgaExchangeTest {
    @Test
    fun aPagedPositionIsAPageCountedFromOneAndTheLastPageCompletes() {
        assertEquals(KomgaWrite(7, false), KomgaExchange.write(ReadingPosition.Page(6, 20), false, 20))
        assertEquals(KomgaWrite(20, true), KomgaExchange.write(ReadingPosition.Page(19, 20), false, 20))
        assertEquals(true, KomgaExchange.write(ReadingPosition.Page(3, 20), true, 20)?.completed)
        assertEquals(20, KomgaExchange.write(ReadingPosition.Page(99, 20), false, 20)?.page)
    }

    @Test
    fun aReflowablePositionSendsOnlyCompleted() {
        val reading = ReadingPosition.Reflowable(0.4, "x")
        assertNull(KomgaExchange.write(reading, false, 300))
        assertEquals(KomgaWrite(null, true), KomgaExchange.write(reading, true, 300))
    }

    @Test
    fun komgasPageBecomesAClampedPositionAndAReflowableRecordKeepsItsForm() {
        assertEquals(ReadingPosition.Page(6, 20), KomgaExchange.position(7, 20, null))
        assertEquals(ReadingPosition.Page(19, 20), KomgaExchange.position(99, 20, null))
        val reflowable = KomgaExchange.position(11, 21, ReadingPosition.Reflowable(0.0, ""))
        assertTrue(reflowable is ReadingPosition.Reflowable)
        assertEquals(0.5, (reflowable as ReadingPosition.Reflowable).progression, 0.0)
    }

    private fun record(position: ReadingPosition) =
        ReadingProgress(PublicationIdentity(normalizedPath = "a"), position, updatedAtEpochMillis = 1)

    @Test
    fun onlyAFirstOpenIsSeeded() {
        val held = record(ReadingPosition.Page(1, 20))
        assertEquals(ReadingPosition.Page(6, 20), KomgaExchange.openSeed(7, 20, null))
        assertNull(KomgaExchange.openSeed(7, 20, held))
        assertNull(KomgaExchange.openSeed(0, 20, null))
    }

    @Test
    fun aCompletedBookIsSeededFinishedAtItsLastPageSoClosingItDoesNotMarkItUnread() {
        val identity = PublicationIdentity(normalizedPath = "a")
        val seeded = KomgaExchange.openSeedRecord(identity, 20, 20, completed = true, existing = null, nowEpochMillis = 5)!!
        assertEquals(ReadingPosition.Page(19, 20), seeded.position)
        assertTrue(seeded.isFinished)
        assertEquals(5L, seeded.finishedAtEpochMillis)
        assertEquals(seeded.position, seeded.syncedPosition)
        assertEquals(KomgaWrite(20, true), KomgaExchange.write(seeded.position, seeded.isFinished, 20))
        val reading = KomgaExchange.openSeedRecord(identity, 7, 20, completed = false, existing = null)!!
        assertEquals(ReadingPosition.Page(6, 20), reading.position)
        assertEquals(false, reading.isFinished)
        assertNull(KomgaExchange.openSeedRecord(identity, 20, 20, completed = true, existing = record(ReadingPosition.Page(1, 20))))
    }

    @Test
    fun aSettledRecordCarriesTheStamp() {
        val record = record(ReadingPosition.Page(2, 9))
        assertEquals(record.position, KomgaExchange.settled(record).syncedPosition)
    }

    @Test
    fun theOriginNamesTheBookAsAServerIdentityAndOnlyForARealSource() {
        val source = UUID.randomUUID()
        assertEquals(
            "book:b1",
            KomgaOrigin(source.toString(), "b1").serverIdentifier?.remoteId,
        )
        assertNull(KomgaOrigin("not-a-uuid", "b1").serverIdentifier)
    }
}
