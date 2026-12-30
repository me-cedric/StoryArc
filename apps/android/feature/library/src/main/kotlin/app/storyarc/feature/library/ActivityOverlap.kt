package app.storyarc.feature.library

/**
 * One read, one line (`background-activity`, no double-up). While the Library strip already
 * says that a source is being read or checked, the indicator on that same screen omits the
 * source-read rows, so the reader never sees the same read reported twice. Other screens draw
 * no strip and keep those rows. A folder scan, a download and a failure are never the strip's
 * to say, so they stay.
 */
object ActivityOverlap {
    fun stripSpeaksOfTheRead(notice: LibraryNotice): Boolean = when (notice) {
        is LibraryNotice.StillBeingRead, is LibraryNotice.Cached, LibraryNotice.Refreshing -> true
        is LibraryNotice.Scanning, is LibraryNotice.Checked, LibraryNotice.Nothing -> false
    }

    fun without(host: ActivityHost, notice: LibraryNotice): ActivityHost {
        if (!stripSpeaksOfTheRead(notice)) return host
        val kept = host.jobs.filterNot { it.kind == ActivityKind.SourceRead && it.state != ActivityState.Failed }
        return ActivityHost(kept, host.onRetry, host.onDismiss, host.ledger)
    }
}
