package org.jellyfin.androidtv.ui.itemdetail

import androidx.core.view.isVisible
import androidx.leanback.widget.Row
import org.jellyfin.androidtv.data.model.InfoItem
import org.jellyfin.androidtv.ui.TextUnderButton
import org.jellyfin.androidtv.ui.playback.TrackChoice
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID

class MyDetailsOverviewRow @JvmOverloads constructor(
	val item: BaseItemDto,
	var imageDrawable: String? = null,
	var summary: String? = null,
	var infoItem1: InfoItem? = null,
	var infoItem2: InfoItem? = null,
	var infoItem3: InfoItem? = null,
	var selectedMediaSourceIndex: Int = 0,
) : Row() {
	/** The tracks picked on the cards, null for what the player would choose. */
	var pickedAudio: Int? = null
	var pickedSubtitle: Int? = null

	fun clearPickedTracks() {
		pickedAudio = null
		pickedSubtitle = null
	}

	fun getTrackChoice(itemId: UUID) =
		if (pickedAudio == null && pickedSubtitle == null) null else TrackChoice(itemId, pickedAudio, pickedSubtitle)

	private val _actions = mutableListOf<TextUnderButton>()
	val actions get() = _actions.toList()
	val visibleActions get() = _actions.count { it.isVisible }

	fun clearActions() = _actions.clear()
	fun addAction(button: TextUnderButton) = _actions.add(button)
}
