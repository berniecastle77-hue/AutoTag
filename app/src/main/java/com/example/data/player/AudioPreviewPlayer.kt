package com.example.data.player

import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RepeatMode {
    OFF, ALL, ONE
}

data class PlaybackState(
    val activeUriString: String? = null,
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF
)

class AudioPreviewPlayer(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null
    private var onTrackEndedCallback: (() -> Unit)? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    fun setOnTrackEnded(callback: () -> Unit) {
        onTrackEndedCallback = callback
    }

    fun toggleTrack(uriString: String, title: String, artist: String) {
        val current = _state.value
        if (current.activeUriString == uriString && mediaPlayer != null) {
            if (current.isPlaying) {
                pause()
            } else {
                resume()
            }
            return
        }
        playNew(uriString, title, artist)
    }

    fun playTrack(uriString: String, title: String, artist: String) {
        playNew(uriString, title, artist)
    }

    fun updateMetadataOnly(uriString: String, title: String, artist: String) {
        if (_state.value.activeUriString == uriString) {
            _state.update { it.copy(title = title, artist = artist) }
        }
    }

    private fun playNew(uriString: String, title: String, artist: String) {
        releasePlayer()
        val prevSettings = _state.value
        val player = MediaPlayer()
        try {
            player.setDataSource(context, Uri.parse(uriString))
            player.setOnPreparedListener { mp ->
                runCatching {
                    if (prevSettings.speed != 1.0f) {
                        mp.playbackParams = PlaybackParams().setSpeed(prevSettings.speed)
                    }
                }
                mp.start()
                _state.update {
                    it.copy(
                        activeUriString = uriString,
                        title = title,
                        artist = artist,
                        isPlaying = true,
                        positionMs = 0L,
                        durationMs = mp.duration.toLong().coerceAtLeast(0L)
                    )
                }
                startProgressLoop()
            }
            player.setOnCompletionListener {
                progressJob?.cancel()
                _state.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
                onTrackEndedCallback?.invoke()
            }
            player.setOnErrorListener { _, _, _ ->
                stop()
                true
            }
            mediaPlayer = player
            player.prepareAsync()
        } catch (_: Exception) {
            stop()
        }
    }

    fun pause() {
        mediaPlayer?.let {
            if (it.isPlaying) {
                it.pause()
                _state.update { s -> s.copy(isPlaying = false) }
                progressJob?.cancel()
            }
        }
    }

    fun resume() {
        mediaPlayer?.let {
            it.start()
            _state.update { s -> s.copy(isPlaying = true) }
            startProgressLoop()
        }
    }

    fun seekTo(positionMs: Long) {
        mediaPlayer?.let {
            val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0L))
            it.seekTo(clamped.toInt())
            _state.update { s -> s.copy(positionMs = clamped) }
        }
    }

    fun setSpeed(speed: Float) {
        _state.update { it.copy(speed = speed) }
        mediaPlayer?.let { mp ->
            runCatching {
                val wasPlaying = mp.isPlaying
                mp.playbackParams = PlaybackParams().setSpeed(speed)
                if (!wasPlaying && mp.isPlaying) {
                    mp.pause()
                }
            }
        }
    }

    fun toggleShuffle() {
        _state.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    fun cycleRepeatMode() {
        _state.update {
            val next = when (it.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            it.copy(repeatMode = next)
        }
    }

    fun stop() {
        releasePlayer()
        _state.update {
            PlaybackState(
                speed = it.speed,
                shuffleEnabled = it.shuffleEnabled,
                repeatMode = it.repeatMode
            )
        }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch(Dispatchers.Main) {
            while (true) {
                val mp = mediaPlayer ?: break
                if (mp.isPlaying) {
                    _state.update { it.copy(positionMs = mp.currentPosition.toLong()) }
                }
                delay(120L)
            }
        }
    }

    private fun releasePlayer() {
        progressJob?.cancel()
        progressJob = null
        mediaPlayer?.let {
            runCatching {
                if (it.isPlaying) it.stop()
                it.reset()
                it.release()
            }
        }
        mediaPlayer = null
    }
}
