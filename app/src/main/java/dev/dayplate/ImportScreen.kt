package dev.dayplate

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.File
import kotlinx.coroutines.*

@Composable
fun ImportScreen(j: Journal, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var extract by remember { mutableStateOf<Extract?>(null) }
    var brand by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var mapping by remember { mutableStateOf(emptyList<Int?>()) }
    var mapped by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<Int>()) }
    var revised by remember { mutableStateOf(emptyMap<Int, TableRow>()) }
    var page by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var showMap by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    busy = true
                    error = ""
                    extract = null
                    try {
                        source =
                            ctx.contentResolver.query(uri, null, null, null, null)?.use {
                                if (it.moveToFirst())
                                    it.getString(
                                        it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)
                                    )
                                else "Nutrition PDF"
                            } ?: "Nutrition PDF"
                        val result =
                            withContext(Dispatchers.IO) {
                                val temp = File.createTempFile("table-", ".pdf", ctx.cacheDir)
                                try {
                                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                                        temp.outputStream().use { out -> input.copyTo(out) }
                                    } ?: error("Could not open PDF.")
                                    extractPdf(ctx, temp)
                                } finally {
                                    temp.delete()
                                }
                            }
                        require(result.rows.isNotEmpty()) {
                            "No nutrition rows detected in this document."
                        }
                        extract = result
                        brand = if (result.dunkin) "Dunkin’" else ""
                        mapping = if (result.dunkin) guideColumns else List(result.columns) { null }
                        mapped = result.dunkin
                        showMap = !mapped
                        page = 0
                        revised = emptyMap()
                        selected =
                            result.rows.indices
                                .filter { i ->
                                    val r = result.rows[i]
                                    r.cells.size == result.columns &&
                                        r.cells.all { it.isBlank() || it.toDoubleOrNull() != null }
                                }
                                .toSet()
                    } catch (e: Exception) {
                        error = e.localizedMessage ?: "Could not read PDF."
                    } finally {
                        busy = false
                    }
                }
        }
    Sheet("Import nutrition table", close) {
        Action("Choose PDF", { picker.launch(arrayOf("application/pdf")) }, !busy)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        extract?.let { data ->
            Note(
                source +
                    " · " +
                    data.rows.size +
                    " candidate rows" +
                    (if (data.ocr) " · OCR" else "") +
                    " · " +
                    data.skipped +
                    " unparsed numeric lines"
            )
            Field("Brand", brand, { brand = it })
            Link(if (showMap) "Hide columns" else "Review column mapping") { showMap = !showMap }
            if (showMap) {
                Note(
                    "Map numeric columns in their printed order. Match the source units. Ignore unused columns."
                )
                mapping.forEachIndexed { i, id ->
                    val opts = nutrients.map { it.name + " (" + it.unit + ")" }
                    val example =
                        data.rows
                            .firstOrNull { it.cells.size == data.columns }
                            ?.cells
                            ?.getOrNull(i)
                            .orEmpty()
                    Pick(
                        "Column " + (i + 1) + " · " + example,
                        nutrients.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { opts[it] }
                            ?: "Ignore",
                        listOf("Ignore") + opts,
                    ) { s ->
                        mapping =
                            mapping.toMutableList().also {
                                it[i] =
                                    opts
                                        .indexOf(s)
                                        .takeIf { n -> n >= 0 }
                                        ?.let { n -> nutrients[n].id }
                            }
                        mapped = false
                    }
                }
                Action(
                    "Confirm mapping",
                    {
                        mapped = true
                        showMap = false
                    },
                    mapping.any { it != null } &&
                        mapping.filterNotNull().distinct().size == mapping.filterNotNull().size,
                )
            }
            Row {
                Link("Select reviewed rows") {
                    selected =
                        data.rows.indices
                            .filter { i ->
                                val r = revised[i] ?: data.rows[i]
                                r.cells.size == mapping.size &&
                                    r.cells.all { it.isBlank() || it.toDoubleOrNull() != null }
                            }
                            .toSet()
                }
                Link("Clear") { selected = emptySet() }
            }
            Note(
                selected.size.toString() +
                    " selected · showing rows " +
                    (page * 12 + 1) +
                    "–" +
                    minOf(page * 12 + 12, data.rows.size)
            )
            data.rows.indices.drop(page * 12).take(12).forEach { i ->
                val row = revised[i] ?: data.rows[i]
                CardBox {
                    Toggle(row.name, i in selected) {
                        selected = if (it) selected + i else selected - i
                    }
                    Note("Page " + row.page + " · " + row.serving)
                    Note(
                        row.cells
                            .mapIndexedNotNull { k, v ->
                                mapping.getOrNull(k)?.let { id ->
                                    val n = nutrients.first { it.id == id }
                                    n.name + " " + v.ifBlank { "?" } + " " + n.unit
                                }
                            }
                            .joinToString(" · ")
                            .ifBlank { row.cells.joinToString(" | ") }
                    )
                    if (
                        row.cells.size != mapping.size ||
                            row.cells.any { it.isNotBlank() && it.toDoubleOrNull() == null }
                    )
                        Note("Check this row against the source.")
                    Link("Correct row") { editing = i }
                }
            }
            Row {
                if (page > 0) Link("Previous") { page-- }
                if ((page + 1) * 12 < data.rows.size) Link("Next rows") { page++ }
            }
            Action(
                "Import " + selected.size + " items",
                {
                    busy = true
                    error = ""
                    scope.launch {
                        try {
                            val items =
                                selected.map { i ->
                                    val row = revised[i] ?: data.rows[i]
                                    require(
                                        row.name.isNotBlank() &&
                                            row.serving.isNotBlank() &&
                                            row.cells.size == mapping.size &&
                                            row.cells.all {
                                                it.isBlank() ||
                                                    it.toDoubleOrNull()?.let { v ->
                                                        v.isFinite() && v >= 0
                                                    } == true
                                            }
                                    ) {
                                        "Correct or deselect flagged rows before importing."
                                    }
                                    val item = tableFood(row, brand, source, mapping)
                                    if (i in revised)
                                        item.copy(
                                            original =
                                                tableFood(data.rows[i], brand, source, mapping)
                                                    .facts,
                                            editedAt = System.currentTimeMillis(),
                                            rawSource = data.rows[i].cells.joinToString(" | "),
                                        )
                                    else item
                                }
                            val added = j.importFoods(items)
                            j.message.value =
                                "Imported " +
                                    added +
                                    " foods · " +
                                    (items.size - added) +
                                    " duplicates skipped"
                            close()
                        } catch (e: Exception) {
                            error = e.localizedMessage.orEmpty()
                        } finally {
                            busy = false
                        }
                    }
                },
                !busy && selected.isNotEmpty() && brand.isNotBlank() && mapped,
            )
        }
    }
    editing?.let { i ->
        val data = extract ?: return@let
        val r = revised[i] ?: data.rows[i]
        var name by remember { mutableStateOf(r.name) }
        var serving by remember { mutableStateOf(r.serving) }
        var cells by remember {
            mutableStateOf(List(mapping.size) { r.cells.getOrNull(it).orEmpty() })
        }
        Sheet("Correct import row", { editing = null }) {
            Field("Product", name, { name = it })
            Field("Serving", serving, { serving = it })
            cells.forEachIndexed { index, s ->
                Field(
                    nutrients.find { it.id == mapping[index] }?.name ?: "Column " + (index + 1),
                    s,
                    { value -> cells = cells.toMutableList().also { it[index] = value } },
                    true,
                )
            }
            Action(
                "Keep correction",
                {
                    revised = revised + (i to r.copy(name = name, serving = serving, cells = cells))
                    selected = selected + i
                    editing = null
                },
                name.isNotBlank() &&
                    serving.isNotBlank() &&
                    cells.all {
                        it.isBlank() ||
                            it.toDoubleOrNull()?.let { v -> v >= 0 && v.isFinite() } == true
                    },
            )
        }
    }
}
