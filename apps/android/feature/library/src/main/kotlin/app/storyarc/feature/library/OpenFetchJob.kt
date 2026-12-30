package app.storyarc.feature.library

/**
 * A comic or book fetched for the reader to open, as a job on the indicator: named for the
 * publication, with the bytes received as a percentage when the server states a size. It leaves
 * the list when the reader opens it or the fetch fails; a failure is said where the reader tapped.
 */
internal object OpenFetchJob {
    fun id(chapterId: Int) = "open-fetch-$chapterId"

    fun start(activity: ActivityJobs?, chapterId: Int, title: String, step: String) {
        activity?.start(
            ActivityJob(id(chapterId), ActivityKind.OpenFetch, title, step, ActivityProgress.Indeterminate, ActivityState.Running),
        )
    }

    fun progress(activity: ActivityJobs?, chapterId: Int, received: Long, total: Long) {
        val shown = if (total > 0) ActivityProgress.Fraction(received.toFloat() / total) else ActivityProgress.Indeterminate
        activity?.update(id(chapterId), progress = shown)
    }

    fun end(activity: ActivityJobs?, chapterId: Int) {
        activity?.finish(id(chapterId))
    }
}
