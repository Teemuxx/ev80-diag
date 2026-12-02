package io.github.ev80diag.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.ev80diag.calc.SocTracker
import io.github.ev80diag.data.store.Ev80Database
import io.github.ev80diag.profile.ActiveProfile
import io.github.ev80diag.data.store.SampleEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ExportFormat { BUNDLE, CSV, CANDUMP }

object SessionExporter {
    const val CSV_HEADER = "ts_ms,pack_v,pack_a,soc_bms,soc_app,insulation_kohm,temp_avg,temp_min,temp_max,cell_min_mv,cell_max_mv,energy_kwh"

    fun samplesCsv(samples: List<SampleEntity>): Sequence<String> = sequenceOf(CSV_HEADER) + samples.asSequence().map { s ->
        listOf(s.tsMs, s.packV, s.packA, s.socBms, s.socApp, s.insulationKOhm, s.tempAvg, s.tempMin, s.tempMax, s.cellMinMv, s.cellMaxMv, s.energyKwh)
            .joinToString(",") { it?.toString() ?: "" }
    }

    /** Builds the file for [sessionId] in the cache's share folder (shares older than an hour are removed), or null if there is nothing to export. */
    suspend fun build(ctx: Context, sessionId: Long, format: ExportFormat, withPhotos: Boolean = true): File? = withContext(Dispatchers.IO) {
        val db = Ev80Database.get(ctx)
        val s = db.sessions().byId(sessionId) ?: return@withContext null
        // older shares go after an hour; a receiving app may still be uploading the last one
        val dir = File(ctx.cacheDir, "share").apply { mkdirs(); listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() } }
        val profile = db.profiles().byId(s.profileId)?.name ?: "EV80"
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(s.startMs))
        val base = "ev80_${profile.replace(Regex("[^A-Za-z0-9_-]"), "_")}_${stamp}_${s.type.lowercase(Locale.US)}"
        val samples = db.samples().listForSession(sessionId)
        val raw = s.rawLogPath?.let(::File)?.takeIf { it.exists() }
        when (format) {
            ExportFormat.BUNDLE -> {
                val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
                val meta = SessionMeta(appVersion = version, adapter = s.adapterName ?: s.adapterKind,
                    // the LX's times are chunk arrival times (one per 0.2 s read), written to the millisecond
                    timestampResolutionMs = when (s.adapterKind) { "GS_USB" -> 10; else -> 1 },
                    type = s.type, outcome = s.outcome, startMs = s.startMs, endMs = s.endMs, chargerName = s.chargerName,
                    chargedKwh = s.chargedKwh, framesTotal = s.framesTotal, droppedFrames = s.droppedFrames, profileName = profile)
                val markRows = db.marks().forSession(s.id)
                val photos = if (withPhotos) markRows.mapNotNull { it.photoPath }.map(::File) else emptyList()
                val audio = if (withPhotos) markRows.mapNotNull { it.audioPath }.map(::File) else emptyList()
                BundleWriter.write(File(dir, "$base.ev80"), meta, raw, s.marksPath?.let(::File), samplesCsv(samples), markRows, photos, audio)
            }
            ExportFormat.CSV -> File(dir, "$base.csv").also { f -> f.bufferedWriter().use { w -> samplesCsv(samples).forEach { w.appendLine(it) } } }
            ExportFormat.CANDUMP -> raw?.copyTo(File(dir, "$base.log.gz"), overwrite = true)
        }
    }

    /** Everything recorded for a van (default: the active one) as one zip ([ProfileExport]), or null when nothing is recorded yet. */
    suspend fun buildAll(ctx: Context, profileId: Long? = null): File? = withContext(Dispatchers.IO) {
        val db = Ev80Database.get(ctx)
        val profile = profileId?.let { db.profiles().byId(it) } ?: ActiveProfile.current(ctx)
        val sessions = db.sessions().listForProfile(profile.id)
        if (sessions.isEmpty()) return@withContext null
        // each bundle moves to its own folder: two sessions of the same minute share a bundle name
        val tmp = File(ctx.cacheDir, "share/all_tmp").apply { deleteRecursively() }
        try {
            // photos and voice notes travel once, at the top level of the zip, not inside every bundle
            val bundles = sessions.mapNotNull { s ->
                build(ctx, s.id, ExportFormat.BUNDLE, withPhotos = false)?.let { f -> s.id to File(File(tmp, s.id.toString()).apply { mkdirs() }, f.name).also { f.renameTo(it) } }
            }
            val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
            val json = ProfileExport.profileJson(profile, SocTracker.capacityOf(profile.id), version, System.currentTimeMillis(), sessions.size)
            val cells = sequence {   // paged, so a long history never sits in memory at once
                var after = Long.MIN_VALUE; var first = true
                while (true) {
                    val page = db.cellSnapshots().page(profile.id, after, 2_000)
                    yieldAll(ProfileExport.cellsCsv(page, header = first)); first = false
                    if (page.size < 2_000) break
                    after = page.last().tsMs
                }
            }
            val marks = db.marks().listForProfile(profile.id)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val name = "ev80_${profile.name.replace(Regex("[^A-Za-z0-9_-]"), "_")}_all_$stamp.zip"
            ProfileExport.write(File(File(ctx.cacheDir, "share"), name), json, ProfileExport.sessionsCsv(sessions),
                ProfileExport.marksCsv(marks), bundles, cells, marks.mapNotNull { it.photoPath }.map(::File).filter { it.exists() },
                marks.mapNotNull { it.audioPath }.map(::File).filter { it.exists() })
        } finally {
            tmp.deleteRecursively()
        }
    }

    fun mimeOf(f: File) = when {
        f.name.endsWith(".csv") -> "text/csv"; f.name.endsWith(".gz") -> "application/gzip"; f.name.endsWith(".txt") -> "text/plain"
        else -> "application/zip"
    }

    fun share(ctx: Context, file: File, titleRes: Int) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType(mimeOf(file)).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, ctx.getString(titleRes)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The debug log (both files) plus app and phone details as one text file, to share like a session. */
    suspend fun buildDebugReport(ctx: Context): File = withContext(Dispatchers.IO) {
        val now = Date()
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        val header = listOf(
            "EV80-diag $version (${ctx.packageName})",
            "Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
            "Created ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(now)}",
        )
        val name = "ev80_debug_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(now)}.txt"
        DebugReport.write(File(File(ctx.cacheDir, "share"), name), File(ctx.filesDir, "logs"), header)
    }
}
