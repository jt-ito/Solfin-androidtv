package org.jellyfin.androidtv.ui.playback.syncplay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.Text

/** The emoji reactions of a watch party that are on screen, and whose are muted on this device. Main thread only. */
object SyncPlayReactions {
	/** The message header the server marks a reaction with. */
	const val HEADER = "SyncPlayReaction"

	/** The server refuses anything that is not on its own list, which is this one. */
	val EMOJIS = listOf("👍", "👎", "👏", "💪", "🖕", "❤️", "🔥", "🎉", "😂", "😭", "😢", "😮", "😱", "🤬", "🥱", "😴")

	/** The ones that come in skin tones. */
	val HANDS = setOf("👍", "👎", "👏", "💪", "🖕")

	/** None (yellow), then light to dark; written right behind the emoji. */
	val TONES = listOf("", "\uD83C\uDFFB", "\uD83C\uDFFC", "\uD83C\uDFFD", "\uD83C\uDFFE", "\uD83C\uDFFF")

	private const val SHOWN_MS = 3_500L

	class Reaction(val sender: String, val emoji: String)

	val shown = mutableStateListOf<Reaction>()
	val muted = mutableSetOf<String>()
	var mutedAll by mutableStateOf(false)

	private val scope = MainScope()

	fun receive(sender: String, emoji: String, own: Boolean) {
		if (!own && (mutedAll || sender in muted)) return

		val reaction = Reaction(sender, emoji)
		shown.add(reaction)
		scope.launch {
			delay(SHOWN_MS)
			shown.remove(reaction)
		}
	}

	/** Leaving the party forgets who was muted. */
	fun clear() {
		shown.clear()
		muted.clear()
		mutedAll = false
	}
}

/** Drawn over everything, the player included; it takes no focus. */
@Composable
fun SyncPlayReactionsOverlay() {
	Box(Modifier.fillMaxSize()) {
		Column(
			modifier = Modifier
				.align(Alignment.CenterEnd)
				.padding(end = 48.dp),
			horizontalAlignment = Alignment.End,
			verticalArrangement = Arrangement.spacedBy(8.dp),
		) {
			for (reaction in SyncPlayReactions.shown) {
				Row(
					modifier = Modifier
						.background(Color(0xF0141418), RoundedCornerShape(16.dp))
						.padding(horizontal = 16.dp, vertical = 6.dp),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(8.dp),
				) {
					Text(reaction.emoji, fontSize = 28.sp, color = Color.White)
					Text(reaction.sender, fontSize = 16.sp, color = Color.White)
				}
			}
		}
	}
}
