package app.storyarc.feature.library

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceKind
import app.storyarc.core.persistence.KavitaFailedSeriesStore
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `source-lifecycle`: a series the first page could not read is written down, the activity
 * list says how many were skipped, and its Try again reads only those. Twin of iOS
 * `SkippedSeriesTests`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SkippedSeriesTest {
    private val sourceId = UUID.randomUUID()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private fun library() = LibraryViewModel(app).also {
        it.addSource(Source(id = sourceId, displayName = "Attic", kind = SourceKind.KAVITA_SERVER))
    }

    @Test
    fun `series the first page skipped are written down and shown as a row`() {
        val library = library()

        library.adoptPartialSources(emptySet(), skipped = mapOf(sourceId to listOf(5, 9)))

        assertEquals(setOf(5, 9), KavitaFailedSeriesStore.open(app).pending(sourceId))
        val row = library.activity.jobs.value.single { it.id == SkippedSeries.jobId(sourceId) }
        assertEquals(ActivityState.Failed, row.state)
        assertEquals("Attic", row.title)
        assertEquals(app.getString(R.string.activity_series_skipped, 2), row.step)
    }

    @Test
    fun `the row leaves when no series are left to read`() {
        val library = library()
        library.adoptPartialSources(emptySet(), skipped = mapOf(sourceId to listOf(5)))

        library.reportSkippedSeries(sourceId, 0)

        assertTrue(library.activity.jobs.value.none { it.id == SkippedSeries.jobId(sourceId) })
    }

    @Test
    fun `only a skipped-series row retries series instead of the whole read`() {
        assertEquals(sourceId, SkippedSeries.sourceOf(SkippedSeries.jobId(sourceId)))
        assertNull(SkippedSeries.sourceOf("source-read-$sourceId"))
    }

    @Test
    fun `the first page hands its skipped series to the read`() {
        val code = File(
            requireNotNull(System.getProperty("storyarc.library.projectDir")),
            "src/main/kotlin/app/storyarc/feature/library/ServerLibrary.kt",
        ).readText()

        assertTrue(code.contains("skipped[source.id] = fetched.failedSeriesIds"))
    }
}
