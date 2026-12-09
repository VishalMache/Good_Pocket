package com.runway.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.core.Money
import com.runway.core.Statement
import com.runway.core.StatementRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private const val BIGGEST_FILE = 2_000_000
private val fullDate = DateTimeFormatter.ofPattern("d MMM yyyy")

/** Pick a CSV statement, see what would be added, then confirm. */
@Composable
fun ImportScreen(state: AppState, onImport: suspend (List<StatementRow>) -> Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<StatementRow>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val cutoff = state.importCutoff ?: return

    fun read(uri: Uri) = scope.launch {
        busy = true
        message = null
        rows = null
        val found = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val bytes = ByteArray(BIGGEST_FILE + 1)
                    var size = 0
                    while (size < bytes.size) {
                        val n = input.read(bytes, size, bytes.size - size)
                        if (n < 0) break
                        size += n
                    }
                    if (size > BIGGEST_FILE) null else Statement.parse(String(bytes, 0, size, Charsets.UTF_8))
                }
            }.getOrNull()
        }
        busy = false
        if (found.isNullOrEmpty()) {
            message = "Couldn't read any transactions. The file must be a CSV (not PDF or Excel) under 2 MB, " +
                "with date, description and amount columns."
        } else {
            rows = found
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) read(uri)
    }
    val usable = rows.orEmpty().filter { it.date.isBefore(cutoff) }.sortedByDescending { it.date }

    SubScreen("Import history", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Muted(
                "Download your statement from your bank as a CSV file. Only entries before ${cutoff.format(fullDate)} " +
                    "are added, and today's balance stays the same. The file is read on this phone.",
            )
            SoftButton(if (busy) "Reading..." else "Choose CSV file") { if (!busy) pick.launch(arrayOf("*/*")) }
            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

            val all = rows
            if (all != null) {
                Section("Found") {
                    Line("Entries in the file", all.size.toString())
                    Line("Will be added", usable.size.toString(), strong = true)
                    Line("Money out", Money.format(usable.filter { it.amount < 0 }.sumOf { -it.amount }))
                    Line("Money in", Money.format(usable.filter { it.amount > 0 }.sumOf { it.amount }))
                }
                if (usable.isNotEmpty()) {
                    Section("Check a few") {
                        usable.take(8).forEachIndexed { index, row ->
                            if (index > 0) InsetDivider()
                            Column(Modifier.padding(vertical = 6.dp)) {
                                Line((if (row.amount < 0) "Out " else "In ") + Money.format(abs(row.amount)), row.date.format(fullDate))
                                Muted(row.description.take(80))
                            }
                        }
                    }
                    Muted("If in and out look swapped, don't import. Deleting an imported entry later changes your current balance.")
                    PrimaryButton("Add ${usable.size} entries", enabled = !busy) {
                        busy = true
                        scope.launch {
                            // Leaving the screen must not stop a half-finished import.
                            val added = withContext(NonCancellable) { onImport(usable) }
                            busy = false
                            rows = null
                            message = "Added $added entries. They are in Activity."
                        }
                    }
                } else {
                    Muted("Everything in this file is from ${cutoff.format(fullDate)} or later, so there is nothing to add.")
                }
            }
        }
    }
}
