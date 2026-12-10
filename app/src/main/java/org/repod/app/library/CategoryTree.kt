package org.repod.app.library

/** Helpers for nested categories, e.g. Audiobooks › Detectives. Unknown parents count as top level. */
fun List<Category>.childrenOf(parentId: String?): List<Category> {
    val ids = mapTo(HashSet()) { it.id }
    return filter { (it.parentId?.takeIf(ids::contains)) == parentId }.sortedWith(compareBy(NaturalOrder) { it.name })
}

/** The category itself and everything nested below it. */
fun List<Category>.subtree(id: String): Set<String> {
    val result = linkedSetOf(id)
    var frontier = listOf(id)
    while (frontier.isNotEmpty()) {
        frontier = filter { it.parentId in frontier && it.id !in result }.map { it.id }
        result += frontier
    }
    return result
}

/** From the top-level ancestor down to [id]. */
fun List<Category>.pathTo(id: String): List<Category> {
    val byId = associateBy { it.id }
    val path = ArrayList<Category>()
    var current = byId[id]
    while (current != null && path.none { it.id == current!!.id }) {
        path.add(0, current)
        current = current.parentId?.let(byId::get)
    }
    return path
}

/** Depth-first order with nesting depth, for indented lists. */
fun List<Category>.flattened(): List<Pair<Category, Int>> {
    val result = ArrayList<Pair<Category, Int>>()
    fun visit(parentId: String?, depth: Int) {
        childrenOf(parentId).forEach { result += it to depth; if (depth < 16) visit(it.id, depth + 1) }
    }
    visit(null, 0)
    return result
}

/** "Audiobooks › Detectives" for one category. */
fun List<Category>.label(id: String): String = pathTo(id).joinToString(" › ") { it.name }

/**
 * The most specific of the [assigned] categories: a parent that is assigned together with one of its
 * sub-categories is left out, so an item shows up once, at its deepest place (Audiobooks › Detectives, not both).
 */
fun List<Category>.deepest(assigned: Set<String>): Set<String> {
    val known = assigned.filterTo(LinkedHashSet()) { id -> any { it.id == id } }
    return known.filterTo(LinkedHashSet()) { id -> (subtree(id) - id).none(known::contains) }
}

/** Every category above [id], nearest first. */
fun List<Category>.ancestorsOf(id: String): List<String> = pathTo(id).dropLast(1).map { it.id }.reversed()
