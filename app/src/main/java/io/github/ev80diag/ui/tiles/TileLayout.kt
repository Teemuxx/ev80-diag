package io.github.ev80diag.ui.tiles

import io.github.ev80diag.data.KeyValue
import io.github.ev80diag.signals.SignalTable

/** A tile layout, stored as "KIND", "CONS_LAST_MIN:minutes" or "SIGNAL:key", joined with ';'. Broken slots fall back to the default. */
object TileLayout {
    /** The six tiles on Live (0.6; the Tiles screen and its 8-tile layout are gone). */
    val LIVE_DEFAULT: List<TileSpec> = listOf(
        TileKind.SOC_BMS, TileKind.RANGE_APP, TileKind.SPEED,
        TileKind.CONS_NOW, TileKind.V12, TileKind.TEMP_BATT_AVG,
    ).map { TileSpec(it) }
    val MINUTES = 1..600
    const val DEFAULT_MINUTES = 15

    fun encode(tiles: List<TileSpec>): String = tiles.joinToString(";") { t ->
        when (t.kind) {
            TileKind.CONS_LAST_MIN -> "${t.kind.name}:${t.minutes}"
            TileKind.SIGNAL -> "${t.kind.name}:${t.key}"
            else -> t.kind.name
        }
    }

    fun decode(text: String?, default: List<TileSpec> = LIVE_DEFAULT): List<TileSpec> {
        val parts = text?.split(';').orEmpty()
        return List(default.size) { i -> parts.getOrNull(i)?.let(::parse) ?: default[i] }
    }

    private fun parse(p: String): TileSpec? {
        val f = p.split(':')
        val kind = TileKind.entries.firstOrNull { it.name == f[0] } ?: return null
        return when (kind) {
            TileKind.SIGNAL -> f.getOrNull(1)?.takeIf { k -> SignalTable.all.any { it.key == k } }?.let { TileSpec(kind, key = it) }
            TileKind.CONS_LAST_MIN -> f.getOrNull(1)?.toIntOrNull()?.takeIf { it in MINUTES }?.let { TileSpec(kind, minutes = it) }
            else -> TileSpec(kind)
        }
    }
}

/** The Live tiles, one layout for all vans (key `live_tiles`). */
class TileLayoutStore(private val kv: KeyValue, private val default: List<TileSpec> = TileLayout.LIVE_DEFAULT) {
    fun load(): List<TileSpec> = TileLayout.decode(kv.getString(KEY), default)
    fun save(tiles: List<TileSpec>) = kv.putString(KEY, TileLayout.encode(tiles))

    private companion object { const val KEY = "live_tiles" }
}
