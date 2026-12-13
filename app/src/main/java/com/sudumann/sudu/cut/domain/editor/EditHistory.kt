package com.sudumann.sudu.cut.domain.editor

/**
 * Undo/redo stack as an immutable value: `past` (oldest first), the `present` snapshot and
 * `future` (next redo first). Every operation returns a new history.
 */
data class EditHistory<T>(
    val present: T,
    val past: List<T> = emptyList(),
    val future: List<T> = emptyList(),
) {
    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** Records [next] as the new present. A new edit clears the redo stack. */
    fun push(next: T, limit: Int = DEFAULT_LIMIT): EditHistory<T> {
        if (next == present) return this
        val trimmed = (past + present).takeLast(limit)
        return EditHistory(present = next, past = trimmed, future = emptyList())
    }

    fun undo(): EditHistory<T> {
        if (past.isEmpty()) return this
        return EditHistory(
            present = past.last(),
            past = past.dropLast(1),
            future = listOf(present) + future,
        )
    }

    fun redo(): EditHistory<T> {
        if (future.isEmpty()) return this
        return EditHistory(
            present = future.first(),
            past = past + present,
            future = future.drop(1),
        )
    }

    /** Replaces the present without touching undo/redo (live drags, background fields). */
    fun replacePresent(next: T): EditHistory<T> = copy(present = next)

    companion object {
        const val DEFAULT_LIMIT = 100
    }
}
