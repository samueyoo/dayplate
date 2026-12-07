package dev.dayplate

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*

@Composable
fun Meals(j: Journal, day: String) {
    val foods by j.foods.collectAsState()
    val templates by j.templates.collectAsState()
    val meals = foods.filter { it.parts.isNotEmpty() }
    var recipeToFit by remember { mutableStateOf<Food?>(null) }
    var template by remember { mutableStateOf<Template?>(null) }
    var generate by remember { mutableStateOf<Template?>(null) }
    var edit by remember { mutableStateOf<Food?>(null) }
    var log by remember { mutableStateOf<Food?>(null) }
    Page("Meals", "Meal builder") {
        Section("Meal templates")
        templates.forEach { t ->
            CardBox {
                Section(t.name)
                Note(t.rules.joinToString("  ·  ") { it.tag })
                Row {
                    Action("Generate", { generate = t })
                    Link("Edit template") { template = t }
                }
            }
        }
        Link("New template") { template = Template(name = "", rules = listOf(Rule())) }
        Section("Saved meals")
        Action("Create a meal", { edit = Food() })
        if (meals.isEmpty())
            Note("Save a generated meal or combine ingredients into your own recipe.")
        meals.forEach { m ->
            CardBox {
                Section(m.facts.name)
                Note(m.parts.size.toString() + " ingredients · " + fmt(m.servings) + " servings")
                Row {
                    Link("Log meal") { log = m }
                    Link("Edit recipe") { edit = m }
                    Link("Fit to goals") { recipeToFit = m }
                }
            }
        }
    }
    template?.let { TemplateEditor(j, it, foods) { template = null } }
    generate?.let {
        Builder(j, it, day, { generate = null }) { parts ->
            val t = it
            val input = foods.associateBy(Food::id)
            val facts = recipeFacts(t.name, parts, input, 1.0)
            edit = Food(facts = facts, parts = parts, notes = t.notes, source = "Saved recipe")
            generate = null
        }
    }
    recipeToFit?.let { recipe ->
        val t = Template(name = recipe.facts.name, rules = emptyList(), notes = recipe.notes)
        Builder(j, t, day, { recipeToFit = null }, recipe) { parts ->
            val f = recipeFacts(t.name, parts, foods.associateBy(Food::id), 1.0)
            edit = Food(facts = f, parts = parts, notes = t.notes, source = "Saved recipe")
            recipeToFit = null
        }
    }
    edit?.let { RecipeEditor(j, it, foods) { edit = null } }
    log?.let { FoodEditor(j, it, day) { log = null } }
}

@Composable
fun TemplateEditor(j: Journal, start: Template, foods: List<Food>, close: () -> Unit) {
    var name by remember { mutableStateOf(start.name) }
    var rows by remember { mutableStateOf(start.rules) }
    var notes by remember { mutableStateOf(start.notes) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Sheet("Meal template", close) {
        Field("Template name", name, { name = it })
        rows.forEachIndexed { i, r ->
            key(i, rows.size) {
                fun set(v: Rule) {
                    rows = rows.toMutableList().also { it[i] = v }
                }
                CardBox {
                    Section("Requirement " + (i + 1))
                    Pick("Tag", r.tag, (foodTags + foods.flatMap { it.tags } + r.tag).distinct()) {
                        set(r.copy(tag = it))
                    }
                    Field("Tag name", r.tag, { set(r.copy(tag = it)) })
                    Pick(
                        "Measure",
                        r.unit,
                        (listOf("oz", "g", "lb", "cup", "tbsp", "tsp", "serving") +
                                foods.flatMap { it.facts.portions.map(Portion::label) } +
                                r.unit)
                            .distinct(),
                    ) {
                        set(r.copy(unit = it))
                    }
                    Pick(
                        "Minimum rule",
                        if (r.strict) "Greater than" else "At least",
                        listOf("At least", "Greater than"),
                    ) {
                        set(r.copy(strict = it == "Greater than"))
                    }
                    Numeric("Minimum", r.min) { set(r.copy(min = it ?: -1.0)) }
                    Numeric("Maximum (optional)", r.max) { set(r.copy(max = it)) }
                    Numeric("Portion increment", r.step) { set(r.copy(step = it ?: 0.0)) }
                    Toggle("Allow two ingredients to share this requirement", r.combine) {
                        set(r.copy(combine = it))
                    }
                    var restrict by remember { mutableStateOf(r.allowed.isNotEmpty()) }
                    Link(
                        if (restrict) "Hide ingredient filter" else "Limit to specific ingredients"
                    ) {
                        restrict = !restrict
                    }
                    if (restrict) {
                        Note("An empty selection allows every matching ingredient.")
                        foods
                            .filter { r.tag in it.tags && it.parts.isEmpty() }
                            .forEach { f ->
                                Toggle(f.facts.name, f.id in r.allowed) {
                                    set(
                                        r.copy(
                                            allowed = if (it) r.allowed + f.id else r.allowed - f.id
                                        )
                                    )
                                }
                            }
                    }
                    Link("Remove requirement") { rows = rows.filterIndexed { n, _ -> n != i } }
                }
            }
        }
        Link("Add requirement") { rows = rows + Rule() }
        Memo("Preparation notes", notes, { notes = it })
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        Action(
            "Save template",
            {
                if (
                    name.isBlank() ||
                        rows.isEmpty() ||
                        rows.any { r ->
                            r.tag.isBlank() ||
                                r.min < 0 ||
                                !r.min.isFinite() ||
                                r.step <= 0 ||
                                !r.step.isFinite() ||
                                (r.max != null &&
                                    (!r.max.isFinite() ||
                                        r.max < r.min ||
                                        r.max <= 0 ||
                                        (r.strict && r.max == r.min)))
                        }
                )
                    error =
                        "Set a name, valid bounds, and a positive increment for each requirement."
                else
                    scope.launch {
                        j.saveTemplate(
                            start.copy(
                                name = name.trim(),
                                rules = rows.map { it.copy(tag = it.tag.trim()) },
                                notes = notes,
                            )
                        )
                        close()
                    }
            },
        )
    }
}

@Composable
fun Numeric(label: String, value: Double?, change: (Double?) -> Unit) {
    var s by remember { mutableStateOf(value?.let(::fmt).orEmpty()) }
    Field(
        label,
        s,
        {
            s = it
            change(if (it.isBlank()) null else (it.toDoubleOrNull() ?: Double.NaN))
        },
        true,
    )
}

@Composable
fun Builder(
    j: Journal,
    t: Template,
    day: String,
    close: () -> Unit,
    recipe: Food? = null,
    save: (List<Part>) -> Unit,
) {
    val foods by j.foods.collectAsState()
    val goals by j.goals.collectAsState()
    val logs by j.entries.collectAsState()
    val index = foods.associateBy(Food::id)
    val scope = rememberCoroutineScope()
    var config by remember(goals) { mutableStateOf(goals) }
    var mode by remember { mutableStateOf("Finish today") }
    var result by remember { mutableStateOf<PlanResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var seed by remember { mutableIntStateOf(0) }
    var editGoals by remember { mutableStateOf(false) }
    var locks by remember { mutableStateOf(emptyMap<Int, List<Part>>()) }
    var goalOpen by remember { mutableStateOf(false) }
    Sheet("Build a meal", close) {
        Section(t.name)
        if (recipe != null)
            Note("Scale a serving in quarter portions while keeping the recipe proportions.")
        t.rules.forEach { r ->
            Note(
                r.tag +
                    " · " +
                    (if (r.strict) "> " else "≥ ") +
                    fmt(r.min) +
                    " " +
                    r.unit +
                    (r.max?.let { " · max " + fmt(it) } ?: "")
            )
        }
        Pick("Scenario", mode, listOf("Finish today", "Repeat three times")) {
            mode = it
            result = null
        }
        Note(
            if (mode == "Finish today") "Use the diary for " + day + " plus one serving."
            else "Compare three servings against your full daily goals."
        )
        Link("Daily goal settings") { editGoals = true }
        Link(if (goalOpen) "Hide nutrient tolerances" else "Select nutrients & tolerances") {
            goalOpen = !goalOpen
        }
        if (goalOpen)
            config
                .filterValues { it.enabled }
                .forEach { (id, g) ->
                    key(id) {
                        fun set(v: Goal) {
                            config = config + (id to v)
                            result = null
                        }
                        val n = nutrients.first { it.id == id }
                        CardBox {
                            Toggle(n.name + " · " + fmt(g.target) + " " + n.unit, g.use) {
                                set(g.copy(use = it))
                            }
                            if (g.use) {
                                Pick("Type", g.type, listOf("Target", "Minimum", "Maximum")) {
                                    set(g.copy(type = it))
                                }
                                if (g.type != "Maximum")
                                    Numeric("Allowed under (%)", g.under) {
                                        set(g.copy(under = it ?: 0.0))
                                    }
                                if (g.type != "Minimum")
                                    Numeric("Allowed over (%)", g.over) {
                                        set(g.copy(over = it ?: 0.0))
                                    }
                                Pick(
                                    "Priority",
                                    g.priority.toString(),
                                    listOf("1", "2", "3", "4", "5"),
                                ) {
                                    set(g.copy(priority = it.toInt()))
                                }
                            }
                        }
                    }
                }
        val valid =
            config.values
                .filter { it.enabled && it.use }
                .all {
                    it.under.isFinite() &&
                        it.under in 0.0..100.0 &&
                        it.over.isFinite() &&
                        it.over >= 0
                }
        if (!valid) Note("Under allowance must be 0–100%. Over allowance must be nonnegative.")
        Action(
            if (busy) "Calculating…" else "Generate meal",
            {
                busy = true
                val snapshot = config
                val stocked = foods
                val current = logs.filter { it.day == day }
                val triple = mode != "Finish today"
                val fixed = locks
                scope.launch {
                    try {
                        result =
                            withContext(Dispatchers.Default) {
                                if (recipe == null)
                                    generate(t, stocked, snapshot, current, triple, fixed, seed++)
                                else fitRecipe(recipe, stocked, snapshot, current, triple, fixed)
                            }
                    } finally {
                        busy = false
                    }
                }
            },
            !busy && valid,
        )
        if (locks.isNotEmpty()) Link("Clear locked quantities") { locks = emptyMap() }
        result?.let { plan ->
            if (plan.reason.isNotBlank()) Note(plan.reason)
            plan.proposals.forEachIndexed { i, p ->
                CardBox {
                    Section(
                        (if (p.fits) "Within limits" else "Closest alternative") + " · " + (i + 1)
                    )
                    p.groups.forEachIndexed { ri, group ->
                        val label =
                            group.joinToString(" + ") { part ->
                                fmt(part.amount) +
                                    " " +
                                    part.unit +
                                    " " +
                                    index[part.foodId]?.facts?.name.orEmpty()
                            }
                        Text(label)
                        Link(if (locks[ri] == group) "Unlock" else "Lock these quantities") {
                            locks = if (locks[ri] == group) locks - ri else locks + (ri to group)
                        }
                    }
                    Section("Projected daily totals")
                    p.checks.forEach { c ->
                        val n = nutrients.first { it.id == c.id }
                        Text(
                            n.name +
                                "   " +
                                (c.total?.let {
                                    fmt(it) +
                                        " " +
                                        n.unit +
                                        (if (c.violation < 1e-6) " · within limits"
                                        else
                                            " · " +
                                                fmt(c.violation) +
                                                " " +
                                                n.unit +
                                                if (it < c.low) " below range" else " above range")
                                } ?: "Incomplete data")
                        )
                    }
                    Action("Save as meal", { save(p.parts) })
                }
            }
        }
    }
    if (editGoals)
        GoalEditor(goals, { editGoals = false }) {
            j.saveGoals(it)
            result = null
            editGoals = false
        }
}

@Composable
fun RecipeEditor(j: Journal, start: Food, foods: List<Food>, close: () -> Unit) {
    val ingredients = foods.filter { it.parts.isEmpty() }
    val index = ingredients.associateBy(Food::id)
    var name by remember { mutableStateOf(start.facts.name) }
    var parts by remember { mutableStateOf(start.parts) }
    var servings by remember { mutableStateOf(fmt(start.servings)) }
    var notes by remember { mutableStateOf(start.notes) }
    var batch by remember {
        mutableStateOf(
            start.facts.portions
                .find { it.label == "g" && start.parts.isNotEmpty() }
                ?.let { fmt(start.servings / it.factor) }
                .orEmpty()
        )
    }
    var q by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Food?>(null) }
    var qty by remember { mutableStateOf("1") }
    var unit by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Sheet("Save recipe", close) {
        Field("Meal name", name, { name = it })
        Field("Servings in batch", servings, { servings = it }, true)
        Field("Finished batch weight in g (optional)", batch, { batch = it }, true)
        Section("Ingredients for the batch")
        parts.forEachIndexed { i, p ->
            CardBox {
                Text(index[p.foodId]?.facts?.name ?: "Missing ingredient")
                Text(fmt(p.amount) + " " + p.unit)
                Link("Remove") { parts = parts.filterIndexed { n, _ -> n != i } }
            }
        }
        Field("Find an ingredient", q, { q = it })
        ingredients
            .filter { match(it.facts.name, q) }
            .take(12)
            .forEach { f ->
                Link(f.facts.name) {
                    selected = f
                    unit = f.preferred
                    qty = "1"
                }
            }
        selected?.let { f ->
            CardBox {
                Section(f.facts.name)
                Field("Amount", qty, { qty = it }, true)
                Pick("Unit", unit, f.facts.portions.map { it.label }) { unit = it }
                Action(
                    "Add ingredient",
                    {
                        val u = f.facts.portions.first { it.label == unit }
                        parts = parts + Part(f.id, positive(qty)!!, unit, u.factor)
                        selected = null
                    },
                    positive(qty) != null,
                )
            }
        }
        Memo("Cooking instructions or notes", notes, { notes = it })
        if (err.isNotBlank()) Note(err)
        Action(
            "Save meal",
            {
                val s = positive(servings)
                val b = positive(batch)
                if (
                    name.isBlank() ||
                        parts.isEmpty() ||
                        s == null ||
                        batch.isNotBlank() && b == null
                )
                    err = "Enter a name, ingredients, and a positive batch yield."
                else {
                    val facts = recipeFacts(name.trim(), parts, index, s, b)
                    val meal =
                        start.copy(
                            facts = facts,
                            original = facts,
                            parts = parts,
                            servings = s,
                            notes = notes,
                            source = "Saved recipe",
                            preferred =
                                start.preferred.takeIf { u -> facts.portions.any { it.label == u } }
                                    ?: "serving",
                        )
                    scope.launch {
                        j.saveFood(meal)
                        close()
                    }
                }
            },
        )
    }
}
