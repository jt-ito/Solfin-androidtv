package org.jellyfin.androidtv.ui.itemdetail

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.ui.playback.TrackChoice
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import java.util.UUID

class TrackCardsTests : FunSpec({
	fun stream(streamIndex: Int, streamType: MediaStreamType, streamLanguage: String?) = mockk<MediaStream> {
		every { index } returns streamIndex
		every { type } returns streamType
		every { language } returns streamLanguage
	}

	fun source(audio: Int?, subtitle: Int?) = mockk<MediaSourceInfo> {
		every { defaultAudioStreamIndex } returns audio
		every { defaultSubtitleStreamIndex } returns subtitle
		every { mediaStreams } returns listOf(
			stream(0, MediaStreamType.VIDEO, null),
			stream(1, MediaStreamType.AUDIO, "jpn"),
			stream(2, MediaStreamType.AUDIO, "eng"),
			stream(3, MediaStreamType.SUBTITLE, "eng"),
			stream(4, MediaStreamType.SUBTITLE, "spa"),
		)
	}

	test("the cards show what the server says until a language was used") {
		source(2, 4).startingAudio(null) shouldBe 2
		source(null, null).startingAudio(null) shouldBe 1
		source(2, 4).startingSubtitle(null) shouldBe 4
		source(2, null).startingSubtitle(null) shouldBe -1
	}

	test("the language that was used last comes first") {
		source(2, 4).startingAudio("jpn") shouldBe 1
		source(2, 4).startingAudio("fre") shouldBe 2
		source(2, 4).startingSubtitle("eng") shouldBe 3
		source(2, 4).startingSubtitle("fre") shouldBe -1
		source(2, 4).startingSubtitle("") shouldBe -1
	}

	test("a choice is used once, and only for its own title") {
		val id = UUID.randomUUID()
		val choice = TrackChoice(id, 2, -1)
		val queue = VideoQueueManager().apply { trackChoice = choice }

		queue.takeTrackChoice(UUID.randomUUID()) shouldBe null
		queue.takeTrackChoice(id) shouldBe choice
		queue.takeTrackChoice(id) shouldBe null
	}
})
