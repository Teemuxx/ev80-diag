package io.github.ev80diag.charging

/**
 * Live numbers of one charge session. Current is negative while charging (0x550), so power = -V*A.
 *
 * Time to full (2026-11-18 analysis of 4 ET sessions, docs in the notes): the charge runs at about constant power to
 * 97.5 % BMS SOC and then tapers to "complete" in about 3.5 minutes. So: energy to 97.5 % at [KWH_PER_POINT] per BMS
 * point, divided by the median power of the last 2 minutes, plus the tail. Backtest error +9.1, +4.5, +0.9, −5.8 %
 * (the 0.5 model: +14 to +29 %). Unknown in the first 3 minutes of charging, while the power still settles.
 */
class ChargeMetrics {
    var powerKw = 0.0; private set
    var chargedKwh = 0.0; private set
    var elapsedMs = 0L; private set
    private var firstTs = -1L
    private var lastTs = -1L
    private var chargingSinceTs = -1L
    private var socBms: Double? = null
    /** One power value per second over the last [MEDIAN_WINDOW_MS]. */
    private val recent = ArrayDeque<Pair<Long, Double>>()

    fun onSample(tsMs: Long, packV: Double, packA: Double, socBms: Double?) {
        val p = if (packA < 0) -packV * packA / 1000.0 else 0.0
        if (firstTs < 0) firstTs = tsMs
        if (lastTs >= 0) {
            val dt = tsMs - lastTs
            if (dt in 1..MAX_GAP_MS) chargedKwh += (powerKw + p) / 2.0 * dt / 3_600_000.0
        }
        lastTs = tsMs
        elapsedMs = tsMs - firstTs
        powerKw = p
        if (chargingSinceTs < 0 && p >= MIN_POWER_KW) chargingSinceTs = tsMs
        if (recent.isEmpty() || tsMs - recent.last().first >= 1_000) recent.addLast(tsMs to p)
        while (recent.isNotEmpty() && tsMs - recent.first().first > MEDIAN_WINDOW_MS) recent.removeFirst()
        if (socBms != null) this.socBms = socBms
    }

    /** Minutes until the BMS reports full, or null if it can't be estimated yet. */
    fun timeToFullMin(): Double? {
        val soc = socBms ?: return null
        if (soc >= TAPER_SOC) return maxOf(0.0, TAIL_MIN * (100.0 - soc) / (100.0 - TAPER_SOC))
        if (powerKw < MIN_POWER_KW || chargingSinceTs < 0 || lastTs - chargingSinceTs < SETTLE_MS) return null
        val p = median(recent.map { it.second }) ?: return null
        if (p < MIN_POWER_KW) return null
        return (TAPER_SOC - soc) * KWH_PER_POINT / p * 60.0 + TAIL_MIN
    }

    private fun median(v: List<Double>): Double? {
        if (v.isEmpty()) return null
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    private companion object {
        const val MAX_GAP_MS = 10_000L
        const val MIN_POWER_KW = 1.0
        const val MEDIAN_WINDOW_MS = 120_000L
        const val SETTLE_MS = 180_000L
        /** kWh per BMS SOC point while charging (ET 0.565, Lytee 0.568; 2026-11-18). */
        const val KWH_PER_POINT = 0.565
        const val TAPER_SOC = 97.5
        const val TAIL_MIN = 3.5
    }
}
