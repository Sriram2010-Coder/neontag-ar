package com.neontag.ar.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.neontag.ar.model.WeaponCategory
import com.neontag.ar.model.WeaponType
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class SoundSynth {
    private val sampleRate = 22050

    fun playWeaponShot(weapon: WeaponType) {
        when (weapon.category) {
            WeaponCategory.SNIPER -> playSweep(1400.0, 75.0, 260, 0.72f, noiseMix = 0.35f) // Heavy AWP boom
            WeaponCategory.SHOTGUN -> playSweep(600.0, 65.0, 210, 0.70f, noiseMix = 0.65f) // SPAS-12 blast
            WeaponCategory.PISTOL -> playSweep(1800.0, 140.0, 175, 0.60f, noiseMix = 0.25f) // Deagle .50 snap
            WeaponCategory.SMG -> playSweep(1550.0, 340.0, 80, 0.40f, noiseMix = 0.20f) // MP5 / P90 crisp zip
            WeaponCategory.ASSAULT -> playSweep(1150.0, 180.0, 125, 0.52f, noiseMix = 0.30f) // AK-47 / M4A1 punch
        }
    }

    fun playLaserPulse() = playWeaponShot(WeaponType.M4A1)
    fun playRailShot() = playWeaponShot(WeaponType.DEAGLE_50)

    fun playHitConfirm() {
        playSweep(startHz = 960.0, endHz = 1480.0, durationMs = 75, amplitude = 0.45f)
    }

    fun playKillConfirm() {
        playSweep(startHz = 700.0, endHz = 1650.0, durationMs = 170, amplitude = 0.55f)
    }

    fun playCooldownVent() {
        playSweep(startHz = 320.0, endHz = 980.0, durationMs = 220, amplitude = 0.40f, noiseMix = 0.25f)
    }

    fun playFlashBang() {
        playSweep(startHz = 2400.0, endHz = 1750.0, durationMs = 260, amplitude = 0.50f)
    }

    private fun playSweep(
        startHz: Double,
        endHz: Double,
        durationMs: Int,
        amplitude: Float,
        noiseMix: Float = 0f
    ) {
        thread(isDaemon = true) {
            runCatching {
                val numSamples = (sampleRate * durationMs) / 1000
                val buffer = ShortArray(numSamples)
                var phase = 0.0
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / numSamples
                    val freq = startHz + (endHz - startHz) * t
                    val envelope = exp(-3.5 * t)
                    phase += 2.0 * PI * freq / sampleRate
                    val tone = sin(phase)
                    val noise = (Random.nextDouble() * 2.0 - 1.0)
                    val sample = (tone * (1.0 - noiseMix) + noise * noiseMix) * envelope * amplitude
                    buffer[i] = (sample * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(buffer.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(buffer, 0, buffer.size)
                track.play()
                Thread.sleep(durationMs.toLong() + 40L)
                track.release()
            }
        }
    }
}
