package leaf.pdf

/** The contents list after a change, and where the changed item now is (so the screen can keep it chosen). */
class OutlineChange(val items: List<OutlineItem>, val path: List<Int>?)

/**
 * Changes to a contents list (bookmarks) that Leaf offers. A path is the position of an item: [2, 0] is the first sub-item of the third top item.
 * Every function returns null when the change cannot be made (nothing there, already first, no item to nest under), and never changes its input.
 */
object OutlineEdit {
    fun find(items: List<OutlineItem>, path: List<Int>): OutlineItem? {
        var list = items; var found: OutlineItem? = null
        for (i in path) { found = list.getOrNull(i) ?: return null; list = found.children }
        return found
    }

    /** Rebuilds the list with the sibling list at [parent] replaced by [change] of it; null if [parent] does not exist. */
    private fun withSiblings(items: List<OutlineItem>, parent: List<Int>, change: (List<OutlineItem>) -> List<OutlineItem>?): List<OutlineItem>? {
        if (parent.isEmpty()) return change(items)
        val i = parent[0]; val at = items.getOrNull(i) ?: return null
        val kids = withSiblings(at.children, parent.drop(1), change) ?: return null
        return items.toMutableList().also { it[i] = OutlineItem(at.title, at.pageIndex, kids) }
    }

    fun rename(items: List<OutlineItem>, path: List<Int>, title: String): OutlineChange? {
        if (path.isEmpty()) return null
        val out = withSiblings(items, path.dropLast(1)) { sibs ->
            val at = sibs.getOrNull(path.last()) ?: return@withSiblings null
            sibs.toMutableList().also { it[path.last()] = OutlineItem(title, at.pageIndex, at.children) }
        } ?: return null
        return OutlineChange(out, path)
    }

    /** Sends the item to another page. */
    fun retarget(items: List<OutlineItem>, path: List<Int>, page: Int): OutlineChange? {
        if (path.isEmpty()) return null
        val out = withSiblings(items, path.dropLast(1)) { sibs ->
            val at = sibs.getOrNull(path.last()) ?: return@withSiblings null
            sibs.toMutableList().also { it[path.last()] = OutlineItem(at.title, page, at.children) }
        } ?: return null
        return OutlineChange(out, path)
    }

    /** Removes the item and everything under it. The chosen place moves to the item that took its position, or the one before it. */
    fun delete(items: List<OutlineItem>, path: List<Int>): OutlineChange? {
        if (path.isEmpty()) return null
        val parent = path.dropLast(1); val n = path.last()
        var left = 0
        val out = withSiblings(items, parent) { sibs ->
            if (n !in sibs.indices) return@withSiblings null
            left = sibs.size - 1
            sibs.toMutableList().also { it.removeAt(n) }
        } ?: return null
        val next = if (left == 0) parent.takeIf { it.isNotEmpty() } else parent + minOf(n, left - 1)
        return OutlineChange(out, next)
    }

    /** Moves the item up ([delta] -1) or down (1) among its neighbours. */
    fun move(items: List<OutlineItem>, path: List<Int>, delta: Int): OutlineChange? {
        if (path.isEmpty()) return null
        val parent = path.dropLast(1); val n = path.last(); val to = n + delta
        val out = withSiblings(items, parent) { sibs ->
            if (n !in sibs.indices || to !in sibs.indices) return@withSiblings null
            sibs.toMutableList().also { val x = it.removeAt(n); it.add(to, x) }
        } ?: return null
        return OutlineChange(out, parent + to)
    }

    /** Makes the item a sub-item of the one just above it (added last). Null for the first item of a list. */
    fun indent(items: List<OutlineItem>, path: List<Int>): OutlineChange? {
        if (path.isEmpty() || path.last() == 0) return null
        val parent = path.dropLast(1); val n = path.last()
        var newIndex = 0
        val out = withSiblings(items, parent) { sibs ->
            val item = sibs.getOrNull(n) ?: return@withSiblings null
            val prev = sibs[n - 1]
            newIndex = prev.children.size
            sibs.toMutableList().also {
                it[n - 1] = OutlineItem(prev.title, prev.pageIndex, prev.children + item)
                it.removeAt(n)
            }
        } ?: return null
        return OutlineChange(out, parent + (n - 1) + newIndex)
    }

    /** Takes the item out of its parent and puts it just after the parent. Null for a top item. Items below it stay with the parent. */
    fun outdent(items: List<OutlineItem>, path: List<Int>): OutlineChange? {
        if (path.size < 2) return null
        val parent = path.dropLast(1); val grand = parent.dropLast(1); val n = path.last(); val pn = parent.last()
        val out = withSiblings(items, grand) { sibs ->
            val p = sibs.getOrNull(pn) ?: return@withSiblings null
            val item = p.children.getOrNull(n) ?: return@withSiblings null
            sibs.toMutableList().also {
                it[pn] = OutlineItem(p.title, p.pageIndex, p.children.toMutableList().also { c -> c.removeAt(n) })
                it.add(pn + 1, item)
            }
        } ?: return null
        return OutlineChange(out, grand + (pn + 1))
    }

    /** Adds a bookmark to [page] just after the chosen item (same level), or last in the list when nothing is chosen. */
    fun add(items: List<OutlineItem>, after: List<Int>?, title: String, page: Int): OutlineChange {
        val fresh = OutlineItem(title, page, emptyList())
        if (after == null || find(items, after) == null) return OutlineChange(items + fresh, listOf(items.size))
        val parent = after.dropLast(1); val at = after.last() + 1
        val out = withSiblings(items, parent) { sibs -> sibs.toMutableList().also { it.add(at, fresh) } }!!
        return OutlineChange(out, parent + at)
    }

    /** How many items there are in all, sub-items included. */
    fun count(items: List<OutlineItem>): Int = items.sumOf { 1 + count(it.children) }
}
