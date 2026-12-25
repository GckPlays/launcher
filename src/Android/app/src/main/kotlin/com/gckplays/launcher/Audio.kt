package com.gckplays.launcher

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.media.audiofx.Equalizer
import android.util.Log
import com.gckplays.launcher.ui.Sound
import java.io.IOException

/**
 * Efeitos e música do menu. Os arquivos ficam fora do GitHub (veja o README): o que faltar fica mudo.
 * Uma falha de áudio nunca derruba o app.
 */
class Audio(private val context: Context) {
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(attributes).build()
    private val sounds = Sound.entries.mapNotNull { sound ->
        try { context.assets.openFd("Sounds/${sound.name.lowercase()}.wav").use { sound to pool.load(it, 1) } } catch (_: IOException) { null }
    }.toMap()

    private val manager = context.getSystemService(AudioManager::class.java)
    private var interrupted = false
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes).setWillPauseWhenDucked(false)
        .setOnAudioFocusChangeListener { change ->
            // Uma ligação ou a música de outro app para a do menu. Se for passageiro, ela volta.
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> { interrupted = false; if (wanted) player?.start() }
                AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { interrupted = true; if (player?.isPlaying == true) player?.pause() }
            }
        }.build()
    private var player: MediaPlayer? = null
    private var equalizer: Equalizer? = null
    private var tried = false
    private var wanted = false

    fun play(sound: Sound) { sounds[sound]?.let { pool.play(it, 0.8f, 0.8f, 1, 0, 1f) } }

    fun applyMusic(on: Boolean, volume: Float, muffled: Boolean) {
        if (on && !tried) load()
        val player = player ?: return
        // O ouvido percebe volume em escala não linear.
        val level = volume * volume * if (muffled) 0.62f else 1f
        player.setVolume(level, level)
        equalizer?.let { muffle(it, muffled) }
        if (on == wanted) return
        wanted = on
        if (on) {
            interrupted = manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!interrupted) player.start()
        } else {
            if (player.isPlaying) player.pause()
            manager.abandonAudioFocusRequest(focus)
        }
    }

    fun release() {
        equalizer?.release()
        player?.release()
        player = null
        pool.release()
        manager.abandonAudioFocusRequest(focus)
    }

    private fun load() {
        tried = true
        val fresh = MediaPlayer()
        try {
            context.assets.openFd("Music/menu.mp3").use { fresh.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            fresh.setAudioAttributes(attributes)
            fresh.isLooping = true
            fresh.prepare()
            player = fresh
        } catch (e: IOException) {
            Log.w("GckLauncher", "Sem música do menu", e)
            fresh.release()
            return
        }
        // Alguns aparelhos não têm equalizador: neles a música só fica mais baixa.
        equalizer = try { Equalizer(0, fresh.audioSessionId).apply { enabled = true } } catch (e: RuntimeException) {
            Log.w("GckLauncher", "Sem equalizador", e)
            null
        }
    }

    /** Abafa cortando tudo acima de 700 Hz. */
    private fun muffle(equalizer: Equalizer, on: Boolean) = try {
        val lowest = equalizer.bandLevelRange[0]
        for (band in 0 until equalizer.numberOfBands)
            equalizer.setBandLevel(band.toShort(), if (on && equalizer.getCenterFreq(band.toShort()) > 700_000) lowest else 0)
    } catch (e: RuntimeException) { Log.w("GckLauncher", "Equalizador falhou", e); Unit }
}
