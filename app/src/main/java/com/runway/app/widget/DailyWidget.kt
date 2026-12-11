package com.runway.app.widget

import androidx.glance.layout.Row
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.runway.app.MainActivity
import com.runway.app.RunwayApp
import com.runway.app.ui.DarkColors
import com.runway.app.ui.LightColors
import com.runway.core.Money
import kotlinx.coroutines.flow.first
import kotlin.math.abs

class DailyWidget : GlanceAppWidget() {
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
            val snapshot = state.snapshot
            GlanceTheme(colors = ColorProviders(light = LightColors, dark = DarkColors)) {
                Column(
                    modifier = GlanceModifier.fillMaxSize()
                        .background(GlanceTheme.colors.widgetBackground)
                        .cornerRadius(20.dp)
                        .padding(12.dp)
                        .clickable(open("home")),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val muted = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)
                    if (snapshot == null) {
                        Text("Open GoPo to set up", style = muted)
                    } else if (state.runway != null) {
                        val runway = state.runway!!
                        Text("Money lasts until", style = muted)
                        Text(
                            runway.until?.format(java.time.format.DateTimeFormatter.ofPattern("d MMM")) ?: "—",
                            style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 28.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                        Text(runway.days?.let { "$it days" } ?: "Add a spend", style = muted)
                    } else {
                        val over = snapshot.leftToday < 0
                        Text(if (over) "Over today by" else "Left today", style = muted)
                        Text(
                            Money.format(abs(snapshot.leftToday)),
                            style = TextStyle(
                                color = if (over) GlanceTheme.colors.error else GlanceTheme.colors.primary,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            maxLines = 1,
                        )
                        Text("${state.daysLabel} to go", style = muted)
                        Spacer(GlanceModifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            listOf(10000L, 50000L, 100000L).forEach { amt ->
                                val fits = amt <= snapshot.leftToday
                                Text(
                                    (if (fits) "✓ " else "✕ ") + Money.format(amt),
                                    style = TextStyle(
                                        color = if (fits) GlanceTheme.colors.primary else GlanceTheme.colors.error,
                                        fontSize = 12.sp,
                                    ),
                                    modifier = GlanceModifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                        .clickable(open("afford?amount=$amt")),
                                )
                            }
                        }
                        Text(
                            "Can I afford?",
                            style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            modifier = GlanceModifier.padding(bottom = 6.dp).clickable(open("afford")),
                        )
                        Text(
                            "+ Add spend",
                            style = TextStyle(color = GlanceTheme.colors.onPrimaryContainer, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                            modifier = GlanceModifier
                                .background(GlanceTheme.colors.primaryContainer)
                                .cornerRadius(16.dp)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .clickable(open("add?type=EXPENSE")),
                        )
                    }
                }
            }
        }
    }
}

class DailyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DailyWidget()
}
