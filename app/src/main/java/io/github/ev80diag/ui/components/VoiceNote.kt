package io.github.ev80diag.ui.components

import android.app.Application
import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import io.github.ev80diag.DebugLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Voice notes on marks (Experimental, 0.6): m4a files in filesDir/audio, for transcription on a laptop later. */
object VoiceNotes {
    const val MAX_MS = 5 * 60_000
    fun dir(ctx: Context) = File(ctx.filesDir, "audio").apply { mkdirs() }
    fun file(ctx: Context, tsMs: Long) = File(dir(ctx), "m_$tsMs.m4a")
}

/**
 * The Mark dialog's recorder and player. It lives in a ViewModel so a rotation does not cut a recording; [reset] ends
 * whatever runs and, unless the note was saved with the mark, deletes the file.
 */
class VoiceNoteModel(app: Application) : AndroidViewModel(app) {
    data class State(val recordingSinceMs: Long? = null, val path: String? = null, val playing: Boolean = false, val failed: Boolean = false)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null

    fun start() {
        reset(keepFile = false)
        val ctx = getApplication<Application>()
        val f = VoiceNotes.file(ctx, System.currentTimeMillis())
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(32_000)
            r.setAudioEncodingBitRate(48_000)
            r.setMaxDuration(VoiceNotes.MAX_MS)
            r.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) stop() }
            r.setOutputFile(f.path)
            r.prepare()
            r.start()
            recorder = r
            _state.value = State(recordingSinceMs = SystemClock.elapsedRealtime(), path = f.path)
        } catch (e: Exception) {
            DebugLog.log("voice note: start failed: $e")
            r.release(); f.delete()
            _state.value = State(failed = true)
        }
    }

    fun stop() {
        val r = recorder ?: return
        recorder = null
        val path = _state.value.path
        // stop() throws when nothing usable was recorded (stopped at once): then there is no note
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        if (!ok) path?.let { File(it).delete() }
        _state.value = State(path = if (ok) path else null, failed = !ok)
    }

    fun togglePlay() {
        val path = _state.value.path ?: return
        player?.let { it.release(); player = null; _state.value = _state.value.copy(playing = false); return }
        try {
            player = MediaPlayer().apply {
                setDataSource(path); prepare()
                setOnCompletionListener { release(); player = null; _state.value = _state.value.copy(playing = false) }
                start()
            }
            _state.value = _state.value.copy(playing = true)
        } catch (e: Exception) {
            DebugLog.log("voice note: play failed: $e")
            player?.release(); player = null
        }
    }

    /** Ends recording and playback; the file goes unless [keepFile] (it was saved with a mark). */
    fun reset(keepFile: Boolean) {
        recorder?.let { runCatching { it.stop() }; it.release() }; recorder = null
        player?.release(); player = null
        if (!keepFile) _state.value.path?.let { File(it).delete() }
        _state.value = State()
    }

    override fun onCleared() = reset(keepFile = false)
}

/** Plays a saved voice note (Experimental's list of marks). One at a time. */
object VoicePlayer {
    private var player: MediaPlayer? = null
    private val _playing = MutableStateFlow<String?>(null)
    val playing: StateFlow<String?> = _playing

    fun stop() { player?.release(); player = null; _playing.value = null }

    fun toggle(path: String) {
        val wasThis = _playing.value == path
        player?.release(); player = null; _playing.value = null
        if (wasThis || !File(path).exists()) return
        try {
            player = MediaPlayer().apply {
                setDataSource(path); prepare()
                setOnCompletionListener { release(); player = null; _playing.value = null }
                start()
            }
            _playing.value = path
        } catch (e: Exception) {
            DebugLog.log("voice note: play failed: $e")
            player?.release(); player = null
        }
    }
}
