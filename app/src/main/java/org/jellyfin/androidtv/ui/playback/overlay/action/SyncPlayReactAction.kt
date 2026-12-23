package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import android.view.View
import android.widget.ListPopupWindow
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.ToridameRepository
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import org.jellyfin.androidtv.ui.playback.overlay.showPlayerMenu
import org.jellyfin.androidtv.ui.playback.syncplay.SyncPlayManager
import org.jellyfin.androidtv.ui.playback.syncplay.SyncPlayReactions
import org.koin.android.ext.android.inject

/** Sends an emoji to the watch party, and mutes everyone's or one person's. */
class SyncPlayReactAction(
	context: Context,
	customPlaybackTransportControlGlue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, customPlaybackTransportControlGlue) {
	private var popup: ListPopupWindow? = null

	init {
		initializeWithIcon(R.drawable.ic_react_lucide)
	}

	override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		val fragment = videoPlayerAdapter.leanbackOverlayFragment
		val manager by fragment.inject<SyncPlayManager>()
		val repository by fragment.inject<ToridameRepository>()
		val users by fragment.inject<UserRepository>()

		val emojis = SyncPlayReactions.EMOJIS
		val me = users.currentUser.value?.name
		val others = manager.group.value?.participants.orEmpty().filter { it != me }

		val items = emojis.mapIndexed { i, emoji -> i to emoji } +
			(MUTE_ALL to context.getString(if (SyncPlayReactions.mutedAll) R.string.syncplay_unmute_all else R.string.syncplay_mute_all)) +
			others.mapIndexed { i, name ->
				MUTE_ONE + i to context.getString(if (name in SyncPlayReactions.muted) R.string.syncplay_unmute else R.string.syncplay_mute, name)
			}

		fragment.setFading(false)
		dismissPopup()
		popup = showPlayerMenu(
			context,
			view,
			items = items,
			checkedId = NOTHING,
			onDismiss = {
				fragment.setFading(true)
				popup = null
			},
		) { picked ->
			when {
				picked == MUTE_ALL -> SyncPlayReactions.mutedAll = !SyncPlayReactions.mutedAll
				picked >= MUTE_ONE -> others[picked - MUTE_ONE].let { name ->
					if (!SyncPlayReactions.muted.remove(name)) SyncPlayReactions.muted.add(name)
				}
				else -> fragment.lifecycleScope.launch { repository.react(emojis[picked]) }
			}
		}
	}

	fun dismissPopup() {
		popup?.dismiss()
	}

	private companion object {
		const val NOTHING = -1
		const val MUTE_ALL = 100
		const val MUTE_ONE = 101
	}
}
