package org.jellyfin.androidtv.ui.itemdetail

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

/** The big title of the page and the line under it, the way the web client has them. */
fun BaseItemDto.detailTitles(): Pair<String, String?> {
	val name = name.orEmpty()
	val series = seriesName?.takeIf { it.isNotBlank() }

	return when (type) {
		BaseItemKind.EPISODE if series != null -> {
			val number = indexNumber?.let { if (indexNumberEnd != null) "$it-$indexNumberEnd. " else "$it. " }.orEmpty()
			series to listOfNotNull(seasonName, number + name).filter { it.isNotBlank() }.joinToString(" · ")
		}

		BaseItemKind.SEASON if series != null -> series to name
		else -> name to (originalTitle?.takeIf { it.isNotBlank() && it != name } ?: episodeTitle)
	}
}
