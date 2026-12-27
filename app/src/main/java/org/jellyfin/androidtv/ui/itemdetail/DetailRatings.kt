package org.jellyfin.androidtv.ui.itemdetail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.data.repository.ExternalRating
import org.jellyfin.androidtv.ui.base.Text

private class Badge(val label: String, val background: Color, val color: Color)

/** The colors the web client gives these sites (externalLinkIcons.ts). A site that is not here gets a plain name. */
private val BADGES = mapOf(
	"imdb" to Badge("IMDb", Color(0xFFF5C518), Color.Black),
	"tmdb" to Badge("TMDb", Color(0xFF01B4E4), Color(0xFF0D253F)),
	"trakt" to Badge("Trakt", Color(0xFFED1C24), Color.White),
	"letterboxd" to Badge("Letterboxd", Color(0xFF202830), Color(0xFF00E054)),
	"tomatoes" to Badge("RT", Color(0xFFFA320A), Color.White),
	"mal" to Badge("MAL", Color(0xFF2E51A2), Color.White),
	"myanimelist" to Badge("MAL", Color(0xFF2E51A2), Color.White),
)

/**
 * The ratings from other sites in one line; those that do not fit are left out.
 *
 * @param of What the ratings are of when that is not the title of the page: an episode shows those of its series.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailRatings(ratings: List<ExternalRating>, of: String?) = FlowRow(
	horizontalArrangement = Arrangement.spacedBy(8.dp),
	maxLines = 1,
) {
	if (of != null) Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
		Text(of, color = Color(0xB3FFFFFF), fontSize = 14.sp)
	}

	for (rating in ratings) Row(
		modifier = Modifier
			.height(30.dp)
			.background(Color(0x26FFFFFF), CircleShape)
			.padding(start = 7.dp, end = 11.dp),
		horizontalArrangement = Arrangement.spacedBy(7.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		val badge = BADGES[rating.source] ?: Badge(rating.label, Color.Transparent, Color(0xCCFFFFFF))
		Text(
			text = badge.label,
			color = badge.color,
			fontSize = 12.sp,
			fontWeight = FontWeight.Bold,
			modifier = Modifier
				.background(badge.background, RoundedCornerShape(5.dp))
				.padding(horizontal = 5.dp, vertical = 1.dp),
		)
		Text(rating.display.orEmpty(), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
	}
}
