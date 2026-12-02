package io.github.ev80diag.calc

/**
 * Range from the BMS SOC (owner decision 2026-11-18; backtest on 447 snapshots of 5 trips, ET and Lytee, 2026-11-18:
 * bias +17 %, MAE 10.6 km against +36 % / 19.7 km for the 0.5 method and +28 % / 13.1 km for the dash).
 *
 * Energy left = (SOC − [RESERVE_SOC]) × [KWH_PER_POINT]. The reserve is where the dash range reads 0
 * (0x08A = 2.1115 × SOC − 22.6), so the two compare. Consumption leans on the van's long-run average ([prior]):
 * terrain makes any short window a poor forecast, so the last 40 km only move it by a quarter.
 * Not modelled: the BMS's faster SOC fall below about 50 % on some drives (+41 to +49 % error on those).
 */
object RangeEstimator {
    const val RESERVE_SOC = 10.7
    const val KWH_PER_POINT = 0.47
    /** Without 50 km of stored drives: about the average of both vans (ET 24.5, Lytee 26 kWh/100 km). */
    const val DEFAULT_PRIOR_KWH_PER_100 = 25.0
    const val PRIOR_MIN_KM = 50.0
    const val TRAIL_WINDOW_KM = 40.0
    private const val TRAIL_WEIGHT = 0.25
    /** The band covered 84 % of the backtest snapshots. */
    const val BAND_LOW = 0.6
    const val BAND_HIGH = 1.15
    /** Below this a consumption is not a drive (parked with the heater on, long downhill). */
    private const val MIN_KWH_PER_100 = 5.0

    /** The van's stored average when there are at least [PRIOR_MIN_KM] of drives, else the default. */
    fun prior(storedKm: Double, storedKwh: Double): Double =
        if (storedKm >= PRIOR_MIN_KM && storedKwh > 0) storedKwh / storedKm * 100.0 else DEFAULT_PRIOR_KWH_PER_100

    /** [trailKwhPer100] over the last [trailKm] (up to 40) of the open drive, or null. */
    fun consumption(prior: Double, trailKwhPer100: Double?, trailKm: Double): Double =
        if (trailKwhPer100 == null) prior
        else prior + TRAIL_WEIGHT * minOf(1.0, trailKm / TRAIL_WINDOW_KM) * (trailKwhPer100 - prior)

    fun rangeKm(socBms: Double?, kwhPer100: Double?): Double? {
        if (socBms == null || kwhPer100 == null || kwhPer100 < MIN_KWH_PER_100) return null
        return maxOf(0.0, socBms - RESERVE_SOC) * KWH_PER_POINT / kwhPer100 * 100.0
    }
}
