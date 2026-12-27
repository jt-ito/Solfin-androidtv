package org.jellyfin.androidtv.ui.playback.audio

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/** Runs the sound through [VolumeLeveler] while [enabled], and leaves it as it is otherwise. */
@OptIn(UnstableApi::class)
class VolumeLevelingAudioProcessor : BaseAudioProcessor() {
	@Volatile
	var enabled = false

	private var leveler: VolumeLeveler? = null

	// Always part of the chain, so it can be turned on in the middle of a video without a gap
	override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
		if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

	override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
		leveler = null
	}

	override fun queueInput(inputBuffer: ByteBuffer) {
		if (!inputBuffer.hasRemaining()) return
		val output = replaceOutputBuffer(inputBuffer.remaining())

		if (enabled) {
			val current = leveler ?: VolumeLeveler(inputAudioFormat.channelCount, inputAudioFormat.sampleRate).also { leveler = it }
			current.process(inputBuffer.asShortBuffer(), output.asShortBuffer())
			output.position(inputBuffer.remaining())
			inputBuffer.position(inputBuffer.limit())
		} else {
			leveler = null
			output.put(inputBuffer)
		}

		output.flip()
	}
}

/**
 * Sound that goes to a receiver as it is (Dolby, DTS) cannot be changed. While [levelVolume] is on, this says that it
 * cannot be sent that way, so the app decodes it and sends all of its channels as plain sound.
 */
@OptIn(UnstableApi::class)
class VolumeLevelingAudioSink private constructor(
	private val sink: AudioSink,
	private val processor: VolumeLevelingAudioProcessor,
) : ForwardingAudioSink(sink) {
	constructor(context: Context, processor: VolumeLevelingAudioProcessor) : this(
		DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(processor)).build(),
		processor,
	)

	var levelVolume by processor::enabled

	/** The formats the receiver takes as they are. Written down, as the sink may only be asked on the thread of the player. */
	private val untouched = ConcurrentHashMap.newKeySet<String>()

	override fun supportsFormat(format: Format) = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

	override fun getFormatSupport(format: Format): Int {
		val support = sink.getFormatSupport(format)
		val type = format.sampleMimeType
		if (type == null || type == MimeTypes.AUDIO_RAW || !FfmpegLibrary.supportsFormat(type)) return support

		if (support == AudioSink.SINK_FORMAT_UNSUPPORTED) untouched.remove(type) else untouched.add(type)
		return if (levelVolume) AudioSink.SINK_FORMAT_UNSUPPORTED else support
	}

	/** Whether turning this on or off takes another way of playing the audio track. */
	fun needsRestart(format: Format?) = format?.sampleMimeType in untouched
}
