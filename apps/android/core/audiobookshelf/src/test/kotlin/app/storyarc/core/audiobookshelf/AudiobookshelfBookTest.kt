package app.storyarc.core.audiobookshelf

import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors iOS's `AudiobookshelfBookTests`, case for case. */
class AudiobookshelfBookTest {
    private val identity = PublicationIdentity(contentDigest = "a")

    private fun item(json: String) = absJson.decodeFromString<AbsItem>(json)

    @Test
    fun `several files play as files and each is named by the chapter that starts in it`() {
        val origin = AbsOrigin.of("s", item(AbsFixtures.ITEM))
        assertEquals(listOf(100.0, 200.0), origin.partSeconds)
        // Chapter "One" starts in file 1; "Two" starts at 150.5, inside file 2.
        assertEquals(listOf("One", "Two"), origin.partTitles)
        assertTrue(origin.chapters.isEmpty())
    }

    @Test
    fun `a file with no chapter starting in it is named by its file name`() {
        val plain = AbsFixtures.ITEM.replace(Regex(""""chapters":\[.*]"""), """"chapters":[]""")
        assertEquals(listOf("01", "02"), AbsOrigin.of("s", item(plain)).partTitles)
    }

    @Test
    fun `one file with chapters plays as its chapters`() {
        val one = """{"id":"li_2","media":{"duration":300.0,"audioFiles":[{"index":1,"ino":"9","duration":300.0}],
            "chapters":[{"id":0,"start":0,"end":100,"title":"A"},{"id":1,"start":100,"end":300,"title":"B"}]}}"""
        val origin = AbsOrigin.of("s", item(one))
        assertEquals(listOf(100.0, 200.0), origin.partSeconds)
        assertEquals(listOf("A", "B"), origin.chapters.map { it.title })
    }

    @Test
    fun `one file with no chapters is one part`() {
        val one = """{"id":"li_3","media":{"audioFiles":[{"index":1,"ino":"9","duration":300.0}]}}"""
        assertEquals(listOf(300.0), AbsOrigin.of("s", item(one)).partSeconds)
    }

    @Test
    fun `an origin survives the file in the book folder, and a folder without one reads null`() {
        val folder = File.createTempFile("abs", "").apply { delete(); mkdirs() }
        try {
            assertNull(AbsOrigin.read(folder))
            val origin = AbsOrigin.of("s", item(AbsFixtures.ITEM))
            origin.write(folder)
            assertEquals(origin, AbsOrigin.read(folder))
        } finally {
            folder.deleteRecursively()
        }
    }

    private fun local(position: ReadingPosition) =
        ReadingProgress(identity, position, updatedAtEpochMillis = 1_700_000_000_000)

    @Test
    fun `a server record with no local one seeds a synced record`() {
        val saved = AudiobookshelfSync.settle(AbsProgress(150.0, 300.0), null, identity, listOf(100.0, 200.0))
        assertEquals(ReadingPosition.Listening(1, 2, 50_000, 200_000), saved?.position)
        assertEquals(saved?.position, saved?.syncedPosition)
    }

    @Test
    fun `no server record leaves the local one and a behind server keeps it`() {
        val here = local(ReadingPosition.Listening(1, 2, 50_000, 200_000))
        assertNull(AudiobookshelfSync.settle(null, here, identity, listOf(100.0, 200.0)))
        assertNull(AudiobookshelfSync.settle(AbsProgress(10.0), here, identity, listOf(100.0, 200.0)))
    }

    @Test
    fun `a server that is ahead is adopted and stamped as synced`() {
        val here = local(ReadingPosition.Listening(0, 2, 5_000, 100_000))
        val saved = AudiobookshelfSync.settle(AbsProgress(150.0), here, identity, listOf(100.0, 200.0))
        assertEquals(ReadingPosition.Listening(1, 2, 50_000, 200_000), saved?.position)
        assertEquals(saved?.position, saved?.syncedPosition)
    }

    @Test
    fun `a book opened with no record and no answer may not push, and any other may`() {
        val gate = AudiobookshelfPushGate()
        gate.opened("a", hadLocalRecord = false, pullAnswered = false)
        gate.opened("b", hadLocalRecord = true, pullAnswered = false)
        gate.opened("c", hadLocalRecord = false, pullAnswered = true)
        assertFalse(gate.mayPush("a"))
        assertTrue(gate.mayPush("b"))
        assertTrue(gate.mayPush("c"))
        assertFalse(gate.mayPush("never opened"))
        // A later open that fails the rule closes a gate an earlier one opened.
        gate.opened("c", hadLocalRecord = false, pullAnswered = false)
        assertFalse(gate.mayPush("c"))
    }

    @Test
    fun `a start position is not sent over a finished book but a finish and any other save are`() {
        val start = local(ReadingPosition.Listening(0, 2, 0, 100_000))
        val done = local(ReadingPosition.Listening(1, 2, 200_000, 200_000)).copy(isFinished = true)
        assertFalse(AudiobookshelfSync.mayPush(start, done))
        assertTrue(AudiobookshelfSync.mayPush(done, done))
        assertTrue(AudiobookshelfSync.mayPush(start, start))
        assertTrue(AudiobookshelfSync.mayPush(start, null))
    }

    @Test
    fun `the pull timeout is four seconds`() {
        assertEquals(4_000L, AudiobookshelfSync.PULL_TIMEOUT_MILLIS)
    }

    @Test
    fun `the token is stored in the catalogue's bearer format and printed nowhere`() {
        val account = app.storyarc.core.model.AudiobookshelfAccount("https://abs.example", "root", "tok123")
        val held = app.storyarc.core.catalogue.OpdsCredential.of(AbsSource.stored(account))
        assertEquals(app.storyarc.core.catalogue.OpdsCredential.Bearer("tok123"), held)
        assertFalse(account.toString().contains("tok123"))
        assertFalse(AbsOrigin.of("s", item(AbsFixtures.ITEM)).toString().contains("tok123"))
    }
}
