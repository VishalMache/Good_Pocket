package com.runway.app.share

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.runway.core.Money
import java.io.File

/** A payment reminder: a picture with a UPI QR code, plus a short message. */
object Reminder {
    private const val WIDTH = 720
    private const val HEIGHT = 960
    private const val QR = 520

    private fun upiLink(amount: Long, name: String, upiId: String): String = Uri.Builder().scheme("upi").authority("pay")
        .appendQueryParameter("pa", upiId)
        .appendQueryParameter("pn", name.ifBlank { upiId })
        .appendQueryParameter("am", Money.plain(amount))
        .appendQueryParameter("cu", "INR")
        .build().toString()

    fun card(amount: Long, name: String, upiId: String): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        val middle = WIDTH / 2f

        fun write(value: String, y: Float, size: Float, color: Int, bold: Boolean = false) {
            text.textSize = size
            text.color = color
            text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            // Shrink long names and IDs so they stay on the card.
            val width = text.measureText(value)
            if (width > WIDTH - 60) text.textSize = size * (WIDTH - 60) / width
            canvas.drawText(value, middle, y, text)
        }

        val dark = Color.rgb(19, 28, 26)
        val muted = Color.rgb(88, 102, 98)
        write(if (name.isBlank()) "Pay me" else "Pay $name", 90f, 40f, muted)
        write(Money.format(amount), 185f, 82f, Color.rgb(15, 107, 92), bold = true)

        val matrix = QRCodeWriter().encode(
            upiLink(amount, name, upiId), BarcodeFormat.QR_CODE, QR, QR, mapOf(EncodeHintType.MARGIN to 1),
        )
        val pixels = IntArray(QR * QR) { if (matrix.get(it % QR, it / QR)) Color.BLACK else Color.WHITE }
        val code = Bitmap.createBitmap(pixels, QR, QR, Bitmap.Config.ARGB_8888)
        canvas.drawBitmap(code, (WIDTH - QR) / 2f, 230f, null)

        write(upiId, 820f, 36f, dark, bold = true)
        write("Scan with any UPI app · Sent from Tuckday", 890f, 28f, muted)
        return bitmap
    }

    fun send(context: Context, friend: String, amount: Long, upiId: String, card: Bitmap, whatsApp: Boolean) {
        val folder = File(context.cacheDir, "reminders").apply { mkdirs() }
        val file = File(folder, "reminder.png")
        file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

        val message = "Hi $friend, a friendly reminder about ${Money.format(amount)}.\n" +
            "You can scan the QR code or pay to my UPI ID: $upiId"
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, message)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uri)

        if (whatsApp) {
            // Regular first, then the business app.
            for (target in listOf("com.whatsapp", "com.whatsapp.w4b")) {
                try {
                    context.startActivity(Intent(send).setPackage(target))
                    return
                } catch (_: ActivityNotFoundException) {
                    continue
                }
            }
        }
        context.startActivity(Intent.createChooser(send, "Send reminder"))
    }
}
