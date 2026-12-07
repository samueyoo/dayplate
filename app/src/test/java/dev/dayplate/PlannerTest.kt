package dev.dayplate

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class PlannerTest {
    private val rice =
        Food(
            id = "rice",
            facts = Facts("Brown rice", "1 cup", mapOf(1008 to 200.0), listOf(Portion("cup", 1.0))),
            tags = setOf("Primary carb"),
            stock = true,
        )
    private val meal =
        Template(
            name = "Rice side",
            rules = listOf(Rule("Primary carb", "cup", 0.0, true, 2.0, 0.25)),
        )

    private fun checkGoal(n: Double) = mapOf(1008 to Goal(n, true, under = 0.0, over = 0.0))

    @Test
    fun modesUseDifferentDayTotals() {
        val earlier =
            Entry(
                foodId = "a",
                name = "Earlier",
                amount = 1.0,
                unit = "serving",
                values = mapOf(1008 to 450.0),
            )
        val repeat =
            generate(meal, listOf(rice), checkGoal(600.0), listOf(earlier), true).proposals.single()
        val finish =
            generate(meal, listOf(rice), checkGoal(600.0), listOf(earlier), false)
                .proposals
                .single()
        assertTrue(repeat.fits && finish.fits)
        assertEquals(1.0, repeat.parts.single().amount, 0.0)
        assertEquals(.75, finish.parts.single().amount, 0.0)
    }

    @Test
    fun unknownIntakeCannotVerifyAResult() {
        val partial =
            Entry(foodId = "b", name = "Unknown", amount = 1.0, unit = "item", values = emptyMap())
        val p =
            generate(meal, listOf(rice), checkGoal(200.0), listOf(partial), false)
                .proposals
                .single()
        assertFalse(p.fits)
        assertNull(p.checks.single().total)
    }

    @Test
    fun missingMeasurementAndDoubleUseAreRejected() {
        assertTrue(
            generate(
                    meal,
                    listOf(rice.copy(facts = rice.facts.copy(portions = weightPortions))),
                    checkGoal(200.0),
                    emptyList(),
                    false,
                )
                .proposals
                .isEmpty()
        )
        assertTrue(
            generate(
                    meal.copy(rules = meal.rules + meal.rules),
                    listOf(rice),
                    checkGoal(200.0),
                    emptyList(),
                    false,
                )
                .proposals
                .isEmpty()
        )
        assertTrue(
            generate(meal, listOf(rice.copy(stock = false)), checkGoal(200.0), emptyList(), false)
                .proposals
                .isEmpty()
        )
    }

    @Test
    fun conversionDoesNotConfuseWeightWithVolume() {
        assertFalse(portionsWithConversions(weightPortions).any { it.label == "cup" })
        val obj =
            codec
                .parseToJsonElement(
                    """{"fdcId":123,"description":"Flour","foodNutrients":[{"nutrient":{"id":2047},"amount":330}],"foodPortions":[{"amount":2,"gramWeight":250,"measureUnit":{"name":"cup"}}]}"""
                )
                .jsonObject
        val f = parseUsda(obj)
        assertEquals(330.0, f.facts.values.getValue(1008), 0.0)
        assertEquals(1.25, f.facts.portions.first { it.label == "cup" }.factor, 0.0)
        assertEquals(1.25 / 16, f.facts.portions.first { it.label == "tbsp" }.factor, 0.0)
        assertTrue(match("Flour, wheat, all-purpose", "general purpose flour"))
    }

    @Test
    fun alreadyExceededCeilingIsShown() {
        val c = assess(1093, Goal(2000.0, true, type = "Maximum", over = 0.0), 2400.0)
        assertEquals(400.0, c.violation, 0.0)
    }
}
