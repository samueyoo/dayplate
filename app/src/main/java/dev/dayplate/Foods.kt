package dev.dayplate

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.*
import kotlinx.coroutines.*

@Composable
fun Foods(j: Journal, day: String) {
    val foods by j.foods.collectAsState()
    val cached by j.summaries.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var provider by rememberSaveable { mutableStateOf("Auto") }
    var key by remember { mutableStateOf(j.preferences.getString("usda", "").orEmpty()) }
    var settings by remember { mutableStateOf(false) }
    var importer by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<Food?>(null) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var detailLoading by remember { mutableStateOf(false) }
    var session by remember { mutableIntStateOf(0) }
    var page by remember(query, provider, session) { mutableIntStateOf(1) }
    var more by remember(query, provider, session) { mutableStateOf(false) }
    var extra by remember(query, provider, session) { mutableStateOf(emptyList<Hit>()) }
    var localCount by remember(query) { mutableIntStateOf(20) }
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var catalog by remember { mutableStateOf(emptyList<Food>()) }
    val brand = provider == "Dunkin’" || provider == "Auto" && "dunkin" in normalized(query)
    val local = foods.filter { match(it.facts.name, query) }
    val localIds = remember(foods) { foods.map { it.id }.toSet() }
    val prior =
        cached.filter {
            it.id !in localIds &&
                match(it.name, query) &&
                (if (brand) it.id.startsWith("brand-") else it.id.startsWith("fdc-"))
        }
    var explicitQuery by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(query, provider, page, session) {
        loading = false
        error = ""
        if (query.isBlank()) return@LaunchedEffect
        if (
            page == 1 &&
                explicitQuery != (query to provider) &&
                (local.isNotEmpty() || prior.isNotEmpty())
        )
            return@LaunchedEffect
        delay(500)
        loading = true
        try {
            val result =
                if (brand) {
                    if (catalog.isEmpty()) catalog = brandCatalog(ctx)
                    val tokens =
                        normalized(query).replace("dunkin donuts", "").replace("dunkin", "").trim()
                    val matches = catalog.filter { match(it.facts.name, tokens) }
                    SearchPage(
                        matches.drop((page - 1) * 5).take(5).map {
                            Hit(it.id, it.facts.name, "Dunkin’ official guide")
                        },
                        page * 5 < matches.size,
                    )
                } else usdaSearch(query, page, key)
            extra = (if (page == 1) result.hits else extra + result.hits).distinctBy { it.id }
            more = result.more
            j.cacheHits(result.hits)
            if (extra.isEmpty()) error = "No results from this source."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Could not retrieve foods. Check your connection."
        } finally {
            loading = false
        }
    }
    fun openHit(h: Hit) {
        if (detailLoading) return
        detailLoading = true
        scope.launch {
            try {
                draft =
                    foods.firstOrNull { it.id == h.id }
                        ?: if (h.id.startsWith("fdc-")) usdaDetail(h, key)
                        else {
                            if (catalog.isEmpty()) catalog = brandCatalog(ctx)
                            catalog.firstOrNull { it.id == h.id }
                                ?: error("This item is no longer in the published guide.")
                        }
            } catch (e: Exception) {
                error = e.localizedMessage.orEmpty()
            } finally {
                detailLoading = false
            }
        }
    }
    Page("Food library", "Foods") {
        Field(
            "Search foods and meals",
            query,
            {
                query = it
                explicitQuery = null
            },
        )
        Pick("Source", provider, listOf("Auto", "USDA", "Dunkin’")) {
            provider = it
            explicitQuery = null
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action(
                "Retrieve from Database",
                {
                    explicitQuery = query to provider
                    session++
                },
                query.isNotBlank() && !loading,
            )
        }
        Row {
            Link("Manual food") { draft = Food() }
            Link("Import PDF") { importer = true }
            Link("API key") { settings = true }
        }
        Section("Saved locally")
        if (local.isEmpty())
            Note(
                if (query.isBlank()) "Log a food or import a nutrition table to start your library."
                else "No matching saved foods."
            )
        local.take(localCount).forEach { f ->
            FoodRow(
                f.facts.name,
                if (f.parts.isNotEmpty()) "Saved meal"
                else
                    (if (f.changes.isNotEmpty()) "User edited · " else "") +
                        f.source.substringBefore(" · p."),
            ) {
                draft = f
            }
        }
        if (local.size > localCount) Link("More saved foods") { localCount += 20 }
        val hits =
            (if (extra.isNotEmpty()) extra else prior)
                .distinctBy { it.id }
                .filter { it.id !in localIds }
        if (query.isNotBlank() && hits.isNotEmpty()) {
            Section(if (brand) "Official brand results" else "USDA results")
            hits.take(maxOf(5, extra.size, localCount.takeIf { extra.isEmpty() } ?: 0)).forEach { h
                ->
                FoodRow(h.name, h.source) { openHit(h) }
            }
            if (extra.isEmpty() && hits.size > localCount)
                Link("Show more cached matches") { localCount += 20 }
        }
        if (more) Link("Show all · load next 5") { if (!loading) page++ }
        if (loading || detailLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    }
    if (settings)
        Sheet("USDA access", { settings = false }) {
            Note(
                "Enter your personal FoodData Central API key. Leaving it blank uses USDA’s rate-limited demo key."
            )
            Field("API key", key, { key = it.trim() }, secret = true)
            Action(
                "Save key",
                {
                    j.preferences.edit().putString("usda", key).apply()
                    settings = false
                },
            )
        }
    draft?.let { f -> key(f.id) { FoodEditor(j, f, day, { draft = null }) } }
    if (importer) ImportScreen(j) { importer = false }
}

@Composable
fun FoodRow(name: String, subtitle: String, click: () -> Unit) {
    Surface(
        onClick = click,
        color = panel,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(name, fontWeight = FontWeight.Medium)
            Note(subtitle)
        }
    }
}

fun positive(s: String) = s.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

@Composable
fun FoodEditor(j: Journal, start: Food, day: String, close: () -> Unit) {
    val isMeal = start.parts.isNotEmpty()
    val personal = start.source == "Personal entry"
    var name by remember { mutableStateOf(start.facts.name) }
    var values by remember { mutableStateOf(start.facts.values.mapValues { it.value.toString() }) }
    var portions by remember { mutableStateOf(start.facts.portions) }
    var unit by remember { mutableStateOf(start.preferred) }
    var pref by remember { mutableStateOf(start.preferred) }
    var quantity by remember { mutableStateOf("1") }
    var date by remember { mutableStateOf(day) }
    var showEdit by remember { mutableStateOf(start.facts.name.isBlank()) }
    var showFacts by remember { mutableStateOf(false) }
    var showSource by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var basis by remember { mutableStateOf(start.facts.basis) }
    val selected = portions.firstOrNull { it.label == unit }
    Sheet(if (isMeal) "Log meal" else "Log food", close) {
        Section(name.ifBlank { "New food" })
        Note(start.source)
        if (start.changes.isNotEmpty()) Note("User edited · " + start.changes.joinToString())
        DateButton(date) { date = it }
        Field("Quantity", quantity, { quantity = it }, true)
        Pick("Measure", unit, portions.map { it.label }) { unit = it }
        Pick("Preferred measure", pref, portions.map { it.label }) {
            pref = it
            unit = it
        }
        val multiplier = (positive(quantity) ?: 0.0) * (selected?.factor ?: 0.0)
        CardBox {
            listOf(1008, 1003, 1005, 1004).forEach { id ->
                val n = nutrients.first { it.id == id }
                Text(
                    n.name +
                        "    " +
                        (values[id]?.toDoubleOrNull()?.let { fmt(it * multiplier) + " " + n.unit }
                            ?: "Unknown")
                )
            }
        }
        Link(if (showFacts) "Hide full nutrition" else "All nutrition for this portion") {
            showFacts = !showFacts
        }
        if (showFacts)
            nutrients.forEach { n ->
                Text(
                    n.name +
                        "   " +
                        (values[n.id]?.toDoubleOrNull()?.let { fmt(it * multiplier) + " " + n.unit }
                            ?: "Unknown")
                )
            }
        if (isMeal) {
            Section("Ingredients")
            val foods by j.foods.collectAsState()
            start.parts.forEach { p ->
                Text(
                    fmt(p.amount) +
                        " " +
                        p.unit +
                        " · " +
                        (foods.find { it.id == p.foodId }?.facts?.name ?: "Ingredient")
                )
            }
            Note("Recipe yield " + fmt(start.servings) + " servings")
            if (start.notes.isNotBlank()) Text(start.notes)
        } else
            Link(if (showEdit) "Hide food editor" else "Edit food & measurements") {
                showEdit = !showEdit
            }
        if (showEdit && !isMeal) {
            Field("Food name", name, { name = it })
            Field("Nutrition basis", basis, { basis = it })
            Section("Nutrition per " + basis)
            Note("Leave unreported values blank.")
            nutrients.forEach { n ->
                Field(
                    n.name + " (" + n.unit + ")",
                    values[n.id].orEmpty(),
                    { values = values + (n.id to it) },
                    true,
                )
            }
            Section("Measurement equivalents")
            Note(
                "Enter how many nutrition bases equal one measure. For a 100 g basis, a 125 g cup equals 1.25."
            )
            portions.forEachIndexed { i, p ->
                key(p.label) {
                    var factor by remember { mutableStateOf(p.factor.toString()) }
                    Field(
                        "1 " + p.label + " in units of " + basis,
                        factor,
                        {
                            factor = it
                            portions =
                                portions.toMutableList().apply {
                                    set(i, p.copy(factor = positive(it) ?: 0.0))
                                }
                        },
                        true,
                    )
                }
            }
            var newUnit by remember { mutableStateOf("") }
            var newFactor by remember { mutableStateOf("") }
            Field("New measure name", newUnit, { newUnit = it })
            Field("Equivalent bases", newFactor, { newFactor = it }, true)
            Link("Add measure") {
                val v = positive(newFactor)
                if (
                    v != null &&
                        newUnit.isNotBlank() &&
                        portions.none { it.label.equals(newUnit.trim(), true) }
                ) {
                    portions = portionsWithConversions(portions + Portion(newUnit.trim(), v))
                    newUnit = ""
                    newFactor = ""
                } else error = "Enter a unique measure and a positive conversion."
            }
        }
        if (!personal && !isMeal) {
            Link("Original source values") { showSource = !showSource }
            if (showSource)
                CardBox {
                    Text(start.original.name)
                    Note(start.original.basis)
                    start.original.values.forEach { (id, v) ->
                        nutrients
                            .find { it.id == id }
                            ?.let { Text(it.name + " · " + fmt(v) + " " + it.unit) }
                    }
                    start.original.portions.forEach {
                        Note(it.label + " · " + fmt(it.factor) + " × " + start.original.basis)
                    }
                    Note(
                        "Retrieved " +
                            Instant.ofEpochMilli(start.retrieved)
                                .atZone(ZoneId.systemDefault())
                                .toLocalDate()
                    )
                    start.editedAt?.let {
                        Note(
                            "Last edited " +
                                Instant.ofEpochMilli(it)
                                    .atZone(ZoneId.systemDefault())
                                    .toLocalDate()
                        )
                    }
                }
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        Action(
            "Log for " + date,
            {
                val q = positive(quantity)
                val bad =
                    values.values.any {
                        it.isNotBlank() &&
                            it.toDoubleOrNull()?.let { v -> v.isFinite() && v >= 0 } != true
                    }
                if (
                    name.isBlank() ||
                        basis.isBlank() ||
                        q == null ||
                        selected == null ||
                        bad ||
                        portions.any { it.factor <= 0 || !it.factor.isFinite() }
                )
                    error = "Check the food name, quantity, nutrient values, and measurements."
                else {
                    busy = true
                    val facts =
                        Facts(
                            name.trim(),
                            basis,
                            values
                                .mapNotNull { (id, s) -> s.toDoubleOrNull()?.let { id to it } }
                                .toMap(),
                            portions,
                        )
                    val changed = facts != start.facts
                    val f =
                        start.copy(
                            facts = facts,
                            preferred = pref,
                            original =
                                if (personal && start.original.name.isBlank()) facts
                                else start.original,
                            editedAt =
                                if (changed && start.original.name.isNotBlank())
                                    System.currentTimeMillis()
                                else start.editedAt,
                        )
                    scope.launch {
                        try {
                            j.log(f, q, selected, date)
                            j.message.value = "Logged " + f.facts.name
                            close()
                        } catch (e: Exception) {
                            error = "Could not save entry."
                            busy = false
                        }
                    }
                }
            },
            !busy,
        )
    }
}

@Composable
fun Pantry(j: Journal, day: String) {
    val foods by j.foods.collectAsState()
    var q by rememberSaveable { mutableStateOf("") }
    var stockOnly by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Food?>(null) }
    var limit by remember(q) { mutableIntStateOf(25) }
    Page("Pantry", "Inventory") {
        Field("Find an ingredient", q, { q = it })
        Toggle("In stock only", stockOnly) { stockOnly = it }
        val list =
            foods
                .filter {
                    it.parts.isEmpty() && match(it.facts.name, q) && (!stockOnly || it.stock)
                }
                .sortedByDescending { it.stock }
        if (list.isEmpty())
            Note(
                "Logged and imported ingredients appear here. Open one to assign tags and mark it in stock."
            )
        list.take(limit).forEach { f ->
            FoodRow(
                f.facts.name,
                (if (f.stock) f.location else "Out of stock") +
                    " · " +
                    f.tags.ifEmpty { setOf("No tags") }.joinToString(),
            ) {
                selected = f
            }
        }
        if (list.size > limit) Link("More ingredients") { limit += 25 }
    }
    selected?.let { food ->
        var stock by remember { mutableStateOf(food.stock) }
        var location by remember { mutableStateOf(food.location) }
        var tags by remember { mutableStateOf(food.tags) }
        var custom by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        Sheet("Pantry ingredient", { selected = null }) {
            Section(food.facts.name)
            Toggle("In stock", stock) { stock = it }
            Pick("Location", location, listOf("Pantry", "Fridge", "Freezer")) { location = it }
            Section("Ingredient tags")
            (foodTags + foods.flatMap { it.tags } + tags).distinct().forEach { tag ->
                Toggle(tag, tag in tags) { tags = if (it) tags + tag else tags - tag }
            }
            Field("Custom tag", custom, { custom = it })
            Link("Add tag") {
                if (custom.isNotBlank()) {
                    tags = tags + custom.trim()
                    custom = ""
                }
            }
            Action(
                "Save ingredient",
                {
                    scope.launch {
                        j.saveFood(food.copy(stock = stock, location = location, tags = tags))
                        selected = null
                    }
                },
            )
        }
    }
}
