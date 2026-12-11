package com.runway.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import com.runway.core.Money
import com.runway.app.data.Txn
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.runway.app.widget.DailyWidgetReceiver

/** What the phone currently allows. Re-read every time the app comes back to the front. */
data class Access(
    val trackingSupported: Boolean = true,
    val tracking: Boolean = false,
    val notifications: Boolean = false,
    val unrestrictedBattery: Boolean = false,
    val widget: Boolean = false,
) {
    companion object {
        fun widgetAdded(context: Context) = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, DailyWidgetReceiver::class.java)).isNotEmpty()

        fun batteryUnrestricted(context: Context) =
            context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    }
}

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: android.content.ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}

private fun Context.appInfo() =
    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

/** One place that gets everything working, with each step showing whether it is done. */
@Composable
fun TrackingScreen(
    access: Access,
    lastNoticed: Txn?,
    askNotifications: () -> Unit,
    go: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    SubScreen("Automatic tracking", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val steps = listOfNotNull(
                access.tracking.takeIf { access.trackingSupported },
                access.notifications, access.unrestrictedBattery, access.widget,
            )
            val done = steps.count { it }
            Headline {
                Eyebrow(if (done == steps.size) "All set" else "Setup")
                Text("$done of ${steps.size} done", style = MaterialTheme.typography.displaySmall)
                Bar(
                    done.toLong(), steps.size.toLong(), Modifier.padding(vertical = 10.dp),
                )
                Text(
                    "GoPo reads payment and bank messages as they arrive. What it reads is worked out on your phone and stays there.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (access.trackingSupported && access.tracking) {
                Panel {
                    Text("Last payment noticed", style = MaterialTheme.typography.titleMedium)
                    if (lastNoticed == null) {
                        Muted("None yet. If you've paid by UPI since switching this on and nothing shows, check the steps below.")
                    } else {
                        val ago = java.time.Duration.between(java.time.Instant.ofEpochMilli(lastNoticed.at), java.time.Instant.now())
                        Text(
                            "${Money.format(lastNoticed.amount)} · ${lastNoticed.merchantName ?: "Payment"}",
                            Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Muted(
                            when {
                                ago.toMinutes() < 2 -> "Just now"
                                ago.toHours() < 1 -> "${ago.toMinutes()} minutes ago"
                                ago.toDays() < 1 -> "${ago.toHours()} hours ago"
                                else -> "${ago.toDays()} days ago"
                            },
                        )
                    }
                    Muted(
                        "A payment GoPo misses makes your number look safer than it is. If alerts stop, check balances on the Home screen.",
                        Modifier.padding(top = 8.dp),
                    )
                }
            }
            if (!access.trackingSupported) {
                Panel { Text("This copy of GoPo was built without automatic tracking. Install the full version to use it.") }
            } else {
                Step(Ic.NotificationsActive, "Read payment messages", access.tracking) {
                    Muted("Find GoPo in the list and allow it.")
                    Button({ context.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { Text("Open the list") }
                    if (!access.tracking) {
                        Muted("Switch greyed out? Tap it once, then open App info, tap ⋮ and choose “Allow restricted settings”.")
                        TextButton({ context.appInfo() }) { Text("Open App info") }
                    }
                }
            }
            Step(Ic.Notifications, "Show notifications", access.notifications) {
                Muted("Needed to tell you what's left after each payment.")
                Button(askNotifications) { Text("Allow") }
            }
            Step(Ic.BatteryChargingFull, "Keep running in the background", access.unrestrictedBattery) {
                Muted("Some phones stop apps to save battery, and payments get missed. In App info, open Battery usage and allow background activity. Turn on Auto launch if you see it.")
                OutlinedButton({ context.appInfo() }) { Text("Open App info") }
            }
            Step(Ic.Widgets, "Today's number on your home screen", access.widget) {
                Muted("See it without opening the app.")
                OutlinedButton({
                    val manager = AppWidgetManager.getInstance(context)
                    val widget = ComponentName(context, DailyWidgetReceiver::class.java)
                    if (!manager.isRequestPinAppWidgetSupported || !manager.requestPinAppWidget(widget, null, null)) {
                        Toast.makeText(context, "Long-press your home screen, then Widgets, then GoPo.", Toast.LENGTH_LONG).show()
                    }
                }) { Text("Add widget") }
                Muted("Nothing happened? Long-press your home screen → Widgets → GoPo.")
            }
            Panel {
                MenuRow(Ic.NotificationsActive, "Apps GoPo reads", "Add your bank's app") { go("sources") }
            }
            Section("What stays on your phone, and what leaves it") {
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Stays on your phone, always", style = MaterialTheme.typography.titleSmall)
                    Muted("Your payments, balances, goals and people. The messages GoPo reads are used to record a payment and then dropped. Anything that mentions an OTP, PIN or password is ignored. Pictures from the camera are never saved.")
                    Text("Leaves your phone only if you sign in and use these", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                    Muted("Split groups: names, phone numbers, UPI IDs and the bills you add. Live status: the one message you choose. Ask GoPo: totals only, no names or transactions.")
                    Muted("Without an account nothing is sent anywhere.")
                }
            }
        }
    }
}

@Composable
private fun Step(icon: ImageVector, title: String, done: Boolean, content: @Composable () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(if (done) Ic.Check else icon, if (done) pocket.positive else pocket.warning)
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (done) Muted("Done")
            }
        }
        if (!done) {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
        }
    }
}
