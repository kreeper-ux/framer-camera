package app.rakurs.editor

/** Отмена и повтор. current меняется на лету, commit фиксирует шаг. */
class History(start: Edit) {
    private val steps = mutableListOf(start)
    private var index = 0

    val committed get() = steps[index]
    val canUndo get() = index > 0
    val canRedo get() = index < steps.lastIndex

    fun commit(e: Edit) {
        if (e == committed) return
        while (steps.lastIndex > index) steps.removeAt(steps.lastIndex)
        steps += e
        index++
    }

    fun undo(): Edit {
        if (canUndo) index--
        return committed
    }

    fun redo(): Edit {
        if (canRedo) index++
        return committed
    }
}
