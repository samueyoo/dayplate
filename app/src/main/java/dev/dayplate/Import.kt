package dev.dayplate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.util.UUID
import kotlin.math.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val guideColumns =
    listOf(1008, 1004, 1258, 1257, 1253, 1093, 1005, 1079, 2000, 1235, 1003, 1114, 1092, 1087, 1089)

@kotlinx.serialization.Serializable
data class TableRow(val name: String, val serving: String, val cells: List<String>, val page: Int)

data class Extract(
    val rows: List<TableRow>,
    val dunkin: Boolean,
    val columns: Int,
    val skipped: Int,
    val ocr: Boolean,
)

data class Word(
    val x: Float,
    val right: Float,
    val y: Float,
    val text: String,
    val vertical: Boolean = false,
)

private val numeric = Regex("(?:[0-9]+(?:[.][0-9]+)?|[.][0-9]+)")

private fun isCell(s: String) =
    numeric.matches(s) || s in listOf("-", "—", "–", "N/A") || s.startsWith("<")

private fun textOf(words: List<Word>): String {
    if (words.isEmpty()) return ""
    val sorted = words.sortedBy { it.x }
    return buildString {
            var end = sorted.first().x
            for (w in sorted) {
                if (w.x - end > 1.15f) append(" ")
                append(w.text)
                end = w.right
            }
        }
        .trim()
}

private fun lines(words: List<Word>, slop: Float = 1.8f): List<List<Word>> {
    val lines = mutableListOf<MutableList<Word>>()
    for (w in words.sortedBy { it.y }) {
        if (lines.isEmpty() || abs(w.y - lines.last().first().y) > slop) lines.add(mutableListOf())
        lines.last().add(w)
    }
    return lines
}

fun readGuidePage(words: List<Word>, page: Int): Pair<List<TableRow>, Int> {
    val rows = mutableListOf<TableRow>()
    var skipped = 0
    var previousY = -100f
    for (line in lines(words.filterNot { it.vertical })) {
        val y = line.first().y
        val title = textOf(line.filter { it.x < 169 })
        val serving = textOf(line.filter { it.x >= 169 && it.x < 224 })
        val vals =
            (0..14).map { i ->
                textOf(line.filter { it.x >= 224 + i * 37.4 && it.x < 224 + (i + 1) * 37.4 })
            }
        val count = vals.count(::isCell)
        if (count >= 2 && title.isNotBlank() && serving.isNotBlank()) {
            rows += TableRow(title, serving, vals, page)
            previousY = y
        } else if (
            title.isNotBlank() &&
                line.all { it.x < 169 } &&
                y - previousY in 0f..10f &&
                rows.isNotEmpty()
        ) {
            rows[rows.lastIndex] = rows.last().copy(name = rows.last().name + " " + title)
            previousY = y
        } else {
            if (count >= 2) skipped++
            previousY = -100f
        }
    }
    return rows to skipped
}

private fun genericPage(words: List<Word>, page: Int): Pair<List<TableRow>, Int> {
    val rows = mutableListOf<TableRow>()
    var skipped = 0
    for (line in lines(words.filterNot { it.vertical }, 2.5f)) {
        val grouped = mutableListOf<MutableList<Word>>()
        for (w in line.sortedBy { it.x }) {
            if (grouped.isEmpty() || w.x - grouped.last().last().right > 2.7f)
                grouped.add(mutableListOf())
            grouped.last().add(w)
        }
        val cells = grouped.map(::textOf)
        val numbers = cells.asReversed().takeWhile(::isCell).reversed()
        if (numbers.size >= 2 && cells.size > numbers.size) {
            rows +=
                TableRow(cells.dropLast(numbers.size).joinToString(" "), "serving", numbers, page)
        } else if (cells.count(::isCell) >= 2) skipped++
    }
    return rows to skipped
}

private class GlyphReader : PDFTextStripper() {
    val pages = mutableListOf<List<Word>>()
    private var current = mutableListOf<Word>()

    override fun startPage(page: com.tom_roush.pdfbox.pdmodel.PDPage) {
        current = mutableListOf()
        super.startPage(page)
    }

    override fun processTextPosition(t: TextPosition) {
        current += Word(t.x, t.x + t.width, t.y, t.unicode ?: "", t.dir != 0f)
    }

    override fun endPage(page: com.tom_roush.pdfbox.pdmodel.PDPage) {
        pages += current
        super.endPage(page)
    }
}

suspend fun extractPdf(context: Context, file: File): Extract =
    withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context)
        val pages =
            PDDocument.load(file).use { doc ->
                require(doc.numberOfPages in 1..300) { "Choose a PDF with 1 to 300 pages." }
                GlyphReader().apply { getText(doc) }.pages.toMutableList()
            }
        val guide =
            pages.take(3).any { words ->
                val title =
                    lines(words.filterNot { it.vertical })
                        .joinToString(" ") { textOf(it) }
                        .lowercase()
                "dunkindonuts.com" in title &&
                    words.any { it.vertical && it.x in 235f..250f } &&
                    words.any { it.vertical && it.x in 760f..775f }
            }
        val all = mutableListOf<TableRow>()
        var skipped = 0
        var ocr = false
        val scans = pages.indices.filter { pages[it].count { w -> w.text.isNotBlank() } < 15 }
        if (scans.isNotEmpty()) {
            ocr = true
            val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        scans.forEach { i ->
                            renderer.openPage(i).use { page ->
                                val scale = min(2.5f, 2200f / max(page.width, page.height))
                                val bmp =
                                    Bitmap.createBitmap(
                                        (page.width * scale).toInt().coerceAtLeast(1),
                                        (page.height * scale).toInt().coerceAtLeast(1),
                                        Bitmap.Config.ARGB_8888,
                                    )
                                try {
                                    bmp.eraseColor(Color.WHITE)
                                    page.render(
                                        bmp,
                                        null,
                                        null,
                                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                                    )
                                    val found =
                                        Tasks.await(client.process(InputImage.fromBitmap(bmp, 0)))
                                    pages[i] =
                                        found.textBlocks
                                            .flatMap { it.lines }
                                            .flatMap { it.elements }
                                            .mapNotNull { e ->
                                                e.boundingBox?.let {
                                                    Word(
                                                        it.left / scale,
                                                        it.right / scale,
                                                        it.bottom / scale,
                                                        e.text,
                                                    )
                                                }
                                            }
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                    }
                }
            } finally {
                client.close()
            }
        }
        pages.forEachIndexed { i, words ->
            val (rows, missed) =
                if (guide) readGuidePage(words, i + 1) else genericPage(words, i + 1)
            all += rows
            skipped += missed
        }
        Extract(
            all,
            guide,
            if (guide) 15
            else all.groupingBy { it.cells.size }.eachCount().maxByOrNull { it.value }?.key ?: 0,
            skipped,
            ocr,
        )
    }

fun tableFood(row: TableRow, brand: String, source: String, mapping: List<Int?>): Food {
    val facts =
        Facts(
            brand.trim() + " · " + row.name.trim(),
            "1 " + row.serving,
            row.cells
                .mapIndexedNotNull { i, s ->
                    val id = mapping.getOrNull(i)
                    val v = s.toDoubleOrNull()
                    if (id != null && v != null && v >= 0 && v.isFinite()) id to v else null
                }
                .toMap(),
            listOf(Portion(row.serving, 1.0)),
        )
    val key = normalized(brand) + "|" + normalized(row.name) + "|" + normalized(row.serving)
    return Food(
        "brand-" + UUID.nameUUIDFromBytes(key.toByteArray(Charsets.UTF_8)),
        facts,
        source = source + " · p. " + row.page,
        rawSource = row.cells.joinToString(" | "),
    )
}

suspend fun brandCatalog(context: Context): List<Food> =
    withContext(Dispatchers.IO) {
        val url = officialGuide()
        val f = File.createTempFile("guide-", ".pdf", context.cacheDir)
        try {
            download(url) { input -> f.outputStream().use { out -> input.copyTo(out) } }
            val extract = extractPdf(context, f)
            require(extract.dunkin && extract.rows.isNotEmpty()) {
                "Guide layout changed. Use the PDF import preview to map its columns."
            }
            extract.rows.map { tableFood(it, "Dunkin’", url, guideColumns) }.distinctBy { it.id }
        } finally {
            f.delete()
        }
    }
