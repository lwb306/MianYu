package cn.mianyu.asmr.data

import java.util.Locale

/**
 * Snapshot at refresh / rotation so that pressing the heart doesn't move a card under a finger.
 * A position in the catalog is the unit of the score. Limit the boost so that distant
 * results don't reorder the leading page, even if many favorites have the same tags.
 */
class Recommendations(favorites: List<Work>, history: List<Listening>, private val unlocked: Boolean) {
    private fun Work.topics(): Set<String> = (tags + categories.map { it.title }).asSequence()
        .map { it.trim().lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() && it !in setOf("asmr","audio","all ages","all-ages","全年龄","r18","nsfw","sfw") }
        .toSet()

    private val likes = favorites.asSequence().filter { it.allowed(unlocked) }.take(60).toList()
    private val saved = likes.map { it.id }.toSet()
    private val weights = likes.flatMap { it.topics() }.groupingBy { it }.eachCount()
    private val recent = history.asSequence().map { it.work }.filter { it.allowed(unlocked) }
        .take(12).map { it.id }.toSet()

    fun rank(works: List<Work>): List<Work> {
        val visible = works.filter { it.allowed(unlocked) }
        if (likes.isEmpty() && recent.isEmpty()) return visible
        return visible.mapIndexed { index, work ->
            val score = when (work.id) {
                in recent -> index + 14
                in saved -> index + 5
                else -> {
                    val matches = if (weights.isEmpty()) 0 else work.topics().sumOf { (weights[it] ?: 0).coerceAtMost(2) }
                    index - matches.coerceAtMost(3) * 4
                }
            }
            work to score
        }.sortedBy { it.second }.map { it.first }
    }
}
