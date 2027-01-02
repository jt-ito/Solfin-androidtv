package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import android.view.View
import android.widget.PopupWindow
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.ToridameRepository
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import org.jellyfin.androidtv.ui.playback.overlay.ReactionMenuItem
import org.jellyfin.androidtv.ui.playback.overlay.showReactionMenu
import org.jellyfin.androidtv.ui.playback.syncplay.SyncPlayManager
import org.jellyfin.androidtv.ui.playback.syncplay.SyncPlayReactions
import org.koin.android.ext.android.inject

/** Sends an emoji to the watch party, and mutes everyone's or one person's. Holding a hand offers its other skin tones. */
class SyncPlayReactAction(
	context: Context,
	customPlaybackTransportControlGlue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, customPlaybackTransportControlGlue) {
	private var popup: PopupWindow? = null
	private var tonePopup: PopupWindow? = null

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
		if (!manager.canSendReaction()) {
			Toast.makeText(context, R.string.syncplay_reactions_restricted, Toast.LENGTH_SHORT).show()
			return
		}
		val repository by fragment.inject<ToridameRepository>()
		val users by fragment.inject<UserRepository>()

		val settings by fragment.inject<UserSettingPreferences>()

		val me = users.currentUser.value?.name
		val others = manager.group.value?.participants.orEmpty().filter { it != me }
		val tone = SyncPlayReactions.TONES.getOrElse(settings[UserSettingPreferences.reactionSkinTone]) { "" }

		fun send(emoji: String) {
			dismissPopup()
			fragment.lifecycleScope.launch { repository.react(emoji) }
		}

		val emojis = SyncPlayReactions.EMOJIS.map { emoji ->
			if (emoji !in SyncPlayReactions.HANDS) ReactionMenuItem(emoji) { send(emoji) }
			else ReactionMenuItem(
				label = emoji + tone,
				onHold = { button ->
					val tones = SyncPlayReactions.TONES.map { other -> ReactionMenuItem(emoji + other) { send(emoji + other) } }
					tonePopup = showReactionMenu(context, button, tones, window = view, onIdleTimeout = ::dismissPopup)
				},
			) { send(emoji + tone) }
		}

		val rows = buildList {
			add(ReactionMenuItem(context.getString(R.string.syncplay_skin_tone, "👍$tone")) { button ->
				val tones = SyncPlayReactions.TONES.mapIndexed { i, other ->
					ReactionMenuItem("👍$other") {
						settings[UserSettingPreferences.reactionSkinTone] = i
						fragment.lifecycleScope.launch { settings.commit() }
						dismissPopup()
						// Again, now with the hands in that tone
						handleClickAction(playbackController, videoPlayerAdapter, context, view)
					}
				}
				tonePopup = showReactionMenu(context, button, tones, window = view, onIdleTimeout = ::dismissPopup)
			})
			add(ReactionMenuItem(context.getString(if (SyncPlayReactions.mutedAll) R.string.syncplay_unmute_all else R.string.syncplay_mute_all)) {
				SyncPlayReactions.mutedAll = !SyncPlayReactions.mutedAll
				dismissPopup()
			})
			for (name in others) {
				add(ReactionMenuItem(context.getString(if (name in SyncPlayReactions.muted) R.string.syncplay_unmute else R.string.syncplay_mute, name)) {
					if (!SyncPlayReactions.muted.remove(name)) SyncPlayReactions.muted.add(name)
					dismissPopup()
				})
			}
		}

		dismissPopup()
		fragment.setFading(false)
		popup = showReactionMenu(context, view, emojis, context.getString(R.string.syncplay_skin_tone_hint), rows).apply {
			setOnDismissListener { fragment.setFading(true) }
		}
	}

	fun dismissPopup() {
		tonePopup?.dismiss()
		tonePopup = null
		popup?.dismiss()
		popup = null
	}
}
