package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import android.view.View
import android.widget.ListPopupWindow
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import org.jellyfin.androidtv.ui.playback.overlay.showPlayerMenu

/** Picks between the video versions of what is playing; only offered when there is more than one. */
class SelectVideoAction(
	context: Context,
	customPlaybackTransportControlGlue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, customPlaybackTransportControlGlue) {
	private var popup: ListPopupWindow? = null

	init {
		initializeWithIcon(R.drawable.ic_video_version_lucide)
	}

	override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		val versions = playbackController.currentlyPlayingItem?.mediaSources.orEmpty()
		val current = playbackController.currentMediaSource?.id
		videoPlayerAdapter.leanbackOverlayFragment.setFading(false)
		dismissPopup()
		popup = showPlayerMenu(
			context,
			view,
			items = versions.mapIndexed { i, source -> i to (source.name ?: context.getString(R.string.lbl_version)) },
			checkedId = versions.indexOfFirst { it.id == current },
			onDismiss = {
				videoPlayerAdapter.leanbackOverlayFragment.setFading(true)
				popup = null
			},
		) {
			val id = versions[it].id
			if (id != null && id != current) playbackController.playVersion(id)
		}
	}

	fun dismissPopup() {
		popup?.dismiss()
	}
}
