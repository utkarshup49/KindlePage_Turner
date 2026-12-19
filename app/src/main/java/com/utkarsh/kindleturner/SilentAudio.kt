package com.utkarsh.kindleturner

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

// Plays silence on a loop. Used only in Compatibility mode.
//
// On some phones (Android 12-15 with a certain system setting, e.g. Pixels),
// the volume keys only reach an app while it is "playing music". This keeps a
// silent track playing so the keys change the media volume, which the service
// notices and turns into a page turn. It does not take audio focus, so your
// own music or podcast keeps playing.
class SilentAudio {

    private var track: AudioTrack? = null

    fun start() {
        if (track != null) return

        val sampleRate = 8000
        val frames = sampleRate          // one second of silence, looped forever
        val silence = ShortArray(frames) // all zeros

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        try {
            val newTrack = AudioTrack(
                attributes,
                format,
                frames * 2, // bytes: 2 bytes per 16-bit sample
                AudioTrack.MODE_STATIC,
                AudioManager.AUDIO_SESSION_ID_GENERATE
            )
            newTrack.write(silence, 0, silence.size)
            newTrack.setLoopPoints(0, frames, -1) // -1 = loop forever
            newTrack.play()
            track = newTrack
        } catch (e: Exception) {
            track = null
        }
    }

    fun stop() {
        val current = track ?: return
        try {
            current.stop()
        } catch (e: IllegalStateException) {
            // already stopped
        }
        current.release()
        track = null
    }
}
