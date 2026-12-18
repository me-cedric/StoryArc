package app.storyarc.feature.epubreader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import app.storyarc.core.model.MediaOverlayTrack
import app.storyarc.core.model.OverlayPassage
import app.storyarc.core.playback.InterruptionOutcome
import app.storyarc.core.playback.PlaybackSession
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/**
 * The book, narrated from its own media overlay.
 *
 * `ebook-reader`, *Narration from media overlays*. It is a second [SpokenVoice], beside
 * [ReadAloudController], so [ReadAloudHost], [ReadAloudSource], the notification, audio focus
 * and the noisy-audio pause are the existing ones and no second player surface exists. What
 * differs is what says the words: recorded clips, played in the overlay's order, with each
 * passage reported as a [Sentence] so the highlight, the page and the position record are the
 * synthetic voice's own.
 *
 * Audio is copied out of the publication by [audioFor], and nothing else is read: no network
 * request is made. iOS's `OverlaySource` is the same design.
 */
internal class NarrationController(
    override val context: Context,
    private val publication: Publication,
    private val track: MediaOverlayTrack,
    /** Copies one audio resource out of the container and returns the file. */
    private val audioFor: suspend (String) -> File,
    /** Deletes the copies [audioFor] made. */
    private val discard: () -> Unit,
    private val onSentence: suspend (Sentence) -> Unit,
) : SpokenVoice {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private val _session = MutableStateFlow(PlaybackSession())
    override val session: StateFlow<PlaybackSession> = _session.asStateFlow()

    private val audio = context.getSystemService(AudioManager::class.java)
    private val volume = SpokenVolume()

    /** The reading order by container path, which is what a passage's resource names. */
    private val links: Map<String, Link> =
        publication.readingOrder.associateBy { path(it.href.toString()) }

    private var player: MediaPlayer? = null
    private var playing: File? = null
    private var index = 0
    private var rate = 1f
    private var loading: Job? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> pauseFor(interrupted = true)
            AudioManager.AUDIOFOCUS_GAIN -> endInterruption(mayResume = true)
            AudioManager.AUDIOFOCUS_LOSS -> endInterruption(mayResume = false)
        }
    }

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(ATTRIBUTES)
        .setOnAudioFocusChangeListener(focusListener)
        .setWillPauseWhenDucked(true)
        .build()

    private val becomingNoisy = NoisyAudioPause(onNoisy = { pauseFor(interrupted = false) })

    /** Watches the clock for the end of the clip. A clip with no end plays to the file's end. */
    private val tick = object : Runnable {
        override fun run() {
            val clip = track.passages.getOrNull(index) ?: return
            val end = clip.end
            val now = player?.currentPosition ?: return
            if (end != null && now >= end * MILLIS) {
                clipFinished()
            } else {
                handler.postDelayed(this, TICK_MILLIS)
            }
        }
    }

    override fun start(from: Locator?) {
        if (track.isEmpty) return
        if (audio?.requestAudioFocus(focusRequest) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        becomingNoisy.register(context)
        volume.goOn()
        index = track.start(
            resource = from?.href?.toString()?.let(::path),
            fragment = from?.locations?.fragments?.firstOrNull(),
        )
        _session.value = _session.value.started()
        play(index)
    }

    override fun toggle() {
        volume.goOn()
        if (_session.value.isPlaying) {
            pauseFor(interrupted = false)
        } else {
            val next = _session.value.resumed()
            if (next == _session.value) return
            _session.value = next
            resume()
        }
    }

    override fun skip(forward: Boolean) {
        if (!_session.value.isActive) return
        volume.goOn()
        _session.value = _session.value.started()
        val target = if (forward) track.next(index) else track.previous(index) ?: index
        if (target == null) stop() else play(target)
    }

    override fun jumpTo(resourceIndex: Int) {
        if (!_session.value.isActive) return
        val order = publication.readingOrder
        // The first narrated resource at or after the one chosen: a chapter with no overlay of
        // its own has nothing to play, and the next one that has is where the listener goes.
        val target = (resourceIndex until order.size).firstNotNullOfOrNull { i ->
            track.first(path(order[i].href.toString()))
        } ?: return
        volume.goOn()
        _session.value = _session.value.started()
        play(target)
    }

    override fun setSpeed(rate: Double) {
        this.rate = rate.toFloat()
        if (_session.value.isPlaying) applyRate()
    }

    override fun stopAtSentenceEnd() {
        if (_session.value.isPlaying) volume.stopAtSentenceEnd()
    }

    override fun setVolume(gain: Float) {
        volume.fade(gain)
        player?.setVolume(volume.gain, volume.gain)
    }

    override fun stop() = finish(_session.value.stopped())

    override fun release() {
        stop()
        scope.cancel()
        discard()
    }

    // The session

    private fun lostAudio() = finish(_session.value.lostAudio())

    private fun finish(next: PlaybackSession) {
        loading?.cancel()
        handler.removeCallbacks(tick)
        player?.release()
        player = null
        playing = null
        audio?.abandonAudioFocusRequest(focusRequest)
        becomingNoisy.unregister(context)
        _session.value = next
    }

    private fun pauseFor(interrupted: Boolean) {
        val next =
            if (interrupted) _session.value.interrupted() else _session.value.pausedByListener()
        if (next == _session.value) return
        handler.removeCallbacks(tick)
        player?.takeIf { it.isPlaying }?.pause()
        _session.value = next
    }

    private fun endInterruption(mayResume: Boolean) {
        when (_session.value.endingInterruption(mayResume)) {
            InterruptionOutcome.NOTHING -> Unit
            InterruptionOutcome.RESUME -> {
                _session.value = _session.value.resumed()
                resume()
            }
            InterruptionOutcome.LOST -> lostAudio()
        }
    }

    // The clips

    private fun resume() {
        val held = player
        if (held == null) {
            play(index)
        } else {
            applyRate()
            held.start()
            handler.postDelayed(tick, TICK_MILLIS)
        }
    }

    private fun play(target: Int) {
        val clip = track.passages.getOrNull(target) ?: return stop()
        index = target
        loading?.cancel()
        handler.removeCallbacks(tick)
        loading = scope.launch {
            val file = try {
                withContext(Dispatchers.IO) { audioFor(clip.audio) }
            } catch (_: Exception) {
                return@launch stop()
            }
            if (!_session.value.isPlaying) return@launch
            if (!ready(file) || !seek(clip)) return@launch stop()
            applyRate()
            player?.setVolume(volume.gain, volume.gain)
            player?.start()
            onSentence(sentence(clip))
            handler.postDelayed(tick, TICK_MILLIS)
        }
    }

    /** Opens [file] unless it is already the one loaded. */
    private suspend fun ready(file: File): Boolean {
        if (playing == file && player != null) return true
        player?.release()
        val fresh = MediaPlayer()
        fresh.setAudioAttributes(ATTRIBUTES)
        fresh.setOnCompletionListener { clipFinished() }
        fresh.setOnErrorListener { _, _, _ -> stop(); true }
        return try {
            withContext(Dispatchers.IO) {
                fresh.setDataSource(file.path)
                fresh.prepare()
            }
            player = fresh
            playing = file
            true
        } catch (_: Exception) {
            fresh.release()
            player = null
            playing = null
            false
        }
    }

    /** Goes to the start of [clip], unless the file is already there: clips run on in a file. */
    private fun seek(clip: OverlayPassage): Boolean {
        val held = player ?: return false
        val wanted = (clip.begin * MILLIS).toInt()
        if (!held.isPlaying || kotlin.math.abs(held.currentPosition - wanted) > CONTIGUOUS_MILLIS) {
            held.seekTo(wanted.toLong(), MediaPlayer.SEEK_CLOSEST)
        }
        return true
    }

    private fun applyRate() {
        val held = player ?: return
        runCatching { held.playbackParams = PlaybackParams().setSpeed(rate) }
    }

    private fun clipFinished() {
        handler.removeCallbacks(tick)
        if (!_session.value.isPlaying) return
        if (volume.sentenceFinished()) {
            pauseFor(interrupted = false)
            return
        }
        val following = track.next(index)
        if (following == null) stop() else play(following)
    }

    /** The passage as the page and the position record know it: a text locator. */
    private fun sentence(clip: OverlayPassage): Sentence {
        val link = links[clip.resource]
        val locations = Locator.Locations(
            fragments = listOfNotNull(clip.fragment),
            progression = progression(clip),
            otherLocations = clip.fragment?.takeIf { '"' !in it && '\\' !in it }
                ?.let { mapOf("cssSelector" to "[id=\"$it\"]") }
                .orEmpty(),
        )
        val base = link?.let { publication.locatorFromLink(it) }
            ?: Locator(href = publication.readingOrder.first().url(), mediaType = org.readium.r2.shared.util.mediatype.MediaType.XHTML)
        return Sentence(locator = base.copy(locations = locations, title = link?.title), text = "", language = null)
    }

    /** How far through its resource the passage is, by passage count. Position, not time. */
    private fun progression(clip: OverlayPassage): Double {
        val inResource = track.passages.filter { it.resource == clip.resource }
        val at = inResource.indexOf(clip)
        return if (inResource.isEmpty() || at < 0) 0.0 else at.toDouble() / inResource.size
    }

    /** A reading-order href as a container path: no leading slash, no percent-encoding. */
    private fun path(href: String): String = android.net.Uri.decode(href.trimStart('/'))

    private companion object {
        const val MILLIS = 1000.0
        const val TICK_MILLIS = 40L

        /** Two clips closer than this in one file are one stretch of audio: no seek, no gap. */
        const val CONTIGUOUS_MILLIS = 150

        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
}
