package io.github.ev80diag.backup

import io.github.ev80diag.data.store.CellBlob
import io.github.ev80diag.data.store.CellSnapshotEntity
import io.github.ev80diag.data.store.MarkEntity
import io.github.ev80diag.data.store.ProfileEntity
import io.github.ev80diag.data.store.SampleEntity
import io.github.ev80diag.data.store.SessionEntity
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException
import java.util.zip.ZipFile
import org.json.JSONException
import org.json.JSONObject

enum class RestoreError { NOT_A_BACKUP, NEWER_SCHEMA, CORRUPT, NO_SPACE }

sealed interface RestoreResult {
    data class Ok(val profileId: Long, val sessions: Int) : RestoreResult
    /** [profileId]: the van already created when it failed (the caller removes it), null if none yet. */
    data class Failed(val reason: RestoreError, val profileId: Long?) : RestoreResult
}

/**
 * Reads a van backup (the "Export all" zip, schema 1 from 0.4 or schema 2) into a [RestoreSink]. Nothing is held in memory
 * beyond one batch: each session bundle is copied to [tmpDir], read and deleted; samples and cell snapshots go out in
 * batches of at most [BATCH].
 */
object BackupReader {
    const val BATCH = 1000
    private const val SCHEMA = 2
    /** A backup whose van name is blank restores as this. */
    const val DEFAULT_NAME = "EV80"

    /** The van's name from profile.json, or null when this is not a backup. */
    /** The van name [read] will use, or null when [zip] is not a backup. */
    fun peekName(zip: File): String? = try {
        ZipFile(zip).use { z -> z.getEntry("profile.json")?.let { JSONObject(z.getInputStream(it).bufferedReader().readText()).optString("profileName").ifBlank { DEFAULT_NAME } } }
    } catch (_: IOException) { null } catch (_: JSONException) { null }

    suspend fun read(zip: File, sink: RestoreSink, tmpDir: File, nameOverride: String? = null): RestoreResult {
        var profileId: Long? = null
        return try {
            ZipFile(zip).use { z ->
                val meta = z.getEntry("profile.json")?.let { JSONObject(z.getInputStream(it).bufferedReader().readText()) }
                    ?: return RestoreResult.Failed(RestoreError.NOT_A_BACKUP, null)
                if (meta.optInt("schema", 1) > SCHEMA) return RestoreResult.Failed(RestoreError.NEWER_SCHEMA, null)
                val capacity = if (meta.isNull("capacityAh")) null else meta.optDouble("capacityAh").toFloat().takeIf { it > 0f }
                val van = ProfileEntity(name = nameOverride ?: meta.optString("profileName").ifBlank { DEFAULT_NAME },
                    createdMs = meta.optLong("createdMs", 0L), vin = meta.nullableString("vin"), notes = meta.nullableString("notes"),
                    lastOdoKm = meta.nullableDouble("lastOdoKm"), lastChargeKwh = meta.nullableDouble("lastChargeKwh"),
                    lastSeenMs = if (meta.isNull("lastSeenMs")) null else meta.optLong("lastSeenMs"))
                val pid = sink.profile(van, capacity).also { profileId = it }

                val newIds = HashMap<Long, Long>()
                z.entry("sessions.csv")?.let { e ->
                    for (row in rows(z, e)) {
                        val s = sessionOf(row, pid)
                        newIds[s.id] = restoreSession(z, s, pid, sink, tmpDir)
                    }
                }
                fun folder(dir: String) = z.entries().asSequence().filter { it.name.startsWith("$dir/") && !it.isDirectory }
                    .associate { it.name.removePrefix("$dir/") to it }
                val photos = folder("photos")
                val audio = folder("audio")          // 0.6 and later; older backups have no audio column
                z.entry("marks.csv")?.let { e ->
                    for (row in rows(z, e)) {
                        val photo = row.getOrNull(3)?.takeIf { it.isNotEmpty() && it in photos }?.let { name ->
                            sink.photoFile(name).also { f -> z.getInputStream(photos.getValue(name)).use { it.copyToFile(f) } }
                        }
                        val voice = row.getOrNull(4)?.takeIf { it.isNotEmpty() && it in audio }?.let { name ->
                            sink.audioFile(name).also { f -> z.getInputStream(audio.getValue(name)).use { it.copyToFile(f) } }
                        }
                        sink.mark(MarkEntity(profileId = pid, sessionId = row[1].toLongOrNull()?.let { newIds[it] }, tsMs = row[0].toLong(),
                            text = row[2], photoPath = photo?.path, audioPath = voice?.path))
                    }
                }
                z.entry("cells.csv.gz")?.let { e ->
                    val batch = ArrayList<CellSnapshotEntity>(BATCH)
                    GZIPInputStream(z.getInputStream(e)).reader(Charsets.UTF_8).let { r ->
                        for (row in Csv.records(r).drop(1)) {
                            batch += CellSnapshotEntity(pid, row[0].toLong(), CellBlob.pack(IntArray(row.size - 2) { row[it + 2].toInt() }), row[1] == "1")
                            if (batch.size == BATCH) { sink.cells(batch.toList()); batch.clear() }
                        }
                    }
                    if (batch.isNotEmpty()) sink.cells(batch.toList())
                }
                RestoreResult.Ok(pid, newIds.size)
            }
        } catch (e: ZipException) {
            if (profileId == null) RestoreResult.Failed(RestoreError.NOT_A_BACKUP, null) else RestoreResult.Failed(RestoreError.CORRUPT, profileId)
        } catch (e: IOException) {
            val noSpace = e.message?.contains("ENOSPC") == true || e.message?.contains("No space", ignoreCase = true) == true
            RestoreResult.Failed(if (noSpace) RestoreError.NO_SPACE else if (profileId == null) RestoreError.NOT_A_BACKUP else RestoreError.CORRUPT, profileId)
        } catch (e: JSONException) {
            RestoreResult.Failed(if (profileId == null) RestoreError.NOT_A_BACKUP else RestoreError.CORRUPT, profileId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e                            // not a damaged backup: the caller cleans up
        } catch (e: RuntimeException) {       // NumberFormatException, missing fields in a damaged csv
            RestoreResult.Failed(RestoreError.CORRUPT, profileId)
        }
    }

    private fun ZipFile.entry(name: String) = getEntry(name)
    private fun InputStream.copyToFile(f: File) { f.outputStream().use { copyTo(it) } }

    /** Data rows of a csv entry (the header is dropped). */
    private fun rows(z: ZipFile, e: java.util.zip.ZipEntry): Sequence<List<String>> = Csv.records(InputStreamReader(z.getInputStream(e), Charsets.UTF_8)).drop(1)

    private fun sessionOf(r: List<String>, pid: Long) = SessionEntity(
        id = r[0].toLong(), profileId = pid, type = r[1], outcome = r[2].ifEmpty { null }, startMs = r[3].toLong(), endMs = r[4].toLongOrNull(),
        chargerName = r[5].ifEmpty { null }, chargedKwh = r[6].toDoubleOrNull(), distanceKm = r[7].toDoubleOrNull(), driveKwh = r[8].toDoubleOrNull(),
        adapterKind = r[9], adapterName = r[10].ifEmpty { null }, framesTotal = r[11].toLong(), droppedFrames = r[12].toLong(),
    )

    /** Copies the session's bundle apart, puts its files out, inserts the session, then streams its samples. Returns the new id. */
    private suspend fun restoreSession(z: ZipFile, s: SessionEntity, pid: Long, sink: RestoreSink, tmpDir: File): Long {
        val bundle = z.entries().asSequence().firstOrNull { it.name.startsWith("sessions/${s.id}_") }
        if (bundle == null) return sink.session(s.copy(id = 0))
        tmpDir.mkdirs()
        val tmp = File.createTempFile("bundle", ".ev80", tmpDir)
        try {
            z.getInputStream(bundle).use { it.copyToFile(tmp) }
            ZipFile(tmp).use { b ->
                val raw = b.getEntry("can.log.gz")?.let { e -> sink.file("s${s.id}_can.log.gz").also { f -> b.getInputStream(e).use { it.copyToFile(f) } } }
                val marks = b.getEntry("session.marks")?.let { e -> sink.file("s${s.id}.marks").also { f -> b.getInputStream(e).use { it.copyToFile(f) } } }
                val newId = sink.session(s.copy(id = 0, rawLogPath = raw?.path, marksPath = marks?.path))
                b.getEntry("samples.csv.gz")?.let { e ->
                    val batch = ArrayList<SampleEntity>(BATCH)
                    GZIPInputStream(b.getInputStream(e)).reader(Charsets.UTF_8).let { r ->
                        for (c in Csv.records(r).drop(1)) {
                            fun d(i: Int) = c.getOrNull(i)?.toDoubleOrNull()
                            batch += SampleEntity(newId, c[0].toLong(), d(1), d(2), d(3), d(4), d(5), d(6), d(7), d(8), d(9), d(10), d(11))
                            if (batch.size == BATCH) { sink.samples(batch.toList()); batch.clear() }
                        }
                    }
                    if (batch.isNotEmpty()) sink.samples(batch.toList())
                }
                return newId
            }
        } finally {
            tmp.delete()
        }
    }

    private fun JSONObject.nullableString(k: String): String? = if (isNull(k)) null else optString(k).ifEmpty { null }
    private fun JSONObject.nullableDouble(k: String): Double? = if (isNull(k)) null else optDouble(k).takeUnless { it.isNaN() }
}
