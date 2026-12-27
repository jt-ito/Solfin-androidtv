package org.jellyfin.androidtv.ui.playback.audio

import java.nio.ShortBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private const val BLOCK_FRAMES = 16
private const val FULL_SCALE = 32768f
private const val CEILING = 0.97f
private const val SILENCE_DB = -90f

private const val THRESHOLD_DB = -36f
private const val KNEE_DB = 12f
private const val RATIO = 3f
private const val MAKEUP_DB = 14f
private const val ATTACK_SECONDS = 0.004f
private const val RELEASE_SECONDS = 0.5f

/** Voices are on the center speaker. This is 3 dB. */
private const val CENTER_GAIN = 1.41f
private const val CENTER = 2
private const val BASS = 3
private const val MIN_CHANNELS_WITH_CENTER = 5
private const val MIN_CHANNELS_WITH_BASS = 6

/**
 * Turns loud music down and quiet dialogue up. All speakers are turned up and down as one, by how loud they are together,
 * so with surround sound everything stays where it is in the room. Same idea as volumeLeveler.ts of the web client.
 */
class VolumeLeveler(private val channels: Int, private val sampleRate: Int) {
	// Starts at the level that it finds, as it can be turned on in the middle of loud music
	private var levelDb = Float.NaN
	private var gain = Float.NaN

	/** Changes all [input] and puts it in [output]. */
	fun process(input: ShortBuffer, output: ShortBuffer) {
		while (input.remaining() >= channels) processBlock(input, output, min(BLOCK_FRAMES, input.remaining() / channels))
	}

	private fun processBlock(input: ShortBuffer, output: ShortBuffer, frames: Int) {
		val start = input.position()
		var loudest = 0f
		var loudestWithBass = 0f
		for (i in 0 until frames * channels) {
			val channel = i % channels
			val sample = abs(input.get(start + i) * speakerGain(channel))
			loudestWithBass = max(loudestWithBass, sample)
			// Rumble says little about how loud something sounds
			if (channel != BASS || channels < MIN_CHANNELS_WITH_BASS) loudest = max(loudest, sample)
		}

		val blockDb = max(SILENCE_DB, 20 * log10(max(loudest, 1f) / FULL_SCALE))
		if (levelDb.isNaN()) levelDb = blockDb
		val seconds = if (blockDb > levelDb) ATTACK_SECONDS else RELEASE_SECONDS
		levelDb += (blockDb - levelDb) * (1 - exp(-frames / (seconds * sampleRate)))

		// Never louder than what fits, also not in the moment it takes to follow a sudden bang
		val limit = CEILING * FULL_SCALE / max(loudestWithBass, 1f)
		val target = min(dbToGain(gainDb(levelDb)), limit)
		var current = if (gain.isNaN()) target else min(gain, limit)
		val step = (target - current) / frames

		repeat(frames) {
			current += step
			for (channel in 0 until channels) output.put((input.get() * speakerGain(channel) * current).toInt().toShort())
		}
		gain = target
	}

	private fun speakerGain(channel: Int) = if (channel == CENTER && channels >= MIN_CHANNELS_WITH_CENTER) CENTER_GAIN else 1f

	private fun gainDb(level: Float): Float {
		val over = level - THRESHOLD_DB
		val reduced = when {
			over <= -KNEE_DB / 2 -> 0f
			over >= KNEE_DB / 2 -> over
			else -> (over + KNEE_DB / 2).pow(2) / (2 * KNEE_DB)
		}
		return MAKEUP_DB - reduced * (1 - 1 / RATIO)
	}

	private fun dbToGain(db: Float) = 10f.pow(db / 20)
}
