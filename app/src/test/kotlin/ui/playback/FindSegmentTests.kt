package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class FindSegmentTests : FunSpec({
	val playlist = "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:6.0, nodesc\n0.ts?a=1\n#EXTINF:4.5, nodesc\n1.ts\n#EXTINF:6.0, nodesc\n2.ts\n#EXT-X-ENDLIST\n"

	test("finds the segment that holds the position") {
		findSegment(playlist, 0.0) shouldBe "0.ts?a=1"
		findSegment(playlist, 5.9) shouldBe "0.ts?a=1"
		findSegment(playlist, 6.0) shouldBe "1.ts"
		findSegment(playlist, 11.0) shouldBe "2.ts"
	}

	test("stays within the playlist") {
		findSegment(playlist, 999.0) shouldBe "2.ts"
		findSegment("#EXTM3U\n", 1.0) shouldBe null
	}

	test("finds the stream in a master playlist") {
		findSegment("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmain.m3u8?x=1\n", 0.0) shouldBe "main.m3u8?x=1"
	}
})
