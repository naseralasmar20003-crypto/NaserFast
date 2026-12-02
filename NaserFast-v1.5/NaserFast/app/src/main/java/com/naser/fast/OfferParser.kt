package com.naser.fast

import java.util.Locale

data class Offer(
    val amount: Double?,
    val km: Double?,
    val minutes: Double?,
    val destination: String?,
    val missingDest: Boolean,
    val raw: String
)

object OfferParser {

    private val amountRx = Regex(
        """(?:JOD|JD|د\.?\s?أ|دينار)\s*([0-9]+(?:[.,][0-9]+)?)|([0-9]+(?:[.,][0-9]+)?)\s*(?:JOD|JD|د\.?\s?أ|دينار)""",
        RegexOption.IGNORE_CASE
    )
    private val kmRx = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*(?:km|كم|كيلو)""", RegexOption.IGNORE_CASE)
    private val minRx = Regex(
        """([0-9]+(?:[.,][0-9]+)?)\s*(?:mins|min|دقيقة|دقائق|د(?!\p{L}))""",
        RegexOption.IGNORE_CASE
    )
    private val destLabelRx = Regex(
        """^(?:الوجهة|وجهة|الى|إلى|destination|drop[\s-]?off|to)\s*[:：\-]?\s*(.*)$""",
        RegexOption.IGNORE_CASE
    )
    private val noDestHints = listOf(
        "no destination", "destination not", "unknown destination",
        "بدون وجهة", "بدون الوجهة", "الوجهة غير", "لا توجد وجهة"
    )

    /** يحوّل الأرقام العربية-الهندية إلى لاتينية */
    private fun normDigits(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(
            when (c) {
                in '٠'..'٩' -> '0' + (c - '٠')
                in '۰'..'۹' -> '0' + (c - '۰')
                else -> c
            }
        )
        return sb.toString()
    }

    private fun num(s: String?): Double? = s?.replace(',', '.')?.toDoubleOrNull()

    fun parse(texts: List<String>): Offer {
        val lines = texts.map { normDigits(it) }
        val raw = lines.joinToString("\n")
        val low = raw.lowercase(Locale.ROOT)

        val amount = amountRx.find(raw)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }.let { num(it) }
        val km = num(kmRx.find(raw)?.groupValues?.get(1))
        val mins = num(minRx.find(raw)?.groupValues?.get(1))
        val missing = noDestHints.any { low.contains(it) }

        var dest: String? = null
        if (!missing) {
            for ((i, l) in lines.withIndex()) {
                val m = destLabelRx.find(l.trim()) ?: continue
                val inline = m.groupValues[1].trim()
                dest = if (inline.isNotEmpty()) inline else lines.getOrNull(i + 1)?.trim()
                if (!dest.isNullOrBlank()) break
            }
        }
        return Offer(amount, km, mins, dest?.takeIf { it.isNotBlank() }, missing, raw)
    }
}
