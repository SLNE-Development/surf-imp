package dev.slne.surf.imp.paper.gift

/**
 * Remembers whether this server has seen the collect date as open, so the opening is announced exactly once,
 * no matter whether [CollectTicker] or `/imp date` notices it first.
 */
class OpeningTracker {

    private var wasOpen: Boolean? = null

    /** Whether the date was last seen as closed, so everyone online is still going to be told. */
    val announcementPending: Boolean
        @Synchronized get() = wasOpen == false

    /** Records the current state; true if this is the change from closed to open. */
    @Synchronized
    fun observe(open: Boolean): Boolean {
        val opened = wasOpen == false && open
        wasOpen = open
        return opened
    }
}
