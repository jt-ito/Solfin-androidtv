package org.jellyfin.androidtv.ui.itemdetail

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID

class DetailTitlesTests : FunSpec({
	fun item(type: BaseItemKind, name: String?) = BaseItemDto(id = UUID.randomUUID(), type = type, mediaType = MediaType.UNKNOWN, name = name)

	test("an episode has its series as the title and itself under it") {
		val episode = item(BaseItemKind.EPISODE, "Pilot").copy(seriesName = "Show", seasonName = "Season 1", indexNumber = 1)
		episode.detailTitles() shouldBe ("Show" to "Season 1 · 1. Pilot")
		episode.copy(indexNumberEnd = 2).detailTitles() shouldBe ("Show" to "Season 1 · 1-2. Pilot")
		episode.copy(seasonName = null, indexNumber = null).detailTitles() shouldBe ("Show" to "Pilot")
		episode.copy(seriesName = null).detailTitles() shouldBe ("Pilot" to null)
	}

	test("other titles only have a second line when their original title differs") {
		item(BaseItemKind.SEASON, "Season 2").copy(seriesName = "Show").detailTitles() shouldBe ("Show" to "Season 2")
		item(BaseItemKind.MOVIE, "Film").copy(originalTitle = "Film").detailTitles() shouldBe ("Film" to null)
		item(BaseItemKind.SERIES, "Show").copy(originalTitle = "番組").detailTitles() shouldBe ("Show" to "番組")
	}
})
