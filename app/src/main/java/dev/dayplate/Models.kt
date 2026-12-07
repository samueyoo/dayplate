package dev.dayplate

import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import kotlin.math.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val codec = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun uid() = UUID.randomUUID().toString()

fun fmt(x: Double) =
    java.text.DecimalFormat("0.##", java.text.DecimalFormatSymbols(Locale.US)).format(x)

data class Nutrient(val id: Int, val name: String, val unit: String)

val nutrients =
    listOf(
        Nutrient(1008, "Energy", "kcal"),
        Nutrient(1003, "Protein", "g"),
        Nutrient(1005, "Carbohydrate", "g"),
        Nutrient(1004, "Fat", "g"),
        Nutrient(1079, "Fiber", "g"),
        Nutrient(2000, "Total sugars", "g"),
        Nutrient(1093, "Sodium", "mg"),
        Nutrient(1258, "Saturated fat", "g"),
        Nutrient(1257, "Trans fat", "g"),
        Nutrient(1253, "Cholesterol", "mg"),
        Nutrient(1235, "Added sugars", "g"),
        Nutrient(1106, "Vitamin A (RAE)", "µg"),
        Nutrient(1162, "Vitamin C", "mg"),
        Nutrient(1114, "Vitamin D", "µg"),
        Nutrient(1109, "Vitamin E", "mg"),
        Nutrient(1185, "Vitamin K", "µg"),
        Nutrient(1165, "Thiamin (B1)", "mg"),
        Nutrient(1166, "Riboflavin (B2)", "mg"),
        Nutrient(1167, "Niacin (B3)", "mg"),
        Nutrient(1170, "Pantothenic acid", "mg"),
        Nutrient(1175, "Vitamin B6", "mg"),
        Nutrient(1176, "Biotin", "µg"),
        Nutrient(1177, "Folate, total", "µg"),
        Nutrient(1178, "Vitamin B12", "µg"),
        Nutrient(1087, "Calcium", "mg"),
        Nutrient(1089, "Iron", "mg"),
        Nutrient(1090, "Magnesium", "mg"),
        Nutrient(1091, "Phosphorus", "mg"),
        Nutrient(1092, "Potassium", "mg"),
        Nutrient(1095, "Zinc", "mg"),
        Nutrient(1098, "Copper", "mg"),
        Nutrient(1101, "Manganese", "mg"),
        Nutrient(1103, "Selenium", "µg"),
        Nutrient(1100, "Iodine", "µg"),
        Nutrient(1180, "Choline", "mg"),
    )
val foodTags =
    listOf(
        "Primary protein",
        "Primary carb",
        "Side vegetable",
        "Fruit",
        "Cooking fat",
        "Sauce",
        "Seasoning",
        "Dairy",
    )

@Serializable data class Portion(val label: String, val factor: Double)

val massUnits = mapOf("g" to 1.0, "oz" to 28.349523125, "lb" to 453.59237)
val weightPortions = massUnits.map { Portion(it.key, it.value / 100) }

@Serializable
data class Facts(
    val name: String = "",
    val basis: String = "100 g",
    val values: Map<Int, Double> = emptyMap(),
    val portions: List<Portion> = weightPortions,
)

@Serializable
data class Part(val foodId: String, val amount: Double, val unit: String, val factor: Double)

@Serializable
data class Food(
    val id: String = uid(),
    val facts: Facts = Facts(),
    val original: Facts = facts,
    val source: String = "Personal entry",
    val retrieved: Long = System.currentTimeMillis(),
    val editedAt: Long? = null,
    val preferred: String = facts.portions.first().label,
    val tags: Set<String> = emptySet(),
    val stock: Boolean = false,
    val location: String = "Pantry",
    val parts: List<Part> = emptyList(),
    val servings: Double = 1.0,
    val notes: String = "",
    val rawSource: String = "",
) {
    val changes: List<String>
        get() = buildList {
            if (original.name != facts.name) add("Name")
            if (original.basis != facts.basis) add("Nutrition basis")
            if (original.portions != facts.portions) add("Measurements")
            nutrients
                .filter { original.values[it.id] != facts.values[it.id] }
                .forEach { add(it.name) }
        }
}

@Serializable
data class Entry(
    val id: String = uid(),
    val foodId: String,
    val name: String,
    val day: String = LocalDate.now().toString(),
    val time: Long = System.currentTimeMillis(),
    val amount: Double,
    val unit: String,
    val values: Map<Int, Double>,
)

@Serializable
data class Goal(
    val target: Double = 0.0,
    val enabled: Boolean = false,
    val use: Boolean = true,
    val type: String = "Target",
    val under: Double = 5.0,
    val over: Double = 5.0,
    val priority: Int = 1,
)

@Serializable
data class Rule(
    val tag: String = "Primary protein",
    val unit: String = "oz",
    val min: Double = 1.0,
    val strict: Boolean = false,
    val max: Double? = null,
    val step: Double = 1.0,
    val combine: Boolean = false,
    val allowed: Set<String> = emptySet(),
)

@Serializable
data class Template(
    val id: String = uid(),
    val name: String,
    val rules: List<Rule>,
    val notes: String = "",
)

val plate =
    Template(
        "plate",
        "Protein plate",
        listOf(
            Rule(min = 10.0, max = 14.0),
            Rule("Primary carb", "cup", 1.0, max = 2.0, step = 0.25),
            Rule("Side vegetable", "oz", 0.0, true, 8.0, 1.0),
        ),
        "Cook the protein and vegetables as appropriate. Serve with the prepared carb.",
    )

@Serializable
data class WeighIn(
    val id: String = uid(),
    val time: Long,
    val weight: Double,
    val unit: String,
    val notes: String = "",
) {
    fun asUnit(target: String): Double =
        if (unit == target) weight
        else if (target == "kg") weight * 0.45359237 else weight / 0.45359237
}

fun normalized(s: String) =
    s.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace("general purpose", "all purpose")

fun match(name: String, q: String): Boolean =
    normalized(q).split(" ").all { normalized(name).contains(it) }

fun sumKnown(items: List<Map<Int, Double>>): Map<Int, Double> =
    nutrients
        .mapNotNull { n ->
            if (items.all { n.id in it }) n.id to items.sumOf { it.getValue(n.id) } else null
        }
        .toMap()

fun scaled(values: Map<Int, Double>, factor: Double) = values.mapValues { it.value * factor }

fun recipeFacts(
    name: String,
    parts: List<Part>,
    foods: Map<String, Food>,
    servings: Double,
    batch: Double? = null,
): Facts {
    val values =
        sumKnown(
            parts.map {
                scaled(foods.getValue(it.foodId).facts.values, it.amount * it.factor / servings)
            }
        )
    return Facts(
        name,
        "1 serving",
        values,
        buildList {
            add(Portion("serving", 1.0))
            if (batch != null && batch > 0)
                massUnits.forEach { (unit, g) -> add(Portion(unit, g * servings / batch)) }
        },
    )
}

fun resolveRecipes(stored: List<Food>): List<Food> {
    val index = stored.associateBy { it.id }
    return stored.map { f ->
        if (f.parts.isEmpty() || f.parts.any { it.foodId !in index }) f
        else {
            val batch = f.facts.portions.find { it.label == "g" }?.let { f.servings / it.factor }
            val parts =
                f.parts.map { p ->
                    p.copy(
                        factor =
                            index
                                .getValue(p.foodId)
                                .facts
                                .portions
                                .find { it.label == p.unit }
                                ?.factor ?: p.factor
                    )
                }
            f.copy(
                parts = parts,
                facts = recipeFacts(f.facts.name, parts, index, f.servings, batch),
            )
        }
    }
}
