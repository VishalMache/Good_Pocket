package com.runway.app.ui

import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.core.Rollover
import com.runway.core.Money
import com.runway.core.Snapshot
import com.runway.core.TxnType
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DayStyle
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Every animation here runs once and is read only while drawing, so no screen is rebuilt per frame
 * and nothing keeps the phone busy after it has finished.
 */

/** 0 to 1, the first time a block is seen. Scrolling back does not replay it. */
@Composable
private fun once(millis: Int): Animatable<Float, *> {
    var done by rememberSaveable { mutableStateOf(false) }
    val value = remember { Animatable(if (done) 1f else 0f) }
    LaunchedEffect(Unit) {
        value.animateTo(1f, tween(millis, easing = FastOutSlowInEasing))
        done = true
    }
    return value
}

/** A ring of ticks showing how much of today is left. They light one after another; a tap plays it again. */
@Composable
fun TickDial(share: Float, modifier: Modifier = Modifier) {
    val sweep = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(share) { sweep.animateTo(share, tween(1100, easing = FastOutSlowInEasing)) }
    Box(
        modifier.clip(CircleShape).clickable(onClickLabel = "Play again") {
            scope.launch {
                sweep.snapTo(0f)
                sweep.animateTo(share, tween(1100, easing = FastOutSlowInEasing))
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val ticks = 40
            val lit = sweep.value * ticks
            val outer = size.minDimension / 2f
            val length = 10.dp.toPx()
            for (i in 0 until ticks) {
                val angle = Math.toRadians(-90.0 + i * 360.0 / ticks)
                val on = i < lit
                // The leading tick stands taller, like the hand of a clock.
                val head = on && i + 1 >= lit
                val from = outer - if (head) length * 1.5f else length
                val dx = cos(angle).toFloat()
                val dy = sin(angle).toFloat()
                drawLine(
                    Color.White.copy(alpha = if (on) 1f else 0.2f),
                    Offset(center.x + from * dx, center.y + from * dy),
                    Offset(center.x + outer * dx, center.y + outer * dy),
                    strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round,
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${(share * 100).roundToInt()}%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Muted("left")
        }
    }
}

/** Seven days of spending as one line. Tap or slide along it to read a day. */
@Composable
fun WeekSection(state: AppState, go: (String) -> Unit) {
    val days = remember(state.today) { (6 downTo 0).map { state.today.minusDays(it.toLong()) } }
    val byDay = remember(state.txns, state.today) { state.txns.filter { it.type == TxnType.EXPENSE }.groupBy { it.date } }
    // Payments from the jar are listed for the day but not counted against its limit.
    val spent = days.map { day -> byDay[day]?.filter { !it.fromSaved && !it.fromReserve }?.sumOf { it.amount } ?: 0L }
    val limit = state.dayWorth
    var picked by rememberSaveable { mutableStateOf(6) }
    val reveal = once(900)
    // The marker glides between days; it is read only while drawing.
    val marker = remember { Animatable(picked.toFloat()) }
    LaunchedEffect(picked) { marker.animateTo(picked.toFloat(), tween(250, easing = FastOutSlowInEasing)) }
    val top = maxOf(spent.maxOrNull() ?: 0L, limit, 1L) * 1.15f
    val total = spent.sum()

    val calm = MaterialTheme.colorScheme.primary
    val over = pocket.warning
    val surface = MaterialTheme.colorScheme.surfaceContainerLow
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    Section("Last 7 days", action = "All activity", onAction = { go("activity") }) {
        Row(Modifier.padding(top = 10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(Money.format(total), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Muted("this week · ${Money.format(total / 700 * 100)} a day")
            }
            if (limit > 0) {
                Column(horizontalAlignment = Alignment.End) {
                    Text("${spent.count { it <= limit }}/7", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = calm)
                    Muted("days within limit")
                }
            }
        }

        Canvas(
            Modifier.fillMaxWidth().height(140.dp).padding(top = 14.dp)
                .pointerInput(Unit) { detectTapGestures { picked = (it.x / size.width * 7).toInt().coerceIn(0, 6) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ -> picked = (change.position.x / size.width * 7).toInt().coerceIn(0, 6) }
                },
        ) {
            val cell = size.width / 7f
            val floor = size.height - 6.dp.toPx()
            fun x(i: Float) = cell * (i + 0.5f)
            fun y(amount: Long) = floor - (floor - 6.dp.toPx()) * (amount / top)
            val points = spent.mapIndexed { i, amount -> Offset(x(i.toFloat()), y(amount)) }
            // Flat handles keep the curve from dipping below a day with nothing spent.
            val line = Path().apply {
                moveTo(points[0].x, points[0].y)
                for (i in 1 until points.size) {
                    val from = points[i - 1]
                    val to = points[i]
                    cubicTo(from.x + cell / 2f, from.y, to.x - cell / 2f, to.y, to.x, to.y)
                }
            }
            val fill = Path().apply {
                addPath(line)
                lineTo(points.last().x, floor)
                lineTo(points.first().x, floor)
                close()
            }
            drawLine(quiet.copy(alpha = 0.18f), Offset(0f, floor), Offset(size.width, floor), 1.dp.toPx())
            if (limit > 0) {
                drawLine(
                    quiet.copy(alpha = 0.55f), Offset(0f, y(limit)), Offset(size.width, y(limit)), 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                )
            }
            val at = x(marker.value)
            drawLine(calm.copy(alpha = 0.3f), Offset(at, 0f), Offset(at, floor), 2.dp.toPx(), StrokeCap.Round)
            // The line draws itself from left to right.
            clipRect(right = size.width * reveal.value) {
                drawPath(fill, Brush.verticalGradient(listOf(calm.copy(alpha = 0.28f), calm.copy(alpha = 0.02f))))
                drawPath(line, calm, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                points.forEachIndexed { i, point ->
                    val ink = if (limit > 0 && spent[i] > limit) over else calm
                    val big = i == picked
                    drawCircle(ink, if (big) 7.dp.toPx() else 4.dp.toPx(), point)
                    drawCircle(surface, if (big) 3.dp.toPx() else 2.dp.toPx(), point)
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp)) {
            days.forEachIndexed { i, date ->
                val on = i == picked
                Column(
                    Modifier.weight(1f).padding(horizontal = 2.dp).clip(MaterialTheme.shapes.medium)
                        .background(if (on) calm else Color.Transparent)
                        .clickable { picked = i }.padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val ink = if (on) MaterialTheme.colorScheme.onPrimary else quiet
                    Text(date.dayOfWeek.getDisplayName(DayStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1)
                    Text(
                        date.dayOfMonth.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                        color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        Rule()
        val day = days[picked]
        val value = spent[picked]
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${Money.format(value)} spent ${dayInSentence(day, state.today)}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (limit > 0 && value > 0) {
                val gap = limit - value
                val ink = if (gap >= 0) calm else over
                Text(
                    if (gap >= 0) "${Money.format(gap)} under" else "${Money.format(-gap)} over",
                    Modifier.clip(CircleShape).background(ink.copy(alpha = 0.13f)).padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium, color = ink,
                )
            }
        }
        val list = byDay[day].orEmpty().sortedByDescending { it.at }
        list.take(3).forEach { txn -> TxnRow(txn, state, showDay = false) { go("add?txnId=${txn.id}") } }
        if (list.size > 3) Muted("and ${list.size - 3} more in All activity", Modifier.padding(bottom = 8.dp))
        if (list.isEmpty()) Muted("No spends recorded.", Modifier.padding(vertical = 8.dp))
        if (limit > 0) Muted("Dashed line: daily limit ${Money.format(limit)}", Modifier.padding(bottom = 6.dp))
    }
}

/** This month's spending as a ring, one arc per category. Tap a row to pick it out. */
@Composable
fun MonthCategories(state: AppState) {
    val month = state.today.withDayOfMonth(1)
    val totals = remember(state.txns, month) {
        state.txns.filter { it.type == TxnType.EXPENSE && !it.date.isBefore(month) }
            .groupBy { it.category ?: "Other" }
            .map { (name, list) -> name to list.sumOf { it.amount } }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
    }
    val total = totals.sumOf { it.second }
    if (total <= 0) return
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val draw = once(1000)
    val colors = totals.map { categoryColor(it.first.takeIf { name -> name != "Other" }) }
    val chosen = totals.firstOrNull { it.first == picked }

    Section("${state.today.format(DateTimeFormatter.ofPattern("MMMM"))} by category") {
        Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize()) {
                    val wide = 22.dp.toPx()
                    val thin = 16.dp.toPx()
                    val gap = if (totals.size > 1) 2.5f else 0f
                    val box = Size(size.width - wide, size.height - wide)
                    val corner = Offset(wide / 2f, wide / 2f)
                    val reach = 360f * draw.value
                    var start = 0f
                    totals.forEachIndexed { i, (name, amount) ->
                        val arc = 360f * amount / total
                        val shown = minOf(arc, reach - start) - gap
                        if (shown > 0f) {
                            val faded = chosen != null && name != picked
                            drawArc(
                                colors[i].copy(alpha = if (faded) 0.25f else 1f),
                                -90f + start, shown, false, corner, box,
                                style = Stroke(if (name == picked) wide else thin),
                            )
                        }
                        start += arc
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Money.format(chosen?.second ?: total), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                    Muted(chosen?.first ?: "this month")
                }
            }
        }
        totals.forEachIndexed { i, (name, amount) ->
            val share = amount.toFloat() / total
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .clickable { picked = if (picked == name) null else name }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(categoryIcon(name) ?: Ic.MoreHoriz, colors[i])
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Row {
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Muted("${(share * 100).roundToInt()}%")
                    }
                    Box(
                        Modifier.padding(top = 6.dp).fillMaxWidth().height(5.dp).clip(CircleShape).drawBehind {
                            drawRect(colors[i].copy(alpha = 0.16f))
                            drawRect(colors[i], size = Size(size.width * share * draw.value, size.height))
                        },
                    )
                }
                Text(Money.format(amount), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

/**
 * Unspent money as ten coins. With a goal, each coin is a tenth of it; without one, a day's limit.
 * Collected coins drop into place, and the ones today could add are outlined.
 */
@Composable
fun LeftoverJar(state: AppState, snapshot: Snapshot, go: (String) -> Unit, onJar: (Boolean) -> Unit) {
    val config = state.config ?: return
    val collecting = config.rollover == Rollover.SAVE
    var emptying by remember { mutableStateOf(false) }
    val tonight = snapshot.leftToday.coerceAtLeast(0)
    val target = config.goalTarget
    val coin = if (target > 0) target / 10 else snapshot.todayAllowance
    val filled = if (collecting && coin > 0) (snapshot.saved.toFloat() / coin).coerceIn(0f, 10f) else 0f
    val coming = if (collecting && coin > 0) ((snapshot.saved + tonight).toFloat() / coin).coerceIn(0f, 10f) else 0f
    val drop = once(1200)
    val gold = if (pocket.dark) Color(0xFFE8C35A) else Color(0xFFD9A21B)
    val hole = MaterialTheme.colorScheme.surfaceVariant

    Section("Leftover jar", action = if (collecting) "Edit goal" else null, onAction = { go("setup?mode=EDIT") }) {
        Column(Modifier.padding(top = 10.dp)) {
            if (collecting) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(Money.format(animatedAmount(snapshot.saved)), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Muted(config.goalName.ifBlank { "Saved from your daily limits" })
                    }
                    if (target > 0) Muted("of ${Money.format(target)}")
                }
            } else {
                Text("Keep what you don't spend", style = MaterialTheme.typography.titleMedium)
                Muted(
                    if (tonight > 0) "Today's unspent ${Money.format(tonight)} would raise your coming days. Collect it here instead."
                    else "Unspent money raises your coming days. Collect it here instead.",
                )
            }
            Canvas(Modifier.fillMaxWidth().padding(vertical = 14.dp).height(40.dp)) {
                val cell = size.width / 10f
                val radius = minOf(cell * 0.4f, 14.dp.toPx())
                for (i in 0 until 10) {
                    val spot = Offset(cell * (i + 0.5f), size.height - radius - 1.dp.toPx())
                    drawCircle(hole, radius, spot)
                    val part = (filled - i).coerceIn(0f, 1f)
                    val fall = ((drop.value * 2f) - i * 0.1f).coerceIn(0f, 1f)
                    if (part > 0f && fall > 0f) {
                        // A coin falls from above and settles; a part coin is smaller.
                        val at = Offset(spot.x, spot.y - (1f - fall) * 24.dp.toPx())
                        val grown = radius * (0.45f + 0.55f * part)
                        drawCircle(gold.copy(alpha = fall), grown, at)
                        drawCircle(Color.White.copy(alpha = 0.55f * fall), grown * 0.6f, at, style = Stroke(1.5.dp.toPx()))
                    } else if (coming > i) {
                        drawCircle(
                            gold, radius - 1.dp.toPx(), spot,
                            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                        )
                    }
                }
            }
            if (collecting && tonight > 0) {
                Text(
                    "+${Money.format(tonight)} goes in tonight if you don't spend it",
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(pocket.positive.copy(alpha = 0.11f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium, color = pocket.positive, textAlign = TextAlign.Center,
                )
            }
            if (coin > 0 && collecting) {
                Muted(
                    if (target <= 0) "Each coin is a day's limit." else if (snapshot.saved >= target) "Goal reached." else "${Money.format(target - snapshot.saved)} to go.",
                    Modifier.padding(top = 8.dp),
                )
            }
        }
        if (collecting) {
            TextButton({ emptying = true }) { Text("Use jar money") }
        } else {
            TextButton({ onJar(true) }) { Text("Start collecting leftovers") }
        }
    }
    if (emptying) {
        AlertDialog(
            onDismissRequest = { emptying = false },
            title = { Text("Use your jar money?") },
            text = {
                Text(
                    "${Money.format(snapshot.saved)} goes back into what you can spend, and the jar stops collecting. " +
                        "You can start collecting again any time.",
                )
            },
            confirmButton = { TextButton({ emptying = false; onJar(false) }) { Text("Use it") } },
            dismissButton = { TextButton({ emptying = false }) { Text("Keep saving") } },
        )
    }
}
