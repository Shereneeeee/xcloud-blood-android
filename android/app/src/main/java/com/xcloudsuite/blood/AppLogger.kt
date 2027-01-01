package com.xcloudsuite.blood

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class AppLogEntry(
    val timestamp: String,
    val level: String,
    val tag: String,
    val message: String
) {
    fun formatLine(): String = "$timestamp [$level] [$tag] $message"
}

/**
 * Built-in in-app logger so users can inspect WebRTC, GSSV Auth, Catalog,
 * WebView, and crash logs directly inside the app without ADB.
 * Uses a single background executor for disk writes and throttled UI updates.
 */
object AppLogger {
    private const val MAX_ENTRIES = 600
    private const val MAX_FILE_BYTES = 262_144L // 256 KB rolling log
    private const val LOG_FILE_NAME = "xcloud_debug.log"

    private val entries = ArrayDeque<AppLogEntry>(MAX_ENTRIES)
    private val listeners = mutableSetOf<() -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val diskExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "AppLoggerDisk").apply { isDaemon = true }
    }

    private var appContext: Context? = null
    private var logFile: File? = null
    private var crashHandlerInstalled = false
    @Volatile
    private var notifyScheduled = false

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        logFile = File(ctx.filesDir, LOG_FILE_NAME)

        if (!crashHandlerInstalled) {
            crashHandlerInstalled = true
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                val msg = "Uncaught exception in ${thread.name}: ${throwable.message}"
                Log.e("Crash", msg, throwable)
                try {
                    val sw = StringWriter()
                    throwable.printStackTrace(PrintWriter(sw))
                    val line = "${SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())} [E] [Crash] $msg\n${sw.toString().take(800)}\n"
                    logFile?.let { FileOutputStream(it, true).use { fos -> fos.write(line.toByteArray(Charsets.UTF_8)) } }
                } catch (_: Exception) {}
                prev?.uncaughtException(thread, throwable)
            }
        }
        i("App", "AppLogger aktif (${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE})")
    }

    fun d(tag: String, message: String) {
        Log.d(tag, message)
        record("D", tag, message)
    }

    fun i(tag: String, message: String) {
        Log.i(tag, message)
        record("I", tag, message)
    }

    fun w(tag: String, message: String) {
        Log.w(tag, message)
        record("W", tag, message)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) {
            Log.e(tag, message, throwable)
        } else {
            Log.e(tag, message)
        }
        val fullMsg = if (throwable != null) {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            "$message\n${sw.toString().take(800)}"
        } else {
            message
        }
        record("E", tag, fullMsg)
    }

    private fun record(level: String, tag: String, message: String) {
        val ts = synchronized(timeFormat) { timeFormat.format(Date()) }
        val entry = AppLogEntry(ts, level, tag, message)

        synchronized(entries) {
            if (entries.size >= MAX_ENTRIES) {
                entries.removeFirst()
            }
            entries.addLast(entry)
        }

        // Offload disk I/O to single daemon thread (zero main-thread stalls)
        val f = logFile
        if (f != null) {
            val line = entry.formatLine() + "\n"
            diskExecutor.execute {
                try {
                    if (f.exists() && f.length() > MAX_FILE_BYTES) {
                        val allLines = f.readLines(Charsets.UTF_8)
                        val keep = allLines.takeLast((allLines.size / 2).coerceAtLeast(50))
                        f.writeText(keep.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
                    }
                    FileOutputStream(f, true).use {
                        it.write(line.toByteArray(Charsets.UTF_8))
                    }
                } catch (_: Exception) {}
            }
        }

        // Debounce UI refreshes (~120 ms) so ICE bursts never stutter the log viewer
        if (!notifyScheduled) {
            notifyScheduled = true
            mainHandler.postDelayed({
                notifyScheduled = false
                val snapshot = synchronized(listeners) { listeners.toList() }
                snapshot.forEach { it() }
            }, 120L)
        }
    }

    fun getEntries(): List<AppLogEntry> = synchronized(entries) { entries.toList() }

    fun exportText(filter: String = "ALL"): String {
        val filtered = filterEntries(getEntries(), filter)
        if (filtered.isEmpty()) return "(Belum ada log untuk filter: $filter)"
        return filtered.joinToString("\n") { it.formatLine() }
    }

    fun clear() {
        synchronized(entries) { entries.clear() }
        diskExecutor.execute {
            try { logFile?.writeText("", Charsets.UTF_8) } catch (_: Exception) {}
        }
        mainHandler.post {
            val snapshot = synchronized(listeners) { listeners.toList() }
            snapshot.forEach { it() }
        }
    }

    private fun addListener(cb: () -> Unit) {
        synchronized(listeners) { listeners.add(cb) }
    }

    private fun removeListener(cb: () -> Unit) {
        synchronized(listeners) { listeners.remove(cb) }
    }

    private fun filterEntries(list: List<AppLogEntry>, filter: String): List<AppLogEntry> {
        return when (filter) {
            "Stream" -> list.filter { it.tag.contains("Stream", true) || it.tag.contains("WebRtc", true) }
            "Auth" -> list.filter { it.tag.contains("Auth", true) }
            "Catalog" -> list.filter { it.tag.contains("Catalog", true) }
            "WebView" -> list.filter { it.tag.contains("WebView", true) || it.tag.contains("XCS", true) }
            "ERR" -> list.filter { it.level == "E" || it.level == "W" }
            else -> list
        }
    }

    private fun levelColor(level: String): Int = when (level) {
        "E" -> Color.parseColor("#F87171")
        "W" -> Color.parseColor("#FBBF24")
        "I" -> Color.parseColor("#34D399")
        else -> Color.parseColor("#93C5FD")
    }

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun showLogViewerDialog(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val ctx = activity
        var currentFilter = "ALL"

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
            setBackgroundColor(Color.parseColor("#0B0F14"))
        }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(ctx, 8))
        }
        val titleTv = TextView(ctx).apply {
            text = "Debug Log (Live • Tanpa ADB)"
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setSingleLine(true)
            maxLines = 1
        }
        header.addView(titleTv)

        val countTv = TextView(ctx).apply {
            text = "0 baris"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11.5f
        }
        header.addView(countTv)
        root.addView(header)

        val filters = listOf("ALL", "Stream", "Auth", "Catalog", "WebView", "ERR")
        val chipViews = mutableMapOf<String, TextView>()
        val chipScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, dp(ctx, 8))
        }
        val chipRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val logTv = TextView(ctx).apply {
            typeface = Typeface.MONOSPACE
            textSize = 10.5f
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextIsSelectable(true)
            setLineSpacing(dp(ctx, 2).toFloat(), 1.0f)
        }
        val scrollView = ScrollView(ctx).apply {
            setBackgroundColor(Color.parseColor("#06090D"))
            setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(ctx, 230)
            )
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 10).toFloat()
                setColor(Color.parseColor("#06090D"))
                setStroke(dp(ctx, 1), Color.parseColor("#26FFFFFF"))
            }
        }
        scrollView.addView(logTv)

        fun styleChips() {
            chipViews.forEach { (name, tv) ->
                val active = name == currentFilter
                tv.setTextColor(if (active) Color.WHITE else Color.parseColor("#CBD5E1"))
                tv.background = GradientDrawable().apply {
                    cornerRadius = dp(ctx, 12).toFloat()
                    setColor(if (active) Color.parseColor("#2563EB") else Color.parseColor("#1E293B"))
                    setStroke(dp(ctx, 1), if (active) Color.parseColor("#60A5FA") else Color.parseColor("#33FFFFFF"))
                }
            }
        }

        fun renderLogs() {
            val filtered = filterEntries(getEntries(), currentFilter)
            countTv.text = "${filtered.size} baris"
            if (filtered.isEmpty()) {
                logTv.text = "(Belum ada log untuk filter: $currentFilter)"
                return
            }
            val sb = SpannableStringBuilder()
            for (entry in filtered) {
                val start = sb.length
                val line = entry.formatLine() + "\n"
                sb.append(line)
                val badgeStart = start + entry.timestamp.length + 1
                val badgeEnd = (badgeStart + entry.level.length + 2).coerceAtMost(sb.length)
                sb.setSpan(
                    ForegroundColorSpan(levelColor(entry.level)),
                    badgeStart,
                    badgeEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            logTv.text = sb
            scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
        }

        for (name in filters) {
            val chip = TextView(ctx).apply {
                text = name
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(ctx, 6) }
                setOnClickListener {
                    currentFilter = name
                    styleChips()
                    renderLogs()
                }
            }
            chipViews[name] = chip
            chipRow.addView(chip)
        }
        chipScroll.addView(chipRow)
        root.addView(chipScroll)
        root.addView(scrollView)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(ctx, 10), 0, 0)
        }

        fun makeActionBtn(label: String, bgHex: String, onClick: () -> Unit): TextView {
            return TextView(ctx).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(ctx, 12), dp(ctx, 7), dp(ctx, 12), dp(ctx, 7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(ctx, 10).toFloat()
                    setColor(Color.parseColor(bgHex))
                    setStroke(dp(ctx, 1), Color.parseColor("#33FFFFFF"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = dp(ctx, 6) }
                setOnClickListener { onClick() }
            }
        }

        val liveListener: () -> Unit = { renderLogs() }

        btnRow.addView(makeActionBtn("Salin", "#1E3A8A") {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("xCloud Debug Log", exportText(currentFilter)))
            Toast.makeText(ctx, "Log disalin ke clipboard", Toast.LENGTH_SHORT).show()
        })

        btnRow.addView(makeActionBtn("Simpan .txt", "#065F46") {
            val savedPath = saveLogToDownloads(ctx, exportText(currentFilter))
            Toast.makeText(ctx, "Tersimpan: $savedPath", Toast.LENGTH_LONG).show()
        })

        btnRow.addView(makeActionBtn("Bersihkan", "#7F1D1D") {
            clear()
            Toast.makeText(ctx, "Log dibersihkan", Toast.LENGTH_SHORT).show()
        })

        var dialogRef: AlertDialog? = null
        btnRow.addView(makeActionBtn("Tutup", "#334155") {
            dialogRef?.dismiss()
        })

        root.addView(btnRow)

        val dialog = AlertDialog.Builder(ctx)
            .setView(root)
            .create()
        dialogRef = dialog
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            cornerRadius = dp(ctx, 16).toFloat()
            setColor(Color.parseColor("#0B0F14"))
            setStroke(dp(ctx, 1), Color.parseColor("#33FFFFFF"))
        })
        dialog.setOnDismissListener {
            removeListener(liveListener)
        }

        styleChips()
        renderLogs()
        addListener(liveListener)
        if (!activity.isFinishing && !activity.isDestroyed) {
            dialog.show()
        }
    }

    private fun saveLogToDownloads(ctx: Context, content: String): String {
        val fileName = "xcloud-debug-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt"
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    return "Downloads/$fileName"
                }
            } catch (e: Exception) {
                w("AppLogger", "MediaStore save fallback: ${e.message}")
            }
        }
        val fallbackFile = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir, fileName)
        fallbackFile.writeBytes(bytes)
        return fallbackFile.absolutePath
    }
}
