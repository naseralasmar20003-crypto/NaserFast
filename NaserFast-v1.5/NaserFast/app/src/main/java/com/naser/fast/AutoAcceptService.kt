package com.naser.fast

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Locale

class AutoAcceptService : AccessibilityService() {

    companion object {
        /** أقل فاصل بين فحصين للشاشة (ms) لتخفيف الحمل أثناء سيل الأحداث */
        private const val MIN_GAP = 40L
        /** مدة الإيقاف بعد ضغطة ناجحة (ms) */
        private const val LOCK_AFTER_CLICK = 600L
    }

    private lateinit var prefs: Prefs
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lockUntil = 0L
    private var lastScan = 0L
    private var pendingPkg: String? = null
    private val handler = Handler(Looper.getMainLooper())

    /** فحص متأخر مضمون: أي حدث انرفض بسبب الفاصل/القفل يتحول لفحص واحد بعده، فما تفوتنا شاشة */
    private val trailing = Runnable {
        val pk = pendingPkg
        pendingPkg = null
        if (pk != null && ::prefs.isInitialized && prefs.enabled) {
            val now = SystemClock.uptimeMillis()
            if (now >= lockUntil) scan(pk, now)
        }
    }

    private val acceptWords = listOf("قبول", "اقبل", "وافق", "accept")
    private val rejectWords = listOf(
        "رفض", "تخطي", "تجاهل", "إلغاء", "الغاء", "لاحقا", "لاحقاً",
        "تم قبول", "تم القبول", "مقبول", "accepted",
        "decline", "reject", "skip", "cancel", "later"
    )

    override fun onServiceConnected() {
        prefs = Prefs(this)
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("ar")
                tts?.setSpeechRate(1.15f)
                ttsReady = true
            }
        }
        AppLog.add("الخدمة اشتغلت")
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null) return
        if (!::prefs.isInitialized) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) return

        // عدّاد للتشخيص: يبيّن إذا الخدمة تستقبل أحداث من التطبيقات
        AppLog.events++
        AppLog.lastPkg = pkg

        if (!prefs.enabled) return
        val now = SystemClock.uptimeMillis()

        // داخل فترة القفل: نجدول فحص واحد بعد انتهائها
        if (now < lockUntil) {
            if (pendingPkg == null) {
                pendingPkg = pkg
                handler.postDelayed(trailing, lockUntil - now + 5)
            }
            return
        }
        // فاصل قصير بين الفحوصات: نجدول فحص واحد بعده
        val gap = now - lastScan
        if (gap < MIN_GAP) {
            if (pendingPkg == null) {
                pendingPkg = pkg
                handler.postDelayed(trailing, MIN_GAP - gap)
            }
            return
        }
        scan(pkg, e.eventTime)
    }

    private fun scan(pkg: String, eventTime: Long) {
        try {
            doScan(pkg, eventTime)
        } finally {
            lastScan = SystemClock.uptimeMillis()
        }
    }

    private fun doScan(pkg: String, eventTime: Long) {
        val t0 = System.nanoTime()
        val p = prefs
        val nowUp = SystemClock.uptimeMillis()

        // يشوف كلمة قبول في أي شاشة/نافذة -> يضغط (بدون أي شرط سياق)
        val found = findAcceptAnywhere()
        if (found == null) {
            maybeDump(nowUp, pkg)
            return
        }
        val btn = found.first
        val root = found.second

        // الشروط (المسافة/الوقت) تُطبّق فقط إذا طفيت «قبول كل الطلبات»
        var offer: Offer? = null
        if (!p.acceptAll) {
            offer = readOffer(root)
            val why = rejectReason(offer, p)
            if (why != null) {
                AppLog.add("تخطي: $why")
                lockUntil = nowUp + 1000
                return
            }
        }

        // القبول فوراً (قبل أي قراءة أو صوت)
        if (!clickNode(btn)) {
            AppLog.add("شفت زر قبول بس ما قدرت أضغط")
            return
        }
        lockUntil = nowUp + LOCK_AFTER_CLICK
        val clickMs = (System.nanoTime() - t0) / 1_000_000.0
        val delivery = nowUp - eventTime

        // بعد القبول: قراءة التفاصيل والتعليق الصوتي
        if (offer == null) offer = readOffer(root)
        p.lastRaw = offer.raw.take(1500)
        p.acceptedCount = p.acceptedCount + 1
        announce(offer)
        AppLog.add(
            "قبول ✔ | $pkg | وصول الحدث ${delivery}ms | معالجة ${"%.1f".format(Locale.US, clickMs)}ms | " +
                "${offer.amount ?: "?"} | ${offer.km ?: "?"} كم | ${offer.destination ?: "-"}"
        )
    }

    override fun onInterrupt() { AppLog.add("توقفت الخدمة") }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        tts?.shutdown()
        super.onDestroy()
    }

    // ---------- تشخيص: ايش تشوف الخدمة فعلاً ----------

    private var dumpAt = 0L

    private fun maybeDump(now: Long, pkg: String) {
        if (!prefs.diag) return
        if (now - dumpAt < 1500) return
        dumpAt = now
        val root = rootInActiveWindow
        if (root == null) {
            AppLog.addDump("pkg=$pkg\nrootInActiveWindow = null\n(التطبيق ما يعرض محتواه لخدمة إمكانية الوصول)")
            return
        }
        val rootPkg = root.packageName?.toString() ?: pkg
        if (rootPkg == packageName || isIgnoredForDump(rootPkg)) return
        AppLog.addDump(dumpTree(root, rootPkg))
    }

    private fun dumpTree(root: AccessibilityNodeInfo, pkg: String): String {
        val sb = StringBuilder()
        val wins = try { windows.size } catch (t: Throwable) { -1 }
        sb.append("pkg=").append(pkg).append(" windows=").append(wins).append('\n')
        var count = 0
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (count >= 150 || depth > 25 || sb.length > 3000) return
            count++
            val t = n.text?.toString()?.trim().orEmpty()
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            val id = n.viewIdResourceName?.substringAfterLast('/').orEmpty()
            val cls = n.className?.toString()?.substringAfterLast('.').orEmpty()
            if (t.isNotEmpty() || d.isNotEmpty() || id.isNotEmpty() || n.isClickable) {
                sb.append("  ".repeat(depth.coerceAtMost(6))).append(cls)
                if (n.isClickable) sb.append("[C]")
                if (id.isNotEmpty()) sb.append(" #").append(id)
                if (t.isNotEmpty()) sb.append(" \"").append(t.take(40)).append('"')
                if (d.isNotEmpty() && d != t) sb.append(" (").append(d.take(40)).append(')')
                sb.append('\n')
            }
            for (i in 0 until n.childCount) {
                val c = n.getChild(i) ?: continue
                walk(c, depth + 1)
            }
        }
        walk(root, 0)
        sb.append("عدد العقد: ").append(count)
        return sb.toString()
    }

    private fun isIgnoredForDump(pkg: String): Boolean =
        pkg == "com.android.systemui" || pkg.contains("launcher") || pkg == "com.miui.home"

    // ---------- جلب الشاشة ----------

    /** أندرويد 13+: يجلب الشجرة كاملة بطلب واحد (أسرع بكثير). */
    private fun activeRoot(): AccessibilityNodeInfo? =
        if (Build.VERSION.SDK_INT >= 33)
            getRootInActiveWindow(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID)
        else rootInActiveWindow

    private fun winRoot(w: AccessibilityWindowInfo): AccessibilityNodeInfo? =
        if (Build.VERSION.SDK_INT >= 33)
            w.getRoot(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID)
        else w.root

    // ---------- البحث عن الزر ----------

    /** يدوّر في كل النوافذ الظاهرة: النشطة أولاً ثم العائمة/الفقاعات. */
    private fun findAcceptAnywhere(): Pair<AccessibilityNodeInfo, AccessibilityNodeInfo>? {
        val roots = ArrayList<AccessibilityNodeInfo>(4)
        activeRoot()?.let { roots.add(it) }
        val ws = try { windows } catch (t: Throwable) { null }
        if (ws != null) {
            for (w in ws) {
                if (w.isActive || w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
                winRoot(w)?.let { roots.add(it) }
            }
        }
        // مرحلة 1: البحث السريع في كل النوافذ
        for (r in roots) {
            val b = quickFind(r)
            if (b != null) return Pair(b, r)
        }
        // مرحلة 2: مشي يدوي على الشجرة (Flutter وغيره ما يدعم البحث السريع)
        for (r in roots) {
            val b = walkFind(r)
            if (b != null) return Pair(b, r)
        }
        return null
    }

    /** 0 = مو زر قبول، 1 = زر قبول ظاهر، 2 = زر قبول بس مو ظاهر (احتياطي) */
    private fun matchNode(n: AccessibilityNodeInfo): Int {
        val tx = (n.text ?: "").toString().trim()
        val ds = (n.contentDescription ?: "").toString().trim()
        val label = if (tx.isNotEmpty()) tx else ds
        // الزر نص قصير؛ الجمل الطويلة اللي فيها "قبول" مو أزرار
        if (label.isEmpty() || label.length > 25) return 0
        val low = (tx + " " + ds).lowercase(Locale.ROOT)
        if (rejectWords.any { low.contains(it) }) return 0
        if (acceptWords.none { low.contains(it) }) return 0
        if (n.isVisibleToUser) return 1
        val r = Rect()
        n.getBoundsInScreen(r)
        return if (r.width() > 8 && r.height() > 8) 2 else 0
    }

    private fun quickFind(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (root.packageName?.toString() == packageName) return null
        var fallback: AccessibilityNodeInfo? = null
        for (w in acceptWords) {
            val list = root.findAccessibilityNodeInfosByText(w) ?: continue
            for (n in list) {
                val m = matchNode(n)
                if (m == 1) return n
                if (m == 2 && fallback == null) fallback = n
            }
        }
        return fallback
    }

    private fun walkFind(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (root.packageName?.toString() == packageName) return null
        var fallback: AccessibilityNodeInfo? = null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 400) {
            val node = queue.removeFirst()
            visited++
            val m = matchNode(node)
            if (m == 1) return node
            if (m == 2 && fallback == null) fallback = node
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        return fallback
    }

    private fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        var i = 0
        while (cur != null && i < 8) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
            i++
        }
        val r = Rect()
        n.getBoundsInScreen(r)
        if (r.width() < 8 || r.height() < 8) return false
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 5))
            .build()
        return dispatchGesture(g, null, null)
    }

    // ---------- قراءة الطلب ----------

    private fun readOffer(root: AccessibilityNodeInfo): Offer {
        val out = ArrayList<String>(64)
        collect(root, out, 0)
        return OfferParser.parse(out)
    }

    private fun collect(n: AccessibilityNodeInfo, out: MutableList<String>, depth: Int) {
        if (depth > 30) return
        n.text?.toString()?.trim()?.let { if (it.isNotEmpty()) out.add(it) }
        n.contentDescription?.toString()?.trim()?.let { if (it.isNotEmpty()) out.add(it) }
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            collect(c, out, depth + 1)
        }
    }

    private fun rejectReason(o: Offer, p: Prefs): String? {
        if (p.ruleDist && o.km != null && o.km > p.maxKm) return "المسافة ${o.km} أطول من ${p.maxKm}"
        if (p.ruleMin && o.minutes != null && o.minutes > p.maxMin) return "الوقت ${o.minutes} أطول من ${p.maxMin}"
        return null
    }

    // ---------- التعليق الصوتي ----------

    private fun announce(o: Offer) {
        if (!prefs.voice || !ttsReady) return
        val mode = prefs.voiceMode
        val parts = ArrayList<String>(3)
        parts.add("تم قبول الطلب")
        if ((mode == 0 || mode == 1) && o.destination != null) parts.add("الوجهة ${o.destination}")
        if ((mode == 0 || mode == 2) && o.km != null) parts.add("المسافة ${fmt(o.km)} كيلو")
        tts?.speak(parts.joinToString("، "), TextToSpeech.QUEUE_FLUSH, null, "accepted")
    }

    private fun fmt(d: Double): String =
        if (d % 1.0 == 0.0) d.toInt().toString() else "%.1f".format(Locale.US, d)
}
