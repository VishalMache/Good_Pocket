package com.runway.app.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.runway.app.MainActivity
import com.runway.app.RunwayApp
import com.runway.app.data.AppState
import com.runway.app.ui.DarkColors
import com.runway.app.ui.LightColors
import com.runway.core.Money
import kotlinx.coroutines.flow.first
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DayStyle
import java.util.Locale
import kotlin.math.abs

/**
 * Small: the dial and the number. Wide: the dial, the number, a line about how the day is going and quick
 * "can I afford it" checks. Tall and wide: also the last seven days and what is coming up.
 */
class DailyWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(
        setOf(DpSize(110.dp, 110.dp), DpSize(110.dp, 230.dp), DpSize(250.dp, 110.dp), DpSize(250.dp, 230.dp)),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repository = (context.applicationContext as RunwayApp).repository
        repository.refreshDate()
        val first = repository.state.first()

        fun open(route: String) = actionStartActivity(
            Intent(context, MainActivity::class.java)
                .setAction(route)
                .putExtra(MainActivity.EXTRA_ROUTE, route)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )

        provideContent {
            val state by repository.state.collectAsState(first)
            val size = LocalSize.current
            val wide = size.width >= 200.dp
            val tall = size.height >= 170.dp
            val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val scheme = if (dark) DarkColors else LightColors
            GlanceTheme(colors = ColorProviders(light = LightColors, dark = DarkColors)) {
                Box(
                    modifier = GlanceModifier.fillMaxSize()
                        .background(GlanceTheme.colors.widgetBackground)
                        .cornerRadius(16.dp)
                        .clickable(open("home")),
                ) {
                    val snapshot = state.snapshot
                    when {
                        snapshot == null -> Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Open GoPo to set up", style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
                        }
                        wide -> Wide(context, state, tall, scheme.primary, scheme.error, scheme.tertiary, scheme.outlineVariant, scheme.outline, ::open)
                        else -> Small(context, state, tall, scheme.primary, scheme.error, scheme.tertiary, scheme.outlineVariant, ::open)
                    }
                }
            }
        }
    }
}

// ---- what the widget says ----

private data class Gauge(val share: Float, val colour: Color, val bigText: String, val smallText: String, val over: Boolean)

/** The dial's fill, and the number in its middle. */
private fun gauge(state: AppState, primary: Color, error: Color, warning: Color): Gauge {
    val s = state.snapshot!!
    val runway = state.runway
    if (runway != null) {
        val days = runway.days
        return Gauge(
            share = ((days ?: 60).coerceAtMost(60)) / 60f,
            colour = if ((days ?: 99) < 10) warning else primary,
            bigText = days?.let { "$it" } ?: "—",
            smallText = if (days == 1) "day left" else "days left",
            over = false,
        )
    }
    val over = s.leftToday < 0
    val share = if (s.todayAllowance > 0) (s.leftToday.coerceAtLeast(0).toFloat() / s.todayAllowance).coerceIn(0f, 1f) else 0f
    return Gauge(
        share = if (over) 1f else share,
        colour = when {
            over -> error
            share < 0.25f -> warning
            else -> primary
        },
        bigText = Money.format(abs(s.leftToday)),
        smallText = if (over) "over today" else "left today",
        over = over,
    )
}

/** One honest line about how things stand, most pressing first. */
private fun statusLine(state: AppState): String {
    val s = state.snapshot!!
    state.runway?.let { r ->
        return r.until?.format(DateTimeFormatter.ofPattern("d MMM"))?.let { "Money lasts until $it" } ?: "Add a spend to see how long it lasts"
    }
    state.projection?.runsOutOn?.let { return "At this pace, free money runs out ${it.format(DateTimeFormatter.ofPattern("d MMM"))}" }
    val bill = state.bills.minByOrNull { it.date }
    if (bill != null) {
        val days = java.time.temporal.ChronoUnit.DAYS.between(state.today, bill.date)
        if (days in 0..3) return "${bill.name} ${Money.format(bill.amount)} " + if (days == 0L) "is due today" else "is due in $days ${if (days == 1L) "day" else "days"}"
    }
    return when {
        s.leftToday < 0 -> "Tomorrow starts at ${Money.format(s.tomorrowAllowance)}"
        s.spentToday == 0L -> "Nothing spent yet today"
        else -> "${Money.format(s.spentToday)} spent · ${state.daysLabel} to payday"
    }
}

/** Three amounts around the point where "yes" turns into "no", so each check tells you something. */
private fun checks(left: Long): List<Long> {
    val steps = listOf(5_000L, 10_000L, 20_000L, 50_000L, 100_000L, 200_000L, 500_000L)
    val cross = steps.indexOfFirst { it > left }.let { if (it < 0) steps.size - 1 else it }
    val start = (cross - 1).coerceIn(0, steps.size - 3)
    return steps.subList(start, start + 3)
}

private fun weekValues(state: AppState): List<Long> {
    val spend = state.txns.filter { it.type == com.runway.core.TxnType.EXPENSE && !it.fromSaved && !it.fromReserve }.groupBy { it.date }
    return (6 downTo 0).map { back -> spend[state.today.minusDays(back.toLong())]?.sumOf { it.amount } ?: 0L }
}

// ---- layouts ----

@androidx.compose.runtime.Composable
private fun Small(
    context: Context,
    state: AppState,
    tall: Boolean,
    primary: Color,
    error: Color,
    warning: Color,
    track: Color,
    open: (String) -> androidx.glance.action.Action,
) {
    val g = gauge(state, primary, error, warning)
    val ring = remember(g.share, g.colour, track) { WidgetArt.ticks(context, 104, g.share, g.colour.toArgb(), track.toArgb()) }
    Column(GlanceModifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        Dial(ring, g, 96)
        if (tall) {
            Spacer(GlanceModifier.height(10.dp))
            AddButton(open("add?type=EXPENSE"))
        }
    }
}

@androidx.compose.runtime.Composable
private fun Wide(
    context: Context,
    state: AppState,
    tall: Boolean,
    primary: Color,
    error: Color,
    warning: Color,
    track: Color,
    quiet: Color,
    open: (String) -> androidx.glance.action.Action,
) {
    val s = state.snapshot!!
    val g = gauge(state, primary, error, warning)
    val ring = remember(g.share, g.colour, track) { WidgetArt.ticks(context, 104, g.share, g.colour.toArgb(), track.toArgb()) }
    val muted = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)
    val width = LocalSize.current.width

    Column(GlanceModifier.fillMaxSize().padding(12.dp)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Dial(ring, g, 96)
            Spacer(GlanceModifier.width(14.dp))
            Column(GlanceModifier.defaultWeight()) {
                Text(
                    if (state.runway != null) "Your money" else if (g.over) "Over today by" else "Safe to spend today",
                    style = muted,
                    maxLines = 1,
                )
                Text(
                    if (state.runway != null) g.bigText + " " + g.smallText else Money.format(abs(s.leftToday)),
                    style = TextStyle(
                        color = if (g.over) GlanceTheme.colors.error else GlanceTheme.colors.onSurface,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    statusLine(state),
                    style = TextStyle(color = if (g.over) GlanceTheme.colors.error else GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                    maxLines = 2,
                )
            }
        }
        Spacer(GlanceModifier.height(8.dp))

        if (tall) {
            Text("Last 7 days", style = muted)
            val days = remember(state.today) { (6 downTo 0).map { state.today.minusDays(it.toLong()) } }
            val values = remember(state.txns, state.today) { weekValues(state) }
            val barsWidth = (width.value - 24).toInt().coerceIn(120, 360)
            val bars = remember(values, s.todayAllowance, primary, error, quiet) {
                WidgetArt.week(
                    context, barsWidth, 44, values, state.dayWorth,
                    primary.toArgb(), primary.copy(alpha = 0.35f).toArgb(), error.toArgb(), quiet.toArgb(),
                )
            }
            Image(
                ImageProvider(bars),
                contentDescription = "Spending over the last seven days",
                modifier = GlanceModifier.fillMaxWidth().height(44.dp),
                contentScale = ContentScale.FillBounds,
            )
            Row(GlanceModifier.fillMaxWidth()) {
                days.forEachIndexed { i, day ->
                    Text(
                        day.dayOfWeek.getDisplayName(DayStyle.NARROW, Locale.getDefault()),
                        modifier = GlanceModifier.defaultWeight(),
                        style = TextStyle(
                            color = if (i == days.lastIndex) GlanceTheme.colors.onSurface else GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 10.sp,
                            fontWeight = if (i == days.lastIndex) FontWeight.Bold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                        ),
                    )
                }
            }
            Spacer(GlanceModifier.height(8.dp))
            Facts(state, s.tomorrowAllowance)
            Spacer(GlanceModifier.defaultWeight())
        } else {
            Spacer(GlanceModifier.defaultWeight())
        }

        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (state.runway == null) {
                checks(s.leftToday).forEach { amount ->
                    val fits = amount <= s.leftToday
                    Text(
                        (if (fits) "✓ " else "✕ ") + Money.format(amount),
                        style = TextStyle(color = if (fits) GlanceTheme.colors.primary else GlanceTheme.colors.error, fontSize = 12.sp),
                        modifier = GlanceModifier
                            .background(GlanceTheme.colors.surfaceVariant)
                            .cornerRadius(8.dp)
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                            .clickable(open("afford?amount=$amount")),
                    )
                    Spacer(GlanceModifier.width(6.dp))
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            Text(
                "Scan",
                style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                modifier = GlanceModifier.padding(horizontal = 8.dp, vertical = 5.dp).clickable(open("scan")),
            )
            AddButton(open("add?type=EXPENSE"))
        }
    }
}

/** The dial with its number in the middle. */
@androidx.compose.runtime.Composable
private fun Dial(ring: android.graphics.Bitmap, g: Gauge, sizeDp: Int) {
    Box(GlanceModifier.size(sizeDp.dp), contentAlignment = Alignment.Center) {
        Image(ImageProvider(ring), contentDescription = null, modifier = GlanceModifier.size(sizeDp.dp), contentScale = ContentScale.Fit)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                g.bigText,
                style = TextStyle(
                    color = if (g.over) GlanceTheme.colors.error else GlanceTheme.colors.onSurface,
                    fontSize = if (g.bigText.length > 6) 15.sp else 19.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
            )
            Text(g.smallText, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 10.sp, textAlign = TextAlign.Center), maxLines = 1)
        }
    }
}

@androidx.compose.runtime.Composable
private fun AddButton(onClick: androidx.glance.action.Action) {
    Text(
        "+ Add spend",
        style = TextStyle(color = GlanceTheme.colors.onPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium),
        modifier = GlanceModifier
            .background(GlanceTheme.colors.primary)
            .cornerRadius(10.dp)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .clickable(onClick),
    )
}

/** Up to three things worth knowing: tomorrow, the next bill, saved money, and what friends owe. */
@androidx.compose.runtime.Composable
private fun Facts(state: AppState, tomorrow: Long) {
    val s = state.snapshot!!
    val facts = buildList {
        if (state.runway == null) add("Tomorrow" to Money.format(tomorrow))
        state.bills.minByOrNull { it.date }?.let { add(it.name to Money.format(it.amount) + " · " + it.date.format(DateTimeFormatter.ofPattern("d MMM"))) }
        if (s.saved > 0) add((state.config?.goalName?.ifBlank { null } ?: "Saved") to Money.format(s.saved))
        val owed = state.owed.values.sum()
        if (owed > 0) add("Owed to you" to Money.format(owed))
    }.take(3)
    if (facts.isEmpty()) return
    Row(GlanceModifier.fillMaxWidth()) {
        facts.forEach { (label, value) ->
            Column(GlanceModifier.defaultWeight()) {
                Text(label, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 10.sp), maxLines = 1)
                Text(value, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            }
        }
    }
}

class DailyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DailyWidget()
}
