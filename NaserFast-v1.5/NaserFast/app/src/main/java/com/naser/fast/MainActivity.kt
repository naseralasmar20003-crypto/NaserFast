package com.naser.fast

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var p: Prefs
    private lateinit var status: TextView
    private lateinit var logView: TextView
    private lateinit var rawView: TextView
    private lateinit var dumpView: TextView
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        p = Prefs(this)
        tts = TextToSpeech(this) { s ->
            if (s == TextToSpeech.SUCCESS) { tts?.language = Locale("ar"); ttsReady = true }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        root.addView(text("ناصر سريع", 24f, bold = true))
        status = text("", 15f)
        root.addView(status)
        root.addView(button("فتح إعدادات الوصول (فعّل الخدمة)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        root.addView(section("التحكم بالتشغيل"))
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 2f
            val start = Button(this@MainActivity).apply {
                text = "▶ تشغيل"
                setTextColor(android.graphics.Color.WHITE)
                setBackgroundColor(android.graphics.Color.rgb(25, 145, 75))
                setOnClickListener {
                    p.enabled = true
                    if (!serviceEnabled()) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    refresh()
                }
            }
            val stop = Button(this@MainActivity).apply {
                text = "■ إيقاف"
                setTextColor(android.graphics.Color.WHITE)
                setBackgroundColor(android.graphics.Color.rgb(190, 45, 45))
                setOnClickListener { p.enabled = false; refresh() }
            }
            addView(start, LinearLayout.LayoutParams(0, dp(58), 1f).apply { marginEnd = dp(6) })
            addView(stop, LinearLayout.LayoutParams(0, dp(58), 1f).apply { marginStart = dp(6) })
        })
        root.addView(check("قبول كل الطلبات بدون شروط (أسرع)", p.acceptAll) { p.acceptAll = it })

        root.addView(section("التعليق الصوتي بعد القبول"))
        root.addView(check("تفعيل التعليق الصوتي", p.voice) { p.voice = it })
        val rg = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val labels = listOf("الوجهة + المسافة", "الوجهة فقط", "المسافة فقط")
        labels.forEachIndexed { i, l ->
            rg.addView(RadioButton(this).apply { id = 100 + i; text = l; isChecked = (p.voiceMode == i) })
        }
        rg.setOnCheckedChangeListener { _, id -> p.voiceMode = id - 100 }
        root.addView(rg)
        root.addView(button("اختبار الصوت") {
            if (ttsReady) tts?.speak("تم قبول الطلب، الوجهة وسط البلد، المسافة ٢ كيلو", TextToSpeech.QUEUE_FLUSH, null, "t")
        })

        root.addView(section("شروط الرحلة (المسافة والوقت) — تُطبّق فقط إذا طفيت «قبول كل الطلبات»"))
        root.addView(check("حد أقصى للمسافة (كم)", p.ruleDist) { p.ruleDist = it })
        root.addView(number(p.maxKm) { p.maxKm = it })
        root.addView(check("حد أقصى للوقت (دقيقة)", p.ruleMin) { p.ruleMin = it })
        root.addView(number(p.maxMin) { p.maxMin = it })

        root.addView(section("آخر نص التقطه البرنامج من شاشة الطلب"))
        rawView = text("", 12f)
        root.addView(rawView)

        root.addView(section("تشخيص: ايش يشوف البرنامج في تطبيق السائق"))
        root.addView(check("تفعيل التشخيص (يبطّئ شوي، طفّيه بعد ما نخلص)", p.diag) { p.diag = it })
        root.addView(button("نسخ التشخيص") {
            val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("naser-dump", dumpText()))
            android.widget.Toast.makeText(this, "تم النسخ", android.widget.Toast.LENGTH_SHORT).show()
        })
        dumpView = text("", 11f).apply { setTextIsSelectable(true) }
        root.addView(dumpView)

        root.addView(section("السجل"))
        logView = text("", 12f)
        root.addView(logView)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        AppLog.listener = { runOnUiThread { refresh() } }
        refresh()
    }

    override fun onPause() {
        AppLog.listener = null
        super.onPause()
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    private fun refresh() {
        val on = serviceEnabled()
        status.text = (if (on) "خدمة الوصول: مفعّلة ✔" else "خدمة الوصول: غير مفعّلة ✘") +
            "\nحالة القبول التلقائي: ${if (p.enabled) "يعمل 🟢" else "متوقف 🔴"}" +
            "\nنطاق المراقبة: جميع التطبيقات" +
            "\nأحداث مستلمة من التطبيقات: ${AppLog.events}" +
            "\nآخر تطبيق وصل منه حدث: ${AppLog.lastPkg.ifEmpty { "—" }}" +
            "\nعدد الطلبات المقبولة: ${p.acceptedCount}" +
            (if (!on) "\nاضغط تشغيل ثم فعّل خدمة ناصر سريع من إعدادات الوصول." else "")
        rawView.text = p.lastRaw.ifEmpty { "—" }
        dumpView.text = dumpText()
        logView.text = AppLog.text().ifEmpty { "—" }
    }

    private fun dumpText(): String =
        "== آخر الشاشات اللي التقطتها الخدمة (الأحدث أولاً) ==
" + AppLog.dumpsText().ifEmpty { "—" } +
            "

أحداث: ${AppLog.events} | آخر تطبيق: ${AppLog.lastPkg.ifEmpty { "—" }}"

    private fun serviceEnabled(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.contains("$packageName/")
    }

    // ---------- helpers ----------

    private fun text(t: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun section(t: String) = text(t, 16f, bold = true).apply { setPadding(0, dp(20), 0, dp(4)) }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t; setOnClickListener { onClick() }
    }

    private fun check(t: String, init: Boolean, onChange: (Boolean) -> Unit) = CheckBox(this).apply {
        text = t; isChecked = init
        setOnCheckedChangeListener { _, v -> onChange(v) }
    }

    private fun number(init: Float, onChange: (Float) -> Unit) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        setText(if (init % 1f == 0f) init.toInt().toString() else init.toString())
        addTextChangedListener(watch { s -> s.toFloatOrNull()?.let(onChange) })
    }

    private fun watch(f: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) { f(s?.toString() ?: "") }
    }
}
