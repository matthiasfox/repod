package org.repod.app.library

/**
 * Order of the albums inside a category. By date means the release date Spotify gives for albums; entries
 * without a date (own albums, Spotify playlists) follow by name. Category tiles always stay by name.
 */
enum class CategorySort(val key: String) {
    NAME("name"), DATE_OLDEST("oldest"), DATE_NEWEST("newest");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: NAME
    }
}

/**
 * Sorts [items] for [sort]. Dates are ISO prefixes as Spotify reports them ("2019", "2019-03" or "2019-03-08"),
 * so they compare as text; equal dates and undated items fall back to the natural title order.
 */
fun <T> List<T>.sortedFor(sort: CategorySort, title: (T) -> String?, date: (T) -> String?): List<T> {
    val byTitle = compareBy<T> { title(it) == null }.thenBy(NaturalOrder) { title(it).orEmpty() }
    return when (sort) {
        CategorySort.NAME -> sortedWith(byTitle)
        CategorySort.DATE_OLDEST -> sortedWith(compareBy<T> { date(it) == null }.thenBy { date(it).orEmpty() }.then(byTitle))
        CategorySort.DATE_NEWEST -> sortedWith(compareBy<T> { date(it) == null }.thenByDescending { date(it).orEmpty() }.then(byTitle))
    }
}
