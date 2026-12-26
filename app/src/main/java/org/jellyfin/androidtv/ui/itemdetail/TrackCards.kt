package org.jellyfin.androidtv.ui.itemdetail

import android.text.TextUtils
import android.view.LayoutInflater
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.databinding.ViewTrackCardBinding
import org.jellyfin.androidtv.ui.playback.overlay.showPlayerMenu
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

private const val OFF = -1

/**
 * The cards under the buttons of a title that say which video, audio and subtitles it has, the way the web client shows
 * them. With more than one choice a card opens a list, and what is picked is what the title starts with.
 */
fun LinearLayout.showTrackCards(row: MyDetailsOverviewRow, lastAudioLanguage: String?, lastSubtitleLanguage: String?) {
	removeAllViews()

	val source = row.item.mediaSources?.getOrNull(row.selectedMediaSourceIndex)
	val video = source?.streams(MediaStreamType.VIDEO)?.firstOrNull()
	val isLive = row.item.type == BaseItemKind.TV_CHANNEL || row.item.type == BaseItemKind.PROGRAM
	isVisible = video != null && !isLive
	if (source == null || !isVisible) return

	addCard(
		icon = R.drawable.ic_video_version_lucide,
		label = R.string.pref_video,
		items = listOf(video!!.index to video.displayTitle.orEmpty().ifEmpty { video.codec.orEmpty().uppercase() }),
		selected = video.index,
	) {}

	addCard(
		icon = R.drawable.ic_audio_lines_lucide,
		label = R.string.pref_audio,
		items = source.streams(MediaStreamType.AUDIO).map { it.index to it.displayTitle.orEmpty() }
			.ifEmpty { listOf(OFF to context.getString(R.string.lbl_no_audio)) },
		selected = row.pickedAudio ?: source.startingAudio(lastAudioLanguage),
	) { row.pickedAudio = it }

	val subtitles = source.streams(MediaStreamType.SUBTITLE).map { it.index to it.displayTitle.orEmpty() }
	val off = if (subtitles.isEmpty()) R.string.lbl_no_subtitles else R.string.lbl_none
	addCard(
		icon = R.drawable.ic_captions_lucide,
		label = R.string.pref_subtitles,
		items = listOf(OFF to context.getString(off)) + subtitles,
		selected = row.pickedSubtitle ?: source.startingSubtitle(lastSubtitleLanguage),
	) { row.pickedSubtitle = it }
}

/** The audio the player starts with: the language that was used last, or else what the server says. */
internal fun MediaSourceInfo.startingAudio(lastLanguage: String?): Int {
	val tracks = streams(MediaStreamType.AUDIO)
	val track = tracks.firstOrNull { lastLanguage != null && it.language == lastLanguage }
		?: tracks.firstOrNull { it.index == defaultAudioStreamIndex }
		?: tracks.firstOrNull()
	return track?.index ?: OFF
}

/** The subtitles the player starts with. An empty [lastLanguage] is subtitles that were turned off. */
internal fun MediaSourceInfo.startingSubtitle(lastLanguage: String?): Int {
	val track = streams(MediaStreamType.SUBTITLE).firstOrNull {
		if (lastLanguage != null) it.language == lastLanguage else it.index == defaultSubtitleStreamIndex
	}
	return track?.index ?: OFF
}

private fun MediaSourceInfo.streams(type: MediaStreamType): List<MediaStream> = mediaStreams.orEmpty().filter { it.type == type }

private fun LinearLayout.addCard(
	@DrawableRes icon: Int,
	@StringRes label: Int,
	items: List<Pair<Int, String>>,
	selected: Int,
	onPick: (Int) -> Unit,
) {
	var current = selected
	val card = ViewTrackCardBinding.inflate(LayoutInflater.from(context), this, true)

	fun showCurrent() {
		card.value.text = items.firstOrNull { it.first == current }?.second ?: items.first().second
		card.root.contentDescription = "${card.label.text}: ${card.value.text}"
	}

	card.icon.setImageResource(icon)
	card.label.setText(label)
	card.arrow.isVisible = items.size > 1
	showCurrent()
	if (items.size <= 1) return

	card.root.isFocusable = true
	card.root.setOnFocusChangeListener { _, focused ->
		// What does not fit runs past while the card has the focus
		card.value.ellipsize = if (focused) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
		card.value.isSelected = focused
	}
	card.root.setOnClickListener {
		showPlayerMenu(context, card.root, items, current, onDismiss = {}) {
			current = it
			showCurrent()
			onPick(it)
		}
	}
}
