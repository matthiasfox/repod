package org.repod.app.library

import java.text.Collator

/** Sorts titles the way people read them: "2" before "10", "023" before "024" before "049", letters by the device locale. */
object NaturalOrder : Comparator<String> {
    private val chunks = Regex("\\d+|\\D+")
    private val collator: Collator get() = Collator.getInstance().apply { strength = Collator.SECONDARY }

    override fun compare(a: String, b: String): Int {
        val left = chunks.findAll(a.trim()).map { it.value }.toList()
        val right = chunks.findAll(b.trim()).map { it.value }.toList()
        val text = collator
        for (index in 0 until minOf(left.size, right.size)) {
            val x = left[index]
            val y = right[index]
            val result = if (x[0].isDigit() && y[0].isDigit()) {
                val xs = x.trimStart('0')
                val ys = y.trimStart('0')
                if (xs.length != ys.length) xs.length - ys.length else xs.compareTo(ys).takeIf { it != 0 } ?: (x.length - y.length)
            } else text.compare(x, y)
            if (result != 0) return result
        }
        return left.size - right.size
    }
}
