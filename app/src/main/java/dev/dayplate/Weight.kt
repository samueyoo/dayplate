package dev.dayplate

import android.app.TimePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlinx.coroutines.launch

private val stamp = DateTimeFormatter.ofPattern("MMM d, uuuu · HH:mm")

private fun local(epoch: Long) = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault())

@Composable
fun WeightScreen(j: Journal) {
    val all by j.weights.collectAsState()
    var interval by rememberSaveable { mutableStateOf("30 days") }
    var unit by remember { mutableStateOf(j.preferences.getString("weight-unit", "lb") ?: "lb") }
    var from by rememberSaveable { mutableStateOf(LocalDate.now().minusDays(30).toString()) }
    var to by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var edit by remember { mutableStateOf<WeighIn?>(null) }
    var new by remember { mutableStateOf(false) }
    val today = LocalDate.now()
    val begin =
        when (interval) {
            "7 days" -> today.minusDays(6)
            "30 days" -> today.minusDays(29)
            "90 days" -> today.minusDays(89)
            "1 year" -> today.minusYears(1)
            "Custom" -> LocalDate.parse(from)
            else -> LocalDate.MIN
        }
    val end = if (interval == "Custom") LocalDate.parse(to) else today
    val visible = all.filter { local(it.time).toLocalDate() in begin..end }
    var limit by remember(interval, from, to) { mutableIntStateOf(30) }
    Page("Weight", "Body measurements") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Log weight", { new = true })
            Pick("", unit, listOf("lb", "kg")) {
                unit = it
                j.preferences.edit().putString("weight-unit", it).apply()
            }
        }
        Pick(
            "Interval",
            interval,
            listOf("7 days", "30 days", "90 days", "1 year", "All time", "Custom"),
        ) {
            interval = it
        }
        if (interval == "Custom") {
            Note("From")
            DateButton(from) { from = it }
            Note("Through")
            DateButton(to) { to = it }
        }
        CardBox {
            val latest = visible.firstOrNull()
            if (latest == null)
                Note(
                    if (begin > end) "Choose an end date on or after the start."
                    else "No measurements in this interval."
                )
            else {
                Text(
                    fmt(latest.asUnit(unit)) + " " + unit,
                    style = MaterialTheme.typography.headlineLarge,
                )
                val diff = latest.asUnit(unit) - visible.last().asUnit(unit)
                if (visible.size > 1)
                    Note(
                        (if (diff > 0) "+" else "") +
                            fmt(diff) +
                            " " +
                            unit +
                            " across this interval"
                    )
                WeightPlot(visible.asReversed(), unit) { edit = it }
            }
        }
        Section("Measurements")
        visible.take(limit).forEach { w ->
            FoodRow(
                fmt(w.asUnit(unit)) + " " + unit,
                stamp.format(local(w.time)) + (if (w.notes.isBlank()) "" else " · " + w.notes),
            ) {
                edit = w
            }
        }
        if (visible.size > limit) Link("More measurements") { limit += 30 }
    }
    if (new || edit != null)
        WeightEditor(j, edit, unit) {
            new = false
            edit = null
        }
}

@Composable
fun WeightPlot(points: List<WeighIn>, unit: String, select: (WeighIn) -> Unit) {
    val low = points.minOf { it.asUnit(unit) }
    val high = points.maxOf { it.asUnit(unit) }
    val span = (high - low).coerceAtLeast(1.0)
    val first = points.first().time
    val last = points.last().time
    val times =
        points.map {
            if (last == first) 0.5f else ((it.time - first).toDouble() / (last - first)).toFloat()
        }
    fun y(w: WeighIn) = .5f - ((w.asUnit(unit) - (high + low) / 2) / span * .8).toFloat()
    Note(fmt(high) + " " + unit)
    Canvas(
        Modifier.fillMaxWidth().height(150.dp).pointerInput(points, unit) {
            detectTapGestures { tap ->
                val idx =
                    points.indices.minByOrNull { i ->
                        abs((.03f + .94f * times[i]) * size.width - tap.x) +
                            abs(y(points[i]) * size.height - tap.y) * .35f
                    }
                if (idx != null) select(points[idx])
            }
        }
    ) {
        for (i in 0..3) {
            val h = size.height * i / 3
            drawLine(muted.copy(alpha = .17f), Offset(0f, h), Offset(size.width, h), 1.dp.toPx())
        }
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = (.03f + .94f * times[i]) * size.width
            val h = y(p) * size.height
            if (i == 0) path.moveTo(x, h) else path.lineTo(x, h)
            drawCircle(lime, 3.dp.toPx(), Offset(x, h))
        }
        drawPath(path, lime, style = Stroke(2.dp.toPx()))
    }
    Note(fmt(low) + " " + unit)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Note(local(first).toLocalDate().toString())
        Note(local(last).toLocalDate().toString())
    }
}

@Composable
fun WeightEditor(j: Journal, existing: WeighIn?, defaultUnit: String, close: () -> Unit) {
    val initial = local(existing?.time ?: System.currentTimeMillis())
    var date by remember { mutableStateOf(initial.toLocalDate().toString()) }
    var time by remember { mutableStateOf(initial.toLocalTime().withSecond(0).withNano(0)) }
    var unit by remember { mutableStateOf(existing?.unit ?: defaultUnit) }
    var value by remember { mutableStateOf(existing?.weight?.let(::fmt).orEmpty()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }
    var confirm by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Sheet(if (existing == null) "Log weight" else "Weight entry", close) {
        Field("Weight (" + unit + ")", value, { value = it }, true)
        Pick("Unit", unit, listOf("lb", "kg")) { unit = it }
        DateButton(date) { date = it }
        OutlinedButton({
            TimePickerDialog(
                    ctx,
                    { _, h, m -> time = LocalTime.of(h, m) },
                    time.hour,
                    time.minute,
                    true,
                )
                .show()
        }) {
            Text(time.toString())
        }
        Memo("Notes", notes, { notes = it })
        Action(
            "Save measurement",
            {
                val whenTaken =
                    LocalDate.parse(date)
                        .atTime(time)
                        .atZone(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli()
                scope.launch {
                    j.saveWeight(
                        WeighIn(existing?.id ?: uid(), whenTaken, positive(value)!!, unit, notes)
                    )
                    close()
                }
            },
            positive(value) != null,
        )
        if (existing != null) Link("Delete measurement") { confirm = true }
    }
    if (confirm && existing != null)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete measurement?") },
            confirmButton = {
                Link("Delete") {
                    scope.launch {
                        j.remove("weight", existing.id)
                        close()
                    }
                }
            },
            dismissButton = { Link("Cancel") { confirm = false } },
        )
}
