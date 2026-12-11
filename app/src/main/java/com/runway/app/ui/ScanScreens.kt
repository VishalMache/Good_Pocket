package com.runway.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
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

private fun qrScanner(zoom: ((Float) -> Boolean)? = null): BarcodeScanner {
    val options = BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE)
    // When the code is small in the frame, the scanner asks the camera to zoom in on it.
    if (zoom != null) {
        options.setZoomSuggestionOptions(
            ZoomSuggestionOptions.Builder { ratio -> zoom(ratio) }.setMaxSupportedZoomRatio(5f).build(),
        )
    }
    return BarcodeScanning.getClient(options.build())
}

/** Points the camera at a shop's QR. Pictures are read in memory and never stored. */
@Composable
fun ScanScreen(onFound: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var torch by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LifecycleResumeEffect(Unit) {
        allowed = granted()
        onPauseOrDispose {}
    }

    fun found(codes: List<String>) {
        if (done || codes.isEmpty()) return
        val upi = codes.firstOrNull { UpiLink.parse(it) != null }
        if (upi != null) {
            done = true
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onFound(upi)
        } else {
            problem = "That isn't a UPI payment code."
        }
    }

    // A screenshot of a QR, or a photo of one, works as well as the camera.
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val scanner = qrScanner()
        val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrNull()
        if (image == null) {
            problem = "That picture couldn't be opened."
            return@rememberLauncherForActivityResult
        }
        scanner.process(image)
            .addOnSuccessListener { codes ->
                val texts = codes.mapNotNull { it.rawValue }
                if (texts.isEmpty()) problem = "No QR code found in that picture." else found(texts)
            }
            .addOnFailureListener { problem = "No QR code found in that picture." }
            .addOnCompleteListener { scanner.close() }
    }

    SubScreen(
        "Scan & pay",
        onBack,
        actions = {
            if (allowed) ToolButton(Ic.Bolt, if (torch) "Turn off the light" else "Turn on the light") { torch = !torch }
        },
    ) { modifier ->
        if (!allowed) {
            Column(
                modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyState(Ic.QrCodeScanner, "Camera needed", "GoPo needs the camera to read payment QR codes. Pictures are never saved.")
                PrimaryButton("Allow camera") { ask.launch(Manifest.permission.CAMERA) }
                SoftButton("Scan from a photo instead") {
                    photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                TextButton({
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                }) { Text("Nothing happened? Open App info") }
            }
        } else {
            Box(modifier.fillMaxSize().background(Color.Black)) {
                Camera(torch, onError = { problem = it }) { found(it) }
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
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Panel(Modifier.fillMaxWidth()) {
                        Text(problem ?: "Point at the shop's QR code. Tap to focus.")
                    }
                    SoftButton("Scan from a photo", Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)) {
                        photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                }
            }
        }
    }
}

@SuppressLint("ClickableViewAccessibility")
@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun Camera(torch: Boolean, onError: (String) -> Unit, onCodes: (List<String>) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onCodes)
    val view = remember { PreviewView(context) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    LaunchedEffect(torch, camera) {
        camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(torch)
    }
    DisposableEffect(owner) {
        val worker = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        var bound: Camera? = null
        var closed = false
        val scanner = qrScanner { ratio ->
            val control = bound?.cameraControl
            if (control == null || closed) false else {
                val max = bound?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 1f
                control.setZoomRatio(ratio.coerceAtMost(max))
                true
            }
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (closed) return@addListener
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                // 720p is sharp enough for dense codes and keeps every frame quick to read.
                val sharp = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                    )
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(sharp)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(worker) { proxy ->
                    val media = proxy.image
                    if (media == null || closed) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                        .addOnSuccessListener(main) { codes ->
                            val texts = codes.mapNotNull { it.rawValue }
                            if (texts.isNotEmpty() && !closed) latest(texts)
                        }
                        .addOnCompleteListener { proxy.close() }
                }
                provider.unbindAll()
                bound = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                camera = bound
                // Tap to focus on a code the autofocus missed.
                view.setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_UP) {
                        val point = view.meteringPointFactory.createPoint(event.x, event.y)
                        bound?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                    }
                    true
                }
            } catch (_: Exception) {
                onError("The camera couldn't be opened.")
            }
        }, main)
        onDispose {
            closed = true
            if (future.isDone) runCatching { future.get().unbindAll() }
            scanner.close()
            worker.shutdown()
        }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}

/** A UPI app on this phone. */
class UpiApp(val pkg: String, val label: String, val icon: ImageBitmap)

private const val PAY_PREFS = "pay"
private const val LAST_APP = "upiApp"

/** The UPI app used last, if it is still installed, otherwise the first one. */
fun lastUpiApp(context: Context, apps: List<UpiApp>): String? =
    context.getSharedPreferences(PAY_PREFS, Context.MODE_PRIVATE).getString(LAST_APP, null)
        ?.takeIf { pkg -> apps.any { it.pkg == pkg } } ?: apps.firstOrNull()?.pkg

fun rememberUpiApp(context: Context, pkg: String) {
    context.getSharedPreferences(PAY_PREFS, Context.MODE_PRIVATE).edit().putString(LAST_APP, pkg).apply()
}

fun upiApps(context: Context): List<UpiApp> {
    val pm = context.packageManager
    return runCatching {
        pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay")), 0)
            .distinctBy { it.activityInfo.packageName }
            .map {
                UpiApp(
                    it.activityInfo.packageName,
                    it.loadLabel(pm).toString(),
                    it.loadIcon(pm).toBitmap(96, 96).asImageBitmap(),
                )
            }
    }.getOrDefault(emptyList())
}

/** Shows what a payment costs, then hands it straight to the UPI app picked last time. */
@Composable
fun PayScreen(state: AppState, link: UpiLink, onBack: () -> Unit, onHandedOver: () -> Unit) {
    val context = LocalContext.current
    val config = state.config ?: return
    val apps = remember { upiApps(context) }
    var chosen by rememberSaveable { mutableStateOf(lastUpiApp(context, apps)) }
    var amountText by rememberSaveable { mutableStateOf(link.amount?.let(Money::plain).orEmpty()) }
    var category by rememberSaveable { mutableStateOf("Food") }
    val amount = link.amount ?: Money.parse(amountText) ?: 0
    val app = apps.firstOrNull { it.pkg == chosen }

    fun remember() = PendingPay.save(
        context,
        PendingPay(amount, link.displayName, link.payee, category, System.currentTimeMillis()),
    )

    SubScreen("Pay", onBack) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Headline {
                    Eyebrow("Paying")
                    Text(link.displayName, style = MaterialTheme.typography.headlineSmall)
                    if (link.name.isNotBlank()) Muted(link.payee)
                    link.amount?.let { Text(Money.format(it), style = MaterialTheme.typography.displayLarge, modifier = Modifier.padding(top = 8.dp)) }
                    if (amount > 0) {
                        val after = Ledger.snapshot(
                            state.txns.map { it.toEntry() } +
                                Entry(Long.MAX_VALUE, TxnType.EXPENSE, amount, Wallet.BANK, state.today, System.currentTimeMillis()),
                            state.essentials.map { it.toCommitment() },
                            config.toPlan(),
                            state.today,
                        )
                        Rule(Modifier.padding(vertical = 12.dp))
                        val runway = state.runway
                        val line = when {
                            runway != null && runway.perDay > 0 -> {
                                val until = state.today.plusDays((runway.available - amount).coerceAtLeast(0) / runway.perDay)
                                "Your money would last until ${dayInSentence(until, state.today)}."
                            }
                            runway != null -> null
                            after.leftToday >= 0 -> "${Money.format(after.leftToday)} would be left today."
                            else -> "You'd be ${Money.format(-after.leftToday)} over today's limit."
                        }
                        line?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                        Wishlist.daysOfSpending(amount, state.dayWorth)?.let { Muted("That's $it days of spending.") }
                    }
                }
                if (link.amount == null) AmountField(amountText, { amountText = it }, "Amount")
                SectionTitle("What is it for?")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    categoryNames.forEach { name ->
                        Pill(categoryIcon(name), name, name == category, categoryColor(name)) { category = name }
                    }
                }
                if (apps.size > 1) {
                    SectionTitle("Pay with")
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        apps.forEach { each ->
                            val on = each.pkg == chosen
                            Column(
                                Modifier.width(76.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .border(
                                        if (on) 2.dp else 1.dp,
                                        if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        MaterialTheme.shapes.medium,
                                    )
                                    .clickable { chosen = each.pkg }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Image(each.icon, null, Modifier.size(36.dp))
                                Text(each.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
                TextButton({
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("UPI ID", link.payee))
                    if (amount > 0) remember()
                    Toast.makeText(context, "UPI ID copied", Toast.LENGTH_SHORT).show()
                }) { Text("Payment refused? Copy the UPI ID and pay in your app") }
            }
            val label = when {
                amount <= 0 -> "Enter an amount"
                app != null -> "Pay ${Money.format(amount)} with ${app.label}"
                else -> "Pay ${Money.format(amount)}"
            }
            PrimaryButton(label, Modifier.padding(horizontal = Margin, vertical = 12.dp), enabled = amount > 0) {
                remember()
                app?.let { rememberUpiApp(context, it.pkg) }
                if (open(context, link.payUri(amount), app?.pkg)) onHandedOver() else PendingPay.clear(context)
            }
        }
    }
}

private fun open(context: Context, uri: String, pkg: String?): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
    return try {
        if (pkg != null) {
            context.startActivity(intent.setPackage(pkg))
        } else {
            context.startActivity(Intent.createChooser(intent, "Pay with"))
        }
        true
    } catch (_: ActivityNotFoundException) {
        // The remembered app may have been uninstalled: fall back to asking.
        try {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(uri)), "Pay with"))
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No UPI app found on this phone.", Toast.LENGTH_LONG).show()
            false
        }
    }
}
