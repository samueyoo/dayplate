package dev.dayplate

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import org.jsoup.Jsoup

@Serializable data class Hit(val id: String, val name: String, val source: String)

data class SearchPage(val hits: List<Hit>, val more: Boolean)

private fun enc(text: String) = URLEncoder.encode(text, "UTF-8")

fun <T> download(url: String, requestBody: String? = null, read: (InputStream) -> T): T {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 12000
    c.readTimeout = 25000
    c.useCaches = false
    c.setRequestProperty("User-Agent", "Dayplate/0.1 (Android)")
    try {
        if (requestBody != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(requestBody.toByteArray(Charsets.UTF_8)) }
        }
        when (val status = c.responseCode) {
            200 -> return c.inputStream.use(read)
            403 -> throw IOException("Access denied. For USDA, check your API key in Foods.")
            429 -> throw IOException("The source reached its request limit. Try again later.")
            else -> throw IOException("The nutrition source returned HTTP " + status + ".")
        }
    } finally {
        c.disconnect()
    }
}

private fun api(path: String, key: String, body: String? = null): JsonObject {
    val sep = if ('?' in path) "&" else "?"
    return download(
        "https://api.nal.usda.gov/fdc/v1/" +
            path +
            sep +
            "api_key=" +
            enc(key.ifBlank { "DEMO_KEY" }),
        body,
    ) {
        codec.parseToJsonElement(it.bufferedReader().readText()).jsonObject
    }
}

private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull.orEmpty()

private fun JsonObject.num(k: String) = this[k]?.jsonPrimitive?.doubleOrNull

suspend fun usdaSearch(query: String, page: Int, key: String) =
    withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("query", normalized(query))
            put("pageSize", 5)
            put("pageNumber", page)
            put(
                "dataType",
                buildJsonArray {
                    add("Foundation")
                    add("SR Legacy")
                    add("Survey (FNDDS)")
                },
            )
        }
        val response = api("foods/search", key, body.toString())
        val hits =
            response["foods"]!!.jsonArray.map { node ->
                val f = node.jsonObject
                Hit("fdc-" + f.str("fdcId"), f.str("description"), "USDA · " + f.str("dataType"))
            }
        SearchPage(hits, page < (response.num("totalPages") ?: 1.0))
    }

fun parseUsda(obj: JsonObject): Food {
    val id = obj.str("fdcId")
    val all = mutableMapOf<Int, Double>()
    obj["foodNutrients"]?.jsonArray.orEmpty().forEach { node ->
        val f = node.jsonObject
        val n = f["nutrient"]?.jsonObject ?: return@forEach
        val nutrientId = n.num("id")?.toInt() ?: return@forEach
        val amount = f.num("amount") ?: return@forEach
        if (amount >= 0 && amount.isFinite()) all[nutrientId] = amount
    }
    val values = all.filterKeys { idValue -> nutrients.any { it.id == idValue } }.toMutableMap()
    if (1008 !in values)
        (all[2048] ?: all[2047] ?: all[1062]?.div(4.184))?.let { values[1008] = it }
    val p = weightPortions.toMutableList()
    obj["foodPortions"]?.jsonArray.orEmpty().forEach { node ->
        val f = node.jsonObject
        val grams = f.num("gramWeight") ?: return@forEach
        if (grams <= 0) return@forEach
        val amount = (f.num("amount") ?: 1.0).takeIf { it > 0 } ?: 1.0
        val name = (f["measureUnit"] as? JsonObject)?.str("name").orEmpty()
        val desc = f.str("portionDescription")
        val modifier = f.str("modifier")
        val meaningful =
            name.isNotBlank() &&
                name.lowercase() !in
                    setOf(
                        "undetermined",
                        "quantity",
                        "unit",
                        "measure not applicable",
                        "undetermined measure",
                    )
        val label =
            if (meaningful)
                listOf(name, modifier.takeUnless { it == name }.orEmpty())
                    .filter { it.isNotBlank() }
                    .joinToString(", ")
            else desc.ifBlank { modifier }.ifBlank { "portion " + fmt(grams) + " g" }
        val full = if (meaningful && amount != 1.0) fmt(amount) + " " + label else label
        if (p.none { it.label == full && it.factor == grams / 100 }) {
            val key = if (p.any { it.label == full }) full + " (" + fmt(grams) + " g)" else full
            p += Portion(key, grams / 100)
        }
        val unitName =
            listOf(name, desc, modifier).firstNotNullOfOrNull { text ->
                Regex(
                        "^(?:([0-9]+(?:[.][0-9]+)?)\\s+)?(cups?|tablespoons?|tbsp|teaspoons?|tsp)(?:\\b.*)$",
                        RegexOption.IGNORE_CASE,
                    )
                    .matchEntire(text.trim())
            }
        if (unitName != null) {
            val unit =
                when (unitName.groupValues[2].lowercase()) {
                    "cup",
                    "cups" -> "cup"
                    "tbsp",
                    "tablespoon",
                    "tablespoons" -> "tbsp"
                    else -> "tsp"
                }
            val count = unitName.groupValues[1].toDoubleOrNull() ?: amount
            if (count > 0 && p.none { it.label == unit }) p += Portion(unit, grams / (100 * count))
        }
    }
    val facts = Facts(obj.str("description"), "100 g", values, portionsWithConversions(p))
    return Food(
        "fdc-" + id,
        facts,
        source = "USDA FoodData Central · " + id,
        rawSource = obj.toString(),
    )
}

suspend fun usdaDetail(hit: Hit, key: String) =
    withContext(Dispatchers.IO) { parseUsda(api("food/" + hit.id.removePrefix("fdc-"), key)) }

const val dunkinPage = "https://www.dunkindonuts.com/nutrition/"

fun officialGuide(): String {
    val html = download(dunkinPage) { it.bufferedReader().readText() }
    val doc = Jsoup.parse(html, dunkinPage)
    return doc.select("a[href]")
        .map { it.absUrl("href") }
        .firstOrNull {
            it.startsWith("https://") &&
                "nutrition" in it.lowercase() &&
                ".pdf" in it.lowercase() &&
                (URL(it).host in
                    setOf("assets.ctfassets.net", "www.dunkindonuts.com", "dunkindonuts.com"))
        }
        ?: throw IOException(
            "The official guide link changed. Import the downloaded nutrition PDF in Foods."
        )
}
