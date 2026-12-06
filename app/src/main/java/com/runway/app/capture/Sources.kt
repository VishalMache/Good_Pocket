package com.runway.app.capture

import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.runway.core.PaymentParser
import com.runway.core.SourceKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class InstalledApp(val packageName: String, val label: String)

/** Which apps Tuckday reads: the known ones, the phone's SMS app, and any the user adds. */
class Sources(private val context: Context) {
    private val prefs = context.getSharedPreferences("sources", Context.MODE_PRIVATE)
    private val _added = MutableStateFlow(prefs.getStringSet(KEY, emptySet()).orEmpty().toSet())
    val added: StateFlow<Set<String>> = _added

    fun kindOf(packageName: String): SourceKind? {
        if (packageName == context.packageName) return null
        PaymentParser.kindOf(packageName)?.let { return it }
        // Phone makers ship their own SMS apps.
        if (packageName == Telephony.Sms.getDefaultSmsPackage(context)) return SourceKind.MESSAGING
        return SourceKind.PAYMENT_APP.takeIf { packageName in _added.value }
    }

    fun set(packageName: String, watched: Boolean) {
        val next = if (watched) _added.value + packageName else _added.value - packageName
        prefs.edit().putStringSet(KEY, next).apply()
        _added.value = next
    }

    /** Apps with a launcher icon, for choosing a bank app. */
    fun installedApps(): List<InstalledApp> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val packages = context.packageManager
        return packages.queryIntentActivities(launcher, 0)
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(packages).toString()) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    private companion object {
        const val KEY = "added"
    }
}
