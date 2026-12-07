package dev.dayplate

import kotlin.math.*
import kotlin.random.Random

data class Assessment(
    val id: Int,
    val total: Double?,
    val low: Double,
    val high: Double,
    val violation: Double,
)

data class Proposal(val groups: List<List<Part>>, val checks: List<Assessment>, val score: Double) {
    val parts
        get() = groups.flatten()

    val fits
        get() = checks.all { it.total != null && it.violation < 0.000001 }
}

data class PlanResult(val proposals: List<Proposal>, val reason: String = "")

fun assess(id: Int, goal: Goal, total: Double?): Assessment {
    val low = if (goal.type == "Maximum") 0.0 else goal.target * (1 - goal.under / 100)
    val high =
        if (goal.type == "Minimum") Double.POSITIVE_INFINITY
        else goal.target * (1 + goal.over / 100)
    val miss =
        if (total == null) Double.POSITIVE_INFINITY else maxOf(low - total, total - high, 0.0)
    return Assessment(id, total, low, high, miss)
}

private val volume = mapOf("cup" to 1.0, "tbsp" to 1.0 / 16, "tsp" to 1.0 / 48)

fun portionsWithConversions(items: List<Portion>): List<Portion> {
    val result = items.toMutableList()
    val base = items.firstOrNull { it.label in volume }
    if (base != null)
        volume.forEach { (unit, cups) ->
            if (result.none { it.label == unit })
                result += Portion(unit, base.factor * cups / volume.getValue(base.label))
        }
    return result
}

fun generate(
    template: Template,
    foods: List<Food>,
    goals: Map<Int, Goal>,
    logged: List<Entry>,
    repeatThree: Boolean,
    locks: Map<Int, List<Part>> = emptyMap(),
    seed: Int = 0,
): PlanResult {
    val active = goals.filterValues { it.enabled && it.use && it.target > 0 }
    if (active.isEmpty())
        return PlanResult(emptyList(), "Choose at least one nutrient goal for this meal.")
    if (template.rules.isEmpty())
        return PlanResult(emptyList(), "Add an ingredient requirement to the template.")
    val rng = Random(seed)
    val index = foods.filter { it.stock && it.parts.isEmpty() }.associateBy { it.id }
    val choices =
        template.rules.mapIndexed { ri, r ->
            val eligible =
                index.values
                    .filter { r.tag in it.tags && (r.allowed.isEmpty() || it.id in r.allowed) }
                    .mapNotNull { f ->
                        f.facts.portions.find { it.label == r.unit }?.let { f to it }
                    }
            if (eligible.isEmpty())
                return PlanResult(
                    emptyList(),
                    "Stock an ingredient tagged “" + r.tag + "” with a " + r.unit + " measurement.",
                )
            val start =
                if (r.strict) floor(r.min / r.step + 1e-9).toInt() + 1
                else max(1, ceil(r.min / r.step - 1e-9).toInt())
            val end =
                floor((r.max ?: (max(r.min * 2, start * r.step) + 4 * r.step)) / r.step + 1e-9)
                    .toInt()
            if (end < start)
                return PlanResult(
                    emptyList(),
                    "No practical increment fits the " + r.tag + " range.",
                )
            val steps =
                (if (end.toLong() - start <= 30) (start..end).toList()
                else (0..30).map { start + ((end.toLong() - start) * it / 30).toInt() })
            val singles =
                eligible.flatMap { (f, u) ->
                    steps.map { listOf(Part(f.id, it * r.step, r.unit, u.factor)) }
                }
            val options = singles.toMutableList()
            if (r.combine && eligible.size > 1) {
                // Sample pairs to bound work in large imported pantries.
                val pool = eligible.shuffled(rng).take(12)
                for (a in pool.indices) for (b in a + 1 until pool.size) for (n in
                    steps.filter { it >= 2 }) {
                    for (k in listOf(1, n / 2, n - 1).distinct()) options +=
                        listOf(
                            Part(pool[a].first.id, k * r.step, r.unit, pool[a].second.factor),
                            Part(pool[b].first.id, (n - k) * r.step, r.unit, pool[b].second.factor),
                        )
                }
            }
            locks[ri]?.let { fixed ->
                if (fixed in options) listOf(fixed)
                else
                    return PlanResult(
                        emptyList(),
                        "A locked ingredient or portion is no longer eligible.",
                    )
            } ?: options
        }
    val baseline = sumKnown(if (repeatThree) emptyList() else logged.map { it.values })
    val best = mutableMapOf<String, Proposal>()
    fun consider(groups: List<List<Part>>) {
        val parts = groups.flatten()
        if (parts.distinctBy { it.foodId }.size != parts.size) return
        val key = parts.joinToString("|") { it.foodId }
        val p = ratePortions(groups, index, active, baseline, repeatThree)
        val score = p.score
        val old = best[key]
        if (old == null || (p.fits && !old.fits) || (p.fits == old.fits && score < old.score))
            best[key] = p
    }
    val count = choices.fold(1L) { a, b -> min(8001L, a * b.size) }
    if (count <= 8000) {
        fun walk(i: Int, current: List<List<Part>>) {
            if (i == choices.size) consider(current)
            else choices[i].forEach { walk(i + 1, current + listOf(it)) }
        }
        walk(0, emptyList())
    } else repeat(8000) { consider(choices.map { it.random(rng) }) }
    return PlanResult(
        best.values
            .sortedWith(compareByDescending<Proposal> { it.fits }.thenBy { it.score })
            .take(3),
        if (best.isEmpty())
            "No combination found using distinct ingredients for these requirements."
        else "",
    )
}

private fun ratePortions(
    groups: List<List<Part>>,
    index: Map<String, Food>,
    active: Map<Int, Goal>,
    baseline: Map<Int, Double>,
    repeatThree: Boolean,
): Proposal {
    val parts = groups.flatten()
    val checks =
        active.map { (id, g) ->
            var total = baseline[id]
            for (p in parts) {
                val value = index.getValue(p.foodId).facts.values[id]
                if (total == null || value == null) {
                    total = null
                    break
                }
                total += value * p.amount * p.factor * (if (repeatThree) 3.0 else 1.0)
            }
            assess(id, g, total)
        }
    val score =
        checks.sumOf { c ->
            val g = active.getValue(c.id)
            if (c.total == null) 1e7
            else
                g.priority *
                    (1000 * c.violation / g.target +
                        if (g.type == "Target") abs(c.total - g.target) / g.target else 0.0)
        }
    return Proposal(groups, checks, score)
}

fun fitRecipe(
    recipe: Food,
    foods: List<Food>,
    goals: Map<Int, Goal>,
    logged: List<Entry>,
    triple: Boolean,
    locks: Map<Int, List<Part>>,
): PlanResult {
    val index = foods.associateBy(Food::id)
    val missing = recipe.parts.firstOrNull { index[it.foodId]?.stock != true }
    if (missing != null)
        return PlanResult(
            emptyList(),
            "Mark " +
                (index[missing.foodId]?.facts?.name ?: "the missing ingredient") +
                " in stock first.",
        )
    val active = goals.filterValues { it.enabled && it.use && it.target > 0 }
    if (active.isEmpty())
        return PlanResult(emptyList(), "Choose at least one nutrient goal for this meal.")
    val baseline = sumKnown(if (triple) emptyList() else logged.map { it.values })
    val options =
        (2..6).mapNotNull { quarters ->
            val groups =
                recipe.parts.map { p ->
                    listOf(p.copy(amount = p.amount / recipe.servings * quarters / 4))
                }
            if (locks.any { (i, parts) -> groups.getOrNull(i) != parts }) null
            else ratePortions(groups, index, active, baseline, triple)
        }
    return PlanResult(
        options.sortedWith(compareByDescending<Proposal> { it.fits }.thenBy { it.score }).take(3)
    )
}
