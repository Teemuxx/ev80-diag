package io.github.ev80diag.calc

/** Distance and net energy of the open drive at [tsMs] (energy counted from the drive's start). */
data class DrivePoint(val tsMs: Long, val km: Double, val kwh: Double)

/** Consumption over a time window: [kwhPer100] null under [DriveSnapshot.LAST_MIN_KM]; [km] covered in it. */
data class WindowConsumption(val kwhPer100: Double?, val km: Double)

/**
 * Distance, net energy and consumption of one drive. [recentKm]: the distance [kwhPer100Recent] is taken over (≤ 40 km).
 * [minutePoints]: one checkpoint per minute of driving, oldest first, for "the last N minutes".
 */
data class DriveSnapshot(
    val km: Double, val kwh: Double, val kwhPer100Now: Double?, val kwhPer100Recent: Double?,
    val recentKm: Double = 0.0,
    val now: DrivePoint? = null,
    val minutePoints: List<DrivePoint> = emptyList(),
) {
    /** kWh/100 km over the last [minutes] of this drive (from its start if it is younger). */
    fun lastMinutes(minutes: Int): WindowConsumption {
        val n = now ?: return WindowConsumption(null, 0.0)
        val from = n.tsMs - minutes * 60_000L
        val start = minutePoints.lastOrNull { it.tsMs <= from } ?: minutePoints.firstOrNull() ?: return WindowConsumption(null, 0.0)
        val km = n.km - start.km
        return WindowConsumption(if (km >= LAST_MIN_KM) (n.kwh - start.kwh) / km * 100.0 else null, km)
    }

    companion object { const val LAST_MIN_KM = 0.5 }
}

/**
 * One instance per DRIVE session. Energy is net (discharge minus regen), integrated from pack V × A
 * (trapezoid, gaps > 2 s skipped). Consumption is energy per distance over a sliding odometer window:
 * "now" over 2 km, "recent" (for the range estimate) over up to 40 km once at least 2 km are in it.
 * Odometer frames reading 0 (seen at wake) or going backwards are ignored.
 */
class DriveMetrics {
    private data class Point(val km: Double, val kwh: Double)

    private var kwh = 0.0
    private var lastPackTs = -1L
    private var lastPowerKw = 0.0
    private var firstKm = -1.0
    private var lastKm = -1.0
    private val points = ArrayDeque<Point>()
    private var lastOdoTs = -1L
    private var minutePoints: List<DrivePoint> = emptyList()

    fun onPack(tsMs: Long, packV: Double, packA: Double) {
        val p = packV * packA / 1000.0
        if (lastPackTs >= 0) {
            val dt = tsMs - lastPackTs
            if (dt in 1..MAX_GAP_MS) kwh += (p + lastPowerKw) / 2.0 * dt / 3_600_000.0
        }
        lastPackTs = tsMs; lastPowerKw = p
    }

    fun onOdometer(tsMs: Long, km: Double) {
        if (km <= 0.0 || (lastKm >= 0 && km < lastKm)) return
        if (firstKm < 0) firstKm = km
        val moved = km != lastKm
        lastKm = km
        lastOdoTs = tsMs
        val lastMinute = minutePoints.lastOrNull()
        if (lastMinute == null || tsMs - lastMinute.tsMs >= MINUTE_MS)
            // the first checkpoint is the drive's start: energy used before the first odometer frame counts too
            minutePoints = (minutePoints + DrivePoint(tsMs, km - firstKm, if (minutePoints.isEmpty()) 0.0 else kwh)).takeLast(MAX_MINUTE_POINTS)
        // the odometer moves in 0.1 km steps: standing still (READY with the heater on) adds no point
        if (moved) points.addLast(Point(km, kwh)) else if (points.isNotEmpty()) points[points.size - 1] = Point(km, kwh)
        while (points.size > 2 && km - points[1].km >= RECENT_WINDOW_KM) points.removeFirst()
    }

    internal val windowPoints: Int get() = points.size

    fun snapshot(): DriveSnapshot {
        val km = if (firstKm < 0) 0.0 else lastKm - firstKm
        val recent = per100(RECENT_WINDOW_KM, RECENT_MIN_KM)
        val recentKm = if (recent == null || points.isEmpty()) 0.0
            else points.last().km - (points.firstOrNull { points.last().km - it.km <= RECENT_WINDOW_KM }?.km ?: points.last().km)
        return DriveSnapshot(km, kwh, per100(NOW_WINDOW_KM, MIN_KM), recent, recentKm,
            if (lastOdoTs >= 0) DrivePoint(lastOdoTs, km, kwh) else null, minutePoints)
    }

    /** kWh/100 km over the last [windowKm], null while less than [minKm] are in it. */
    private fun per100(windowKm: Double, minKm: Double): Double? {
        if (points.size < 2) return null
        val last = points.last()
        val first = points.firstOrNull { last.km - it.km <= windowKm } ?: return null
        val dist = last.km - first.km
        if (dist < minKm) return null
        return (last.kwh - first.kwh) / dist * 100.0
    }

    private companion object {
        const val MAX_GAP_MS = 2_000L
        const val NOW_WINDOW_KM = 2.0
        const val RECENT_WINDOW_KM = RangeEstimator.TRAIL_WINDOW_KM
        const val MIN_KM = 0.2
        const val RECENT_MIN_KM = 2.0
        const val MINUTE_MS = 60_000L
        /** Ten hours of minute checkpoints (the "last N minutes" tile allows up to 600). */
        const val MAX_MINUTE_POINTS = 601
    }
}
