package app.storyarc.feature.library

import android.app.Application
import app.storyarc.core.persistence.KavitaFailedSeriesStore
import java.util.UUID

/**
 * The series of a Kavita server that could not be read, and the row that says so.
 *
 * A series whose volumes failed twice is skipped, and the page goes on without it. The first
 * page used to drop the id, so the series was lost until a later page happened to hold it
 * again. It is now written to [KavitaFailedSeriesStore], and the activity list shows a row
 * with how many were skipped. That row's Try again reads only those series, not the library.
 * iOS's `SkippedSeries` is the same rule.
 */
internal object SkippedSeries {
    private const val PREFIX = "series-skipped-"

    fun jobId(source: UUID) = PREFIX + source

    /** The source a skipped-series row belongs to, or null for any other row. */
    fun sourceOf(jobId: String): UUID? =
        jobId.removePrefix(PREFIX).takeIf { it != jobId }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
}

/** Writes a read's skipped series down and shows the row, once for each source. */
internal fun LibraryViewModel.noteSkippedSeries(skipped: Map<UUID, List<Int>>) {
    if (skipped.isEmpty()) return
    val store = KavitaFailedSeriesStore.open(getApplication())
    for ((source, ids) in skipped) {
        store.record(source, store.pending(source) + ids)
        reportSkippedSeries(source, store.pending(source).size)
    }
}

/** The row for [left] skipped series of [source]: shown while any remain, gone when none do. */
internal fun LibraryViewModel.reportSkippedSeries(source: UUID, left: Int) {
    val id = SkippedSeries.jobId(source)
    if (left == 0) return activity.finish(id)
    val title = _registry.value[source]?.displayName ?: return
    activity.start(
        ActivityJob(
            id,
            ActivityKind.SourceRead,
            title,
            getApplication<Application>().getString(R.string.activity_series_skipped, left),
            ActivityProgress.Indeterminate,
            ActivityState.Failed,
        ),
    )
}

/** Try again from the activity list: a skipped-series row reads those series, any other row the servers. */
fun LibraryViewModel.retryActivity(job: ActivityJob) {
    if (SkippedSeries.sourceOf(job.id) != null) retryFailedKavitaSeries() else retryServers()
}
