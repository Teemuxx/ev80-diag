package io.github.ev80diag.data

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An exported schema file is history: a build with the entity changed but the version not yet raised overwrites it, and
 * the auto-migration then has nothing to do (phone, 2026-11-11: 0.5 crashed on the 0.4 database). Keep each one as shipped.
 */
class SchemaHistoryTest {
    private fun columns(version: Int, table: String): List<String> {
        val f = File("schemas/io.github.ev80diag.data.store.Ev80Database/$version.json")
        val entities = JSONObject(f.readText()).getJSONObject("database").getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            if (e.getString("tableName") == table) return (0 until e.getJSONArray("fields").length()).map { e.getJSONArray("fields").getJSONObject(it).getString("columnName") }
        }
        error("no table $table in $version")
    }

    private fun hash(version: Int) =
        JSONObject(File("schemas/io.github.ev80diag.data.store.Ev80Database/$version.json").readText()).getJSONObject("database").getString("identityHash")

    @Test fun v3_markHasNoPhotoColumn_v4Has() {
        assertEquals(listOf("id", "profileId", "sessionId", "tsMs", "text"), columns(3, "mark"))
        assertTrue(columns(4, "mark").contains("photoPath"))
    }

    /** The identity hash of the 0.4.0 database (commit e0f2779): the schema file for version 3 must stay exactly that. */
    @Test fun v3_isTheShippedSchema() = assertEquals("63a5119c054357d49a551bbe58836423", hash(3))

    /** The 0.5 database (commit b23ce20); 0.6 added the mark's voice note in version 5. */
    @Test fun v4_isTheShippedSchema() = assertEquals("734f5041d8a21e9295e5bc2d26dd0054", hash(4))

    @Test fun v4_markHasNoAudioColumn_v5Has() {
        assertTrue(columns(4, "mark").none { it == "audioPath" })
        assertTrue(columns(5, "mark").contains("audioPath"))
    }
}
