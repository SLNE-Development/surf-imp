package dev.slne.surf.imp.paper.gui

/**
 * Slots of the gift editor: the items go into the inner seven columns of the upper five rows, the side
 * columns and the button row form the frame, like the paginated views of the surf inventory framework.
 */
object EditorLayout {

    const val SIZE = 54

    val contentSlots: List<Int> = (0 until 45).filter { it % 9 in 1..7 }

    val lockedSlots: Set<Int> = (0 until SIZE).toSet() - contentSlots.toSet()

    /** Splits [items] into those that fit into the content slots and the rest. */
    fun <T> split(items: List<T>): Pair<List<T>, List<T>> = items.take(contentSlots.size) to items.drop(contentSlots.size)
}
