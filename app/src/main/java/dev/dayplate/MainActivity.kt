package dev.dayplate

import android.app.DatePickerDialog
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

val lime = Color(0xffc3ed9d)
val muted = Color(0xffabb5a9)
val bg = Color(0xff111511)
val panel = Color(0xff1d241e)
val colors =
    darkColorScheme(
        primary = lime,
        onPrimary = Color(0xff1a3111),
        background = bg,
        surface = bg,
        surfaceVariant = panel,
        onSurface = Color(0xfff1f3eb),
        onSurfaceVariant = muted,
        secondary = Color(0xffc3d6b7),
    )

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(17, 21, 17)
        window.navigationBarColor = window.statusBarColor
        setContent { MaterialTheme(colorScheme = colors) { Dayplate() } }
    }
}

@Composable
fun Dayplate(j: Journal = viewModel()) {
    var tab by rememberSaveable { mutableStateOf("Today") }
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val snack = remember { SnackbarHostState() }
    val msg by j.message.collectAsState()
    LaunchedEffect(msg) {
        if (msg.isNotBlank()) {
            snack.showSnackbar(msg)
            j.message.value = ""
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar(containerColor = Color(0xff171d18), tonalElevation = 0.dp) {
                listOf("Today", "Foods", "Pantry", "Meals", "Weight").forEachIndexed { i, name ->
                    NavigationBarItem(
                        selected = tab == name,
                        onClick = { tab = name },
                        icon = { NavGlyph(i, tab == name) },
                        label = { Text(name, maxLines = 1) },
                        colors =
                            NavigationBarItemDefaults.colors(
                                indicatorColor = Color(0xff34472e),
                                selectedIconColor = lime,
                            ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                "Today" -> Today(j, day, { day = it }, { tab = "Foods" })
                "Foods" -> Foods(j, day)
                "Pantry" -> Pantry(j, day)
                "Meals" -> Meals(j, day)
                "Weight" -> WeightScreen(j)
            }
        }
    }
}

@Composable
fun NavGlyph(i: Int, selected: Boolean) {
    Canvas(Modifier.size(22.dp)) {
        val c = if (selected) lime else muted
        val s = size.width
        val stroke = s * .077f
        fun line(x: Float, y: Float, x2: Float, y2: Float) =
            drawLine(
                c,
                Offset(x * s, y * s),
                Offset(x2 * s, y2 * s),
                stroke,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        when (i) {
            0 -> {
                drawCircle(c, s * .36f, style = Stroke(stroke))
                line(.5f, .24f, .5f, .52f)
                line(.5f, .52f, .7f, .61f)
            }
            1 -> {
                drawCircle(c, s * .27f, Offset(s * .43f, s * .43f), style = Stroke(stroke))
                line(.62f, .62f, .88f, .88f)
            }
            2 -> {
                drawRect(
                    c,
                    Offset(s * .18f, s * .2f),
                    androidx.compose.ui.geometry.Size(s * .64f, s * .63f),
                    style = Stroke(stroke),
                )
                line(.2f, .39f, .8f, .39f)
                line(.43f, .52f, .57f, .52f)
            }
            3 -> {
                drawArc(
                    c,
                    0f,
                    180f,
                    false,
                    Offset(s * .1f, s * .16f),
                    androidx.compose.ui.geometry.Size(s * .8f, s * .64f),
                    style = Stroke(stroke),
                )
                line(.1f, .48f, .9f, .48f)
                line(.32f, .83f, .68f, .83f)
                line(.4f, .31f, .48f, .15f)
            }
            else -> {
                line(.13f, .17f, .13f, .85f)
                line(.13f, .85f, .9f, .85f)
                line(.22f, .65f, .43f, .43f)
                line(.43f, .43f, .60f, .54f)
                line(.60f, .54f, .86f, .23f)
            }
        }
    }
}

@Composable
fun Page(title: String, sub: String = "", content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (sub.isNotEmpty())
            Text(
                sub.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = lime,
                letterSpacing = 1.6.sp,
            )
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
        )
        content()
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun CardBox(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun Note(s: String) {
    Text(s, color = muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun Section(s: String) {
    Text(s, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
fun Action(s: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled) { Text(s) }
}

@Composable
fun Link(s: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(s) }
}

@Composable
fun Field(
    label: String,
    value: String,
    change: (String) -> Unit,
    number: Boolean = false,
    secret: Boolean = false,
) {
    OutlinedTextField(
        value,
        change,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(
                keyboardType =
                    if (number) KeyboardType.Decimal
                    else if (secret) KeyboardType.Password else KeyboardType.Text
            ),
        visualTransformation =
            if (secret) PasswordVisualTransformation() else VisualTransformation.None,
    )
}

@Composable
fun Memo(label: String, v: String, change: (String) -> Unit) {
    OutlinedTextField(v, change, Modifier.fillMaxWidth(), label = { Text(label) }, minLines = 2)
}

@Composable
fun Pick(label: String, value: String, options: List<String>, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, enabled = options.isNotEmpty()) {
            Text(if (label.isBlank()) value + " ▾" else label + " · " + value + " ▾")
        }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 330.dp)) {
            options.forEach { item ->
                DropdownMenuItem(
                    { Text(item) },
                    {
                        change(item)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
fun Toggle(text: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Switch(value, change)
    }
}

@Composable
fun Sheet(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = bg) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Link("Close", close)
                }
                HorizontalDivider()
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
fun DateButton(date: String, change: (String) -> Unit) {
    val ctx = LocalContext.current
    OutlinedButton({
        val d = LocalDate.parse(date)
        DatePickerDialog(
                ctx,
                { _, y, m, n -> change(LocalDate.of(y, m + 1, n).toString()) },
                d.year,
                d.monthValue - 1,
                d.dayOfMonth,
            )
            .show()
    }) {
        Text(date)
    }
}

@Composable
fun Today(j: Journal, day: String, changeDay: (String) -> Unit, foods: () -> Unit) {
    val logs by j.entries.collectAsState()
    val goals by j.goals.collectAsState()
    val today = logs.filter { it.day == day }.sortedByDescending { it.time }
    var editGoals by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Entry?>(null) }
    val scope = rememberCoroutineScope()
    val date = LocalDate.parse(day)
    Page(
        if (date == LocalDate.now()) "Today" else "Food diary",
        date.format(DateTimeFormatter.ofPattern("EEEE · MMMM d")),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateButton(day, changeDay)
            Link("Daily goals") { editGoals = true }
        }
        val energy = today.sumOf { it.values[1008] ?: 0.0 }
        val calorieGoal = goals[1008]?.takeIf { it.enabled }
        CardBox {
            Text(
                "ENERGY",
                letterSpacing = 1.6.sp,
                color = lime,
                style = MaterialTheme.typography.labelMedium,
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(fmt(energy), fontSize = 49.sp, fontWeight = FontWeight.Medium)
                Text("  kcal", color = muted, modifier = Modifier.padding(bottom = 7.dp))
            }
            if (calorieGoal != null) {
                LinearProgressIndicator(
                    progress = { (energy / calorieGoal.target).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Note("Daily target " + fmt(calorieGoal.target) + " kcal")
            }
            if (today.any { 1008 !in it.values }) Note("Partial energy total")
            HorizontalDivider()
            Row(Modifier.fillMaxWidth()) {
                listOf(1003, 1005, 1004).forEach { id ->
                    Column(Modifier.weight(1f)) {
                        Text(
                            fmt(today.sumOf { it.values[id] ?: 0.0 }) +
                                " g" +
                                if (today.any { id !in it.values }) "*" else ""
                        )
                        Note(if (id == 1005) "Carbs" else nutrients.first { it.id == id }.name)
                    }
                }
            }
        }
        Action("Log food", foods)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Nutrients", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Link(if (all) "Show goals" else "Show all") { all = !all }
        }
        val list = nutrients.filter { all || goals[it.id]?.enabled == true }
        if (list.isEmpty()) Note("Choose daily goals to follow individual nutrients here.")
        else
            CardBox {
                list.forEach { n ->
                    val g = goals[n.id]?.takeIf { it.enabled }
                    val partial = today.any { n.id !in it.values }
                    Text(
                        n.name +
                            "   " +
                            fmt(today.sumOf { it.values[n.id] ?: 0.0 }) +
                            (g?.let { " / " + fmt(it.target) } ?: "") +
                            " " +
                            n.unit +
                            (if (partial) " · partial" else "")
                    )
                }
            }
        Section("Food log")
        if (today.isEmpty()) Note("Foods and meals logged for this date will appear here.")
        today.forEach { e ->
            CardBox {
                Text(e.name, fontWeight = FontWeight.Medium)
                Note(
                    fmt(e.amount) +
                        " " +
                        e.unit +
                        " · " +
                        (e.values[1008]?.let { fmt(it) + " kcal" } ?: "Energy unknown")
                )
                Link("Remove") { remove = e }
            }
        }
    }
    if (editGoals)
        GoalEditor(goals, { editGoals = false }) {
            j.saveGoals(it)
            editGoals = false
        }
    remove?.let { e ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Remove diary entry?") },
            text = { Text(e.name) },
            confirmButton = {
                Link("Remove") {
                    scope.launch {
                        j.remove("log", e.id)
                        remove = null
                    }
                }
            },
            dismissButton = { Link("Cancel") { remove = null } },
        )
    }
}

@Composable
fun GoalEditor(current: Map<Int, Goal>, close: () -> Unit, save: suspend (Map<Int, Goal>) -> Unit) {
    var g by remember { mutableStateOf(current) }
    var selected by remember { mutableIntStateOf(1008) }
    val n = nutrients.first { it.id == selected }
    val goal = g[selected] ?: Goal()
    val scope = rememberCoroutineScope()
    Sheet("Daily goals", close) {
        Pick("Nutrient", n.name, nutrients.map { it.name }) {
            selected = nutrients.first { n -> n.name == it }.id
        }
        key(selected) {
            var target by remember { mutableStateOf(if (goal.target > 0) fmt(goal.target) else "") }
            fun update(v: Goal) {
                g = g + (selected to v)
            }
            Toggle("Track a daily goal", goal.enabled) { update(goal.copy(enabled = it)) }
            Field(
                "Daily amount (" + n.unit + ")",
                target,
                {
                    target = it
                    update(goal.copy(target = it.toDoubleOrNull() ?: 0.0))
                },
                true,
            )
            Pick("Goal type", goal.type, listOf("Target", "Minimum", "Maximum")) {
                update(goal.copy(type = it))
            }
        }
        Section("Enabled goals")
        g.filterValues { it.enabled }
            .forEach { (id, v) ->
                val item = nutrients.first { it.id == id }
                Text(item.name + " · " + fmt(v.target) + " " + item.unit + " · " + v.type)
            }
        val valid = g.values.all { !it.enabled || it.target.isFinite() && it.target > 0 }
        if (!valid) Note("Enter a positive amount for each enabled goal.")
        Action("Save goals", { scope.launch { save(g) } }, valid)
    }
}
