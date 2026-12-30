package app.storyarc.feature.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** What kind of work a job is. The declaration order is the order they lead in (design D2). */
enum class ActivityKind { OpenFetch, SourceRead, LibrarySync, Downloads, PendingPositions }

enum class ActivityState { Running, Waiting, Failed, Done }

/** How far along a job is, when it can say. */
sealed interface ActivityProgress {
    /** The percentage this shows, or null when the job cannot say how far along it is. */
    val percent: Int?

    data object Indeterminate : ActivityProgress {
        override val percent: Int? = null
    }

    data class Fraction(val value: Float) : ActivityProgress {
        override val percent: Int get() = (value.coerceIn(0f, 1f) * 100).toInt()
    }

    data class Count(val done: Int, val total: Int) : ActivityProgress {
        override val percent: Int get() = if (total <= 0) 0 else (done.coerceIn(0, total) * 100L / total).toInt()
    }
}

/** One piece of background work. [title] and [step] are already in the reader's language. */
data class ActivityJob(
    val id: String,
    val kind: ActivityKind,
    val title: String,
    val step: String?,
    val progress: ActivityProgress,
    val state: ActivityState,
)

/** What the indicator says: the lead job, and how many others run beside it. */
data class ActivityLine(
    val job: ActivityJob,
    val more: Int,
) {
    val waiting: Boolean get() = job.state == ActivityState.Waiting
    val failed: Boolean get() = job.state == ActivityState.Failed
}

/** The one place text enters a job. A job is shown on every main page, so it holds no secret. */
object ActivityText {
    private val address = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val secret = Regex("""\b(?:api[_-]?key|token|password)=\S+""", RegexOption.IGNORE_CASE)

    fun safe(text: String): String =
        text.replace(address, "").replace(secret, "").replace(Regex("""\s+"""), " ").trim()
}

/**
 * Every job the app is running, joined (`background-activity`). It does not own the work: each
 * runner reports into it through `start`, `update`, `finish` and `fail`, and the ranking below
 * decides what the one line says.
 */
class ActivityJobs {
    private val state = MutableStateFlow<List<ActivityJob>>(emptyList())
    val jobs: StateFlow<List<ActivityJob>> = state

    fun start(job: ActivityJob) {
        val safe = job.copy(title = ActivityText.safe(job.title), step = job.step?.let(ActivityText::safe))
        state.update { list -> list.filterNot { it.id == job.id } + safe }
    }

    fun update(id: String, step: String? = null, progress: ActivityProgress? = null, state: ActivityState? = null) {
        this.state.update { list ->
            list.map {
                if (it.id != id) it else it.copy(
                    step = step?.let(ActivityText::safe) ?: it.step,
                    progress = progress ?: it.progress,
                    state = state ?: it.state,
                )
            }
        }
    }

    /** A finished job leaves. */
    fun finish(id: String) = state.update { list -> list.filterNot { it.id == id } }

    /** A failed job stays until the reader dismisses it or it is started again. */
    fun fail(id: String, reason: String) = update(id, step = reason, state = ActivityState.Failed)

    fun dismiss(id: String) = finish(id)

    companion object {
        /**
         * The job the line leads with. A failure that needs attention leads only when nothing is
         * running or waiting to run; otherwise the kinds lead in their declared order.
         */
        fun lead(jobs: List<ActivityJob>): ActivityJob? {
            fun first(state: ActivityState) = jobs.filter { it.state == state }.minByOrNull { it.kind.ordinal }
            return first(ActivityState.Running) ?: first(ActivityState.Failed) ?: first(ActivityState.Waiting)
        }

        fun line(jobs: List<ActivityJob>): ActivityLine? {
            val lead = lead(jobs) ?: return null
            val others = jobs.count { it.id != lead.id && it.state != ActivityState.Done && it.state != ActivityState.Failed }
            return ActivityLine(lead, others)
        }
    }
}
