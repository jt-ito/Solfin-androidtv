package org.jellyfin.androidtv.ui.playback.audio

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.floats.shouldBeBetween
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.matchers.shouldBe
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

private const val RATE = 48000

/** Plays a tone with a loudness (dB) for each channel, and returns the peaks of the last half second. */
private fun VolumeLeveler.play(vararg levels: Float, seconds: Float = 4f): List<Float> {
	val channels = levels.size
	val frames = (seconds * RATE).toInt()
	val input = ShortArray(frames * channels) { i ->
		val amplitude = 10f.pow(levels[i % channels] / 20) * Short.MAX_VALUE
		(amplitude * sin(2 * PI * 440 * (i / channels) / RATE)).toInt().toShort()
	}
	val output = ShortArray(input.size)
	// Not a multiple of the block size, like what the decoder gives
	val target = ShortBuffer.wrap(output)
	for (start in input.indices step 1000 * channels) {
		process(ShortBuffer.wrap(input, start, minOf(1000 * channels, input.size - start)).slice(), target)
	}
	target.remaining() shouldBe 0

	return List(channels) { channel ->
		val peak = (output.size - RATE / 2 * channels until output.size).filter { it % channels == channel }.maxOf { abs(output[it].toInt()) }
		20 * log10(maxOf(peak, 1) / 32768f)
	}
}

class VolumeLevelerTests : FunSpec({
	test("brings quiet voices and loud music closer together") {
		val voices = VolumeLeveler(2, RATE).play(-30f, -30f).first()
		val music = VolumeLeveler(2, RATE).play(-4f, -4f).first()
		voices.shouldBeBetween(-22f, -16f, 0f)
		music.shouldBeBetween(-16f, -8f, 0f)
		(music - voices).shouldBeLessThan(11f)
	}

	test("keeps the balance between the speakers") {
		val levels = floatArrayOf(-12f, -15f, -20f, -6f, -24f, -30f)
		val out = VolumeLeveler(6, RATE).play(*levels)
		val change = out[0] - levels[0]
		listOf(0, 1, 3, 4, 5).forEach { out[it] - levels[it] shouldBe (change plusOrMinus 0.2f) }
		// Voices come out a bit more
		out[2] - levels[2] shouldBe (change + 3f plusOrMinus 0.2f)
	}

	test("works for every number of channels, from mono to 7.1") {
		for (channels in 1..8) {
			val quiet = VolumeLeveler(channels, RATE).play(*FloatArray(channels) { -30f - it }, seconds = 2f)
			val loud = VolumeLeveler(channels, RATE).play(*FloatArray(channels) { -4f - it }, seconds = 2f)
			quiet[0].shouldBeBetween(-22f, -16f, 0f)
			loud[0].shouldBeBetween(-16f, -8f, 0f)

			val boost = if (channels >= 5) 3f else 0f
			for (i in 0 until channels) quiet[i] shouldBe (quiet[0] - i + (if (i == 2) boost else 0f) plusOrMinus 0.2f)
		}
	}

	test("starts at the right level in the middle of loud music") {
		VolumeLeveler(2, RATE).play(-4f, -4f, seconds = 0.5f).forEach { it shouldBeLessThan -8f }
	}

	test("does not distort on a sudden bang") {
		val leveler = VolumeLeveler(2, RATE)
		leveler.play(-50f, -50f)
		leveler.play(0f, 0f, seconds = 0.5f).forEach { it shouldBeLessThan -0.2f }
	}
})
