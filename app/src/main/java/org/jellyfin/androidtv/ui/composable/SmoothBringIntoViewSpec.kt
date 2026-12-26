package org.jellyfin.androidtv.ui.composable

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec

/**
 * Scrolls to where [base] says, at a pace the eye can follow. A list on a TV moves by a whole card for every press, and
 * the default animation does most of that within a few frames, which looks like a jump.
 */
@OptIn(ExperimentalFoundationApi::class)
class SmoothBringIntoViewSpec(private val base: BringIntoViewSpec) : BringIntoViewSpec by base {
	// Has to be a spring: the list restarts the animation on every frame with the speed it had, so anything with a set
	// duration never gets going. That is also what keeps it moving evenly while a button is held.
	@Suppress("OVERRIDE_DEPRECATION")
	override val scrollAnimationSpec: AnimationSpec<Float> = spring(stiffness = SCROLL_STIFFNESS)

	private companion object {
		// The default is 1500; lower is slower
		const val SCROLL_STIFFNESS = 300f
	}
}
