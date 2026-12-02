package io.github.ev80diag.battery

/**
 * Battery sensor temperature bands for the Charging screen. The steps follow what the BMS did on ET in the cold week of
 * 2026-11-17 to 11-28 (measured, two DC sessions): 59-60 A at a coldest sensor of 6 °C, 69-70 A at 7 °C, 79-80 A from
 * 8 °C up. No DC start below 6 °C was recorded, so 1-5 °C and below 0 °C are cold bands without measurements. The warm
 * bands are assumptions (the pack never went above 27 °C in the recordings).
 */
enum class TempBand(val range: IntRange) {
    FREEZING(Int.MIN_VALUE..0),
    COLD(1..5),
    /** The BMS lowers the DC current (59-70 A). */
    LIMITED(6..7),
    NORMAL(8..30),
    WARM(31..40),
    HOT(41..Int.MAX_VALUE);

    companion object {
        /** Coldest sensor below this: the DC current is lowered. */
        const val FULL_CURRENT_FROM_C = 8
        fun of(celsius: Int): TempBand = entries.first { celsius in it.range }
    }
}
