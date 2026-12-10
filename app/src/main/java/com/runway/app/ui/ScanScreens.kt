package com.runway.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.Binarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.runway.app.data.AppState
import com.runway.app.pay.PendingPay
import com.runway.core.Entry
import com.runway.core.Ledger
import com.runway.core.Money
import com.runway.core.TxnType
import com.runway.core.UpiLink
import com.runway.core.Wallet
import com.runway.core.Wishlist
import java.util.concurrent.Executors

/** Points the camera at a shop's QR. Pictures are read in memory and never stored. */
@Composable
fun ScanScreen(onFound: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var problem by remember { mutableStateOf<String?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LifecycleResumeEffect(Unit) {
        allowed = granted()
        onPauseOrDispose {}
    }

    SubScreen("Scan & pay", onBack) { modifier ->
        if (!allowed) {
            Column(
                modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyState(Ic.QrCodeScanner, "Camera needed", "Tuckday needs the camera to read payment QR codes. Pictures are never saved.")
                PrimaryButton("Allow camera") { ask.launch(Manifest.permission.CAMERA) }
                TextButton({
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                }) { Text("Nothing happened? Open App info") }
            }
        } else {
            Box(modifier.fillMaxSize()) {
                var done by remember { mutableStateOf(false) }
                Camera(onError = { problem = it }) { text ->
                    if (!done) {
                        if (UpiLink.parse(text) != null) {
                            done = true
                            onFound(text)
                        } else {
                            problem = "That isn't a UPI payment code."
                        }
                    }
                }
                // Four corners frame the code without covering it.
                Canvas(Modifier.align(Alignment.Center).size(250.dp)) {
                    val arm = 44.dp.toPx()
                    val line = 5.dp.toPx()
                    listOf(0f to 0f, size.width to 0f, 0f to size.height, size.width to size.height).forEach { (x, y) ->
                        val corner = Offset(x, y)
                        drawLine(Color.White, corner, Offset(if (x == 0f) arm else x - arm, y), line, StrokeCap.Round)
                        drawLine(Color.White, corner, Offset(x, if (y == 0f) arm else y - arm), line, StrokeCap.Round)
                    }
                }
                Panel(Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
                    Text(problem ?: "Point at the shop's QR code")
                }
            }
        }
    }
}

@Composable
private fun Camera(onError: (String) -> Unit, onText: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onText)
    val view = remember { PreviewView(context) }
    DisposableEffect(owner) {
        val worker = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        val reader = MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.ALSO_INVERTED to true,
                ),
            )
        }
        val future = ProcessCameraProvider.getInstance(context)
        var closed = false
        future.addListener({
            if (closed) return@addListener
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                // The default frame (640x480) is too coarse for dense payment codes.
                val sharp = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                    )
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(sharp)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(worker) { image ->
                    val text = image.use { decode(reader, it) }
                    if (text != null) main.execute { if (!closed) latest(text) }
                }
                provider.unbindAll()
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (_: Exception) {
                onError("The camera couldn't be opened.")
            }
        }, main)
        onDispose {
            closed = true
            if (future.isDone) runCatching { future.get().unbindAll() }
            worker.shutdown()
        }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}

/** Reads a QR from the brightness plane of one camera frame. */
private fun decode(reader: MultiFormatReader, image: ImageProxy): String? {
    val plane = image.planes[0]
    val buffer = plane.buffer
    val data = ByteArray(buffer.remaining()).also { buffer.get(it) }
    // Rows can be padded, so the data is as wide as the row stride and cropped to the picture.
    val source = PlanarYUVLuminanceSource(data, plane.rowStride, image.height, 0, 0, image.width, image.height, false)
    // The whole frame first, then just the middle, where the code is usually held.
    val side = minOf(image.width, image.height) * 3 / 4
    val middle = source.crop((image.width - side) / 2, (image.height - side) / 2, side, side)
    return read(reader, HybridBinarizer(source))
        ?: read(reader, HybridBinarizer(middle))
        ?: read(reader, GlobalHistogramBinarizer(middle))
}

private fun read(reader: MultiFormatReader, binarizer: Binarizer): String? = try {
    reader.decodeWithState(BinaryBitmap(binarizer)).text
} catch (_: ReaderException) {
    null
} catch (_: IllegalArgumentException) {
    null
} finally {
    reader.reset()
}

/** A payment that settles a group split: the group, who is paid, and who pays. */
data class GroupPay(val kitty: String, val to: String, val from: String)

/** Shows what a payment costs before it happens, then hands it to a UPI app. */
@Composable
fun PayScreen(state: AppState, link: UpiLink, onBack: () -> Unit, onHandedOver: () -> Unit, group: GroupPay? = null) {
    val context = LocalContext.current
    val config = state.config ?: return
    val before = state.snapshot ?: return
    var amountText by rememberSaveable { mutableStateOf(link.amount?.let(Money::plain).orEmpty()) }
    var category by rememberSaveable { mutableStateOf(if (group != null) "Other" else "Food") }
    val amount = link.amount ?: Money.parse(amountText) ?: 0

    fun remember() = PendingPay.save(
        context,
        PendingPay(amount, link.displayName, link.payee, category, System.currentTimeMillis(), group?.kitty.orEmpty(), group?.to.orEmpty(), group?.from.orEmpty()),
    )

    SubScreen("Before you pay", onBack) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Headline {
                    Eyebrow("Paying")
                    Text(link.displayName, style = MaterialTheme.typography.headlineSmall)
                    if (link.name.isNotBlank()) {
                        Text(link.payee, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    link.amount?.let {
                        Text(Money.format(it), style = MaterialTheme.typography.displayLarge)
                    }
                }
                if (link.amount == null) AmountField(amountText, { amountText = it }, "Amount")
                if (amount > 0) {
                    val after = Ledger.snapshot(
                        state.txns.map { it.toEntry() } +
                            Entry(Long.MAX_VALUE, TxnType.EXPENSE, amount, Wallet.BANK, state.today, System.currentTimeMillis()),
                        state.essentials.map { it.toCommitment() },
                        config.toPlan(),
                        state.today,
                    )
                    Panel(Modifier.fillMaxWidth()) {
                        Wishlist.daysOfSpending(amount, state.dayWorth)?.let {
                            Text("This is $it days of spending", style = MaterialTheme.typography.titleLarge)
                        }
                        val runway = state.runway
                        if (runway != null) {
                            if (runway.perDay > 0) {
                                val until = state.today.plusDays((runway.available - amount).coerceAtLeast(0) / runway.perDay)
                                Text("Your money would last until ${dayInSentence(until, state.today)}.")
                            }
                        } else Text(
                            if (after.leftToday >= 0) "${Money.format(after.leftToday)} would be left today."
                            else "You'd be ${Money.format(-after.leftToday)} over today's limit.",
                            color = if (after.leftToday < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                        if (runway == null) Muted("Tomorrow's limit: ${Money.format(after.tomorrowAllowance)}")
                    }
                }
                SectionTitle("What is it for?")
                CategoryGrid(category) { category = it }
                TextButton({
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("UPI ID", link.payee))
                    if (amount > 0) remember()
                    Toast.makeText(context, "UPI ID copied", Toast.LENGTH_SHORT).show()
                }) { Text("Payment refused? Copy the UPI ID and pay in your app") }
            }
            PrimaryButton("Pay with UPI app", Modifier.padding(horizontal = Margin, vertical = 12.dp), enabled = amount > 0) {
                remember()
                if (open(context, link.payUri(amount))) onHandedOver() else PendingPay.clear(context)
            }
        }
    }
}

private fun open(context: Context, uri: String): Boolean = try {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(uri)), "Pay with"))
    true
} catch (_: ActivityNotFoundException) {
    Toast.makeText(context, "No UPI app found on this phone.", Toast.LENGTH_LONG).show()
    false
}
