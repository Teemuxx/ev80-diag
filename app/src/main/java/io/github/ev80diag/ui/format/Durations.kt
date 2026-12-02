package io.github.ev80diag.ui.format

/** "1:05" for 65 minutes; minutes are rounded to the nearest, never negative. */
fun hoursMinutes(ms: Long): String {
    val m = ((ms.coerceAtLeast(0) + 30_000) / 60_000)
    return "%d:%02d".format(m / 60, m % 60)
}
