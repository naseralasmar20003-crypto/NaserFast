package com.naser.fast

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLog {
    private val lines = ArrayDeque<String>()
    private val dumps = ArrayDeque<String>()
    @Volatile var listener: (() -> Unit)? = null
    @Volatile var events: Long = 0
    @Volatile var lastPkg: String = ""

    @Synchronized
    fun add(s: String) {
        val t = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        lines.addFirst("$t  $s")
        while (lines.size > 40) lines.removeLast()
        listener?.invoke()
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    /** يحفظ آخر 6 شاشات مختلفة التقطتها الخدمة (للتشخيص) */
    @Synchronized
    fun addDump(d: String) {
        val body = d.substringAfter('\n')
        if (dumps.any { it.substringAfter('\n') == body }) return
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        dumps.addFirst("[$t] $d")
        while (dumps.size > 6) dumps.removeLast()
    }

    @Synchronized
    fun dumpsText(): String = dumps.joinToString("\n\n--------\n\n")
}
