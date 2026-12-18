package com.example.system

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.domain.DiagnosticsCalculator
import com.example.domain.HealthReportSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ReportExporter(private val context: Context) {

    suspend fun exportPng(report: HealthReportSummary): Uri = withContext(Dispatchers.IO) {
        val width = 1080
        val height = 1480
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawReportCanvas(canvas, width, height, report)

        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, "pulse_health_report_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    suspend fun exportPdf(report: HealthReportSummary): Uri = withContext(Dispatchers.IO) {
        val width = 595
        val height = 842
        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(width, height, 1).create()
        val page = pdf.startPage(pageInfo)

        // Scale the 1080x1480 layout onto A4 PDF canvas cleanly
        page.canvas.save()
        val scale = width.toFloat() / 1080f
        page.canvas.scale(scale, scale)
        drawReportCanvas(page.canvas, 1080, 1480, report)
        page.canvas.restore()

        pdf.finishPage(page)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, "pulse_health_report_${System.currentTimeMillis()}.pdf")
        FileOutputStream(file).use { out ->
            pdf.writeTo(out)
        }
        pdf.close()
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun launchShareSheet(uri: Uri, mimeType: String, title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Pulse Device Health Report")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun drawReportCanvas(
        canvas: Canvas,
        width: Int,
        height: Int,
        report: HealthReportSummary
    ) {
        val bgPaint = Paint().apply { color = Color.parseColor("#0B0F14") }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#131A22") }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#263344")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val tealPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2DD4BF") }
        val textPrimary = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F1F5F9")
            textSize = 46f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val textMuted = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 28f
        }
        val textLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 30f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val monoValue = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2DD4BF")
            textSize = 48f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
        }

        // Header
        canvas.drawText("Pulse • Device Health Report", 72f, 110f, textPrimary)
        val dateText = SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.US)
            .format(Date(report.generatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()))
        canvas.drawText("Generated on-device • $dateText", 72f, 158f, textMuted)

        // Score Card
        val scoreRect = RectF(72f, 200f, width - 72f, 460f)
        canvas.drawRoundRect(scoreRect, 32f, 32f, cardPaint)
        canvas.drawRoundRect(scoreRect, 32f, 32f, borderPaint)

        val scoreColor = when {
            report.healthScore >= 80 -> Color.parseColor("#34D399")
            report.healthScore >= 60 -> Color.parseColor("#FBBF24")
            else -> Color.parseColor("#F87171")
        }
        val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = scoreColor
            textSize = 108f
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
        }
        canvas.drawText("${report.healthScore}", 120f, 345f, scorePaint)
        canvas.drawText("/ 100", 295f, 345f, textMuted)
        canvas.drawText("Health Status: ${report.scoreLabel}", 120f, 410f, textLabel)

        val breakdownText = "RAM ${report.ramScoreComponent}/30 • Storage ${report.storageScoreComponent}/35 • Data ${report.dataScoreComponent}/20 • Hygiene ${report.hygieneScoreComponent}/15"
        textMuted.textSize = 24f
        canvas.drawText(breakdownText, 440f, 410f, textMuted)

        // 2x2 Metric Grid
        val metrics = listOf(
            "Storage Freed" to DiagnosticsCalculator.formatBytes(report.storageFreedBytes),
            "Duplicates Removed" to "${report.duplicatesRemovedCount} files",
            "Apps Stopped" to "${report.backgroundAppsStoppedCount} temp",
            "Background Data Flagged" to DiagnosticsCalculator.formatBytes(report.totalBackgroundDataFlaggedBytes)
        )
        val colWidth = (width - 72f * 2 - 28f) / 2f
        val rowHeight = 200f
        metrics.forEachIndexed { idx, (label, value) ->
            val col = idx % 2
            val row = idx / 2
            val left = 72f + col * (colWidth + 28f)
            val top = 500f + row * (rowHeight + 28f)
            val r = RectF(left, top, left + colWidth, top + rowHeight)
            canvas.drawRoundRect(r, 26f, 26f, cardPaint)
            canvas.drawRoundRect(r, 26f, 26f, borderPaint)
            textMuted.textSize = 26f
            canvas.drawText(label, left + 32f, top + 68f, textMuted)
            canvas.drawText(value, left + 32f, top + 142f, monoValue)
        }

        // Insights Section
        val notesRect = RectF(72f, 960f, width - 72f, 1330f)
        canvas.drawRoundRect(notesRect, 28f, 28f, cardPaint)
        canvas.drawRoundRect(notesRect, 28f, 28f, borderPaint)
        canvas.drawText("Diagnostic Notes", 110f, 1025f, textLabel)

        textMuted.textSize = 27f
        var y = 1090f
        report.summaryNotes.take(4).forEach { note ->
            canvas.drawCircle(122f, y - 9f, 6f, tealPaint)
            val clipped = if (note.length > 62) note.take(59) + "..." else note
            canvas.drawText(clipped, 146f, y, textMuted)
            y += 58f
        }

        // Footer
        textMuted.textSize = 23f
        canvas.drawText("100% processed locally by Pulse • Zero uploads, trackers, or ads", 72f, height - 64f, textMuted)
    }
}
