package app.storyarc.feature.library

import androidx.annotation.StringRes

/**
 * Why a source could not be read, from a closed set. A server that does not answer is retried by
 * the schedule; one that refuses the key is not, because asking again cannot change the answer.
 */
enum class SourceReadFailure(@StringRes val message: Int, val retries: Boolean) {
    Unreachable(R.string.activity_read_unreachable, retries = true),
    Refused(R.string.activity_read_refused, retries = false),
    Unreadable(R.string.activity_read_unreadable, retries = true),
    ;

    companion object {
        fun of(failure: Throwable): SourceReadFailure = when (EntryFailure.of(failure)) {
            EntryFailure.Unreachable -> Unreachable
            EntryFailure.Refused -> Refused
            else -> Unreadable
        }
    }
}
