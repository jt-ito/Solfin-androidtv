package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import android.view.View
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import org.jellyfin.androidtv.ui.playback.overlay.showPlayerMenu

private const val OFF = 0
private const val ON = 1

/** Evens out loud music and quiet voices. */
class NormalizeVolumeAction(
	context: Context,
	glue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, glue) {
	init {
		initializeWithIcon(R.drawable.ic_audio_lines_lucide)
	}

	override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		val fragment = videoPlayerAdapter.leanbackOverlayFragment

		fragment.setFading(false)
		showPlayerMenu(
			context,
			view,
			items = listOf(OFF to context.getString(R.string.lbl_off), ON to context.getString(R.string.lbl_on)),
			checkedId = if (playbackController.isLevelingVolume) ON else OFF,
			onDismiss = { fragment.setFading(true) },
		) { playbackController.setLevelVolume(it == ON) }
	}
}
