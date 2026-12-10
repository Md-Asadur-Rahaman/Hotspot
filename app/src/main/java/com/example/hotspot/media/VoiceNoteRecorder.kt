package com.example.hotspot.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Lifecycle-safe voice note recorder. Caller must request RECORD_AUDIO before start(). */
class VoiceNoteRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var output: File? = null
    @Suppress("DEPRECATION")
    @Synchronized fun start(): File {
        check(recorder == null) { "A recording is already active" }
        val file = File(context.cacheDir, "voice-${System.currentTimeMillis()}.m4a")
        val instance = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            instance.setAudioSource(MediaRecorder.AudioSource.MIC)
            instance.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            instance.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            instance.setAudioEncodingBitRate(96_000)
            instance.setAudioSamplingRate(44_100)
            instance.setOutputFile(file.absolutePath)
            instance.prepare(); instance.start()
            recorder = instance; output = file
            return file
        } catch (error: Exception) {
            runCatching { instance.reset(); instance.release() }; file.delete(); throw error
        }
    }
    @Synchronized fun stop(): File? {
        val active = recorder ?: return null
        val file = output
        return try { active.stop(); file } catch (_: RuntimeException) { file?.delete(); null }
        finally { runCatching { active.reset(); active.release() }; recorder = null; output = null }
    }
    @Synchronized fun cancel() { runCatching { recorder?.stop() }; runCatching { recorder?.release() }; recorder = null; output?.delete(); output = null }
}
