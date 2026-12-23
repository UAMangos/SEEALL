package com.invisible.app

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/** Отчёт о прошлом вылете или зависании: показывается один раз при следующем запуске. */
object CrashReport {
    private const val FILE = "last_crash.txt"

    /** Сохраняет стек Java/Kotlin-ошибки, затем отдаёт её системе как обычно. */
    fun install(context: Context) {
        val file = File(context.filesDir, FILE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file.writeText("Поток: " + thread.name + "\n" + error.stackTraceToString().take(12000)) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Текст отчёта или null. Зависания (ANR) и вылеты нативного кода берутся из журнала Android. */
    fun take(context: Context): String? = runCatching {
        val file = File(context.filesDir, FILE)
        val stack = if (file.exists()) file.readText().also { file.delete() } else null
        val prefs = context.getSharedPreferences("crash_report", Context.MODE_PRIVATE)
        val exit = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
        val bad = exit != null && exit.timestamp > prefs.getLong("seen", 0L) && exit.reason in intArrayOf(
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR
        )
        if (exit != null) prefs.edit().putLong("seen", exit.timestamp).apply()
        if (stack == null && !bad) return@runCatching null
        buildString {
            append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append('\n')
            if (bad && exit != null) {
                append("Причина: ").append(
                    when (exit.reason) {
                        ApplicationExitInfo.REASON_ANR -> "зависание (ANR)"
                        ApplicationExitInfo.REASON_CRASH_NATIVE -> "вылет нативного кода"
                        else -> "ошибка в приложении"
                    }
                ).append('\n').append(exit.description.orEmpty()).append('\n')
            }
            if (stack != null) append(stack)
            else if (bad && exit != null) {
                // у нативного вылета журнал двоичный: оставляем только читаемые строки
                val raw = exit.traceInputStream?.use { it.readBytes() }?.toString(Charsets.ISO_8859_1).orEmpty()
                val lines = Regex("[ -~\\t]{4,}").findAll(raw).map { it.value }.toList()
                val main = lines.indexOfFirst { it.startsWith("\"main\"") }
                append(lines.drop(maxOf(0, main)).take(120).joinToString("\n"))
            }
        }
    }.getOrNull()
}

@Composable
fun CrashReportDialog() {
    val context = LocalContext.current
    var report by remember { mutableStateOf(CrashReport.take(context.applicationContext)) }
    val text = report ?: return
    AlertDialog(
        onDismissRequest = { report = null },
        title = { Text("Прошлый запуск завершился сбоем") },
        text = { Text(text, fontSize = 11.sp, modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("crash", text))
                report = null
            }) { Text("Скопировать") }
        },
        dismissButton = { TextButton(onClick = { report = null }) { Text("Закрыть") } }
    )
}
