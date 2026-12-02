package com.naser.fast

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("naser_fast", Context.MODE_PRIVATE)

    var enabled: Boolean get() = sp.getBoolean("enabled", false); set(v) = sp.edit().putBoolean("enabled", v).apply()
    var acceptAll: Boolean get() = sp.getBoolean("acceptAll", true); set(v) = sp.edit().putBoolean("acceptAll", v).apply()
    var diag: Boolean get() = sp.getBoolean("diag", true); set(v) = sp.edit().putBoolean("diag", v).apply()
    var voice: Boolean get() = sp.getBoolean("voice", true); set(v) = sp.edit().putBoolean("voice", v).apply()
    /** 0 = وجهة + مسافة، 1 = وجهة فقط، 2 = مسافة فقط */
    var voiceMode: Int get() = sp.getInt("voiceMode", 0); set(v) = sp.edit().putInt("voiceMode", v).apply()

    var ruleDist: Boolean get() = sp.getBoolean("ruleDist", false); set(v) = sp.edit().putBoolean("ruleDist", v).apply()
    var maxKm: Float get() = sp.getFloat("maxKm", 5f); set(v) = sp.edit().putFloat("maxKm", v).apply()
    var ruleMin: Boolean get() = sp.getBoolean("ruleMin", false); set(v) = sp.edit().putBoolean("ruleMin", v).apply()
    var maxMin: Float get() = sp.getFloat("maxMin", 15f); set(v) = sp.edit().putFloat("maxMin", v).apply()

    /** اسم حزمة تطبيق السائق (اختياري). فاضي = كل التطبيقات. */
    var targetPackage: String get() = sp.getString("targetPackage", "") ?: ""; set(v) = sp.edit().putString("targetPackage", v.trim()).apply()

    /** آخر نص التقطه البرنامج من شاشة الطلب (لمعايرة قراءة الوجهة) */
    var lastRaw: String get() = sp.getString("lastRaw", "") ?: ""; set(v) = sp.edit().putString("lastRaw", v).apply()

    var acceptedCount: Int get() = sp.getInt("acceptedCount", 0); set(v) = sp.edit().putInt("acceptedCount", v).apply()
}
