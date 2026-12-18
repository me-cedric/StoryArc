package app.storyarc.core.model

/**
 * Where the reader is among the panels of one page.
 *
 * A page with fewer than two panels shows whole, so its walk is inert: [next] and [previous]
 * return null and the caller turns the page. iOS's `PanelWalk` is the same rule.
 */
data class PanelWalk(val count: Int, val index: Int) {
    /** The walk one panel on, or null at the last panel, where the next page is due. */
    fun next(): PanelWalk? = if (count >= 2 && index + 1 < count) copy(index = index + 1) else null

    /** The walk one panel back, or null at the first panel, where the previous page is due. */
    fun previous(): PanelWalk? = if (count >= 2 && index > 0) copy(index = index - 1) else null

    companion object {
        /** Starts on the first panel when the reader arrived forward, on the last when back. */
        fun opening(count: Int, forward: Boolean) = PanelWalk(count, if (forward) 0 else maxOf(0, count - 1))
    }
}
