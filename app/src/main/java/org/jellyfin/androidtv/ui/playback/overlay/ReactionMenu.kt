package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min

class ReactionMenuItem(val label: String, val onHold: ((View) -> Unit)? = null, val onClick: (View) -> Unit)

private const val COLUMNS = 8

/**
 * A grid of emojis over a button, optionally with a hint and rows below, in the look of [showPlayerMenu]. That one is a
 * plain list, in which so many emojis would take a press each to get past.
 *
 * @param window a view of the player itself; Android refuses to open a menu from a button that is in a menu
 */
fun showReactionMenu(
	context: Context,
	anchor: View,
	emojis: List<ReactionMenuItem>,
	hint: String? = null,
	rows: List<ReactionMenuItem> = emptyList(),
	window: View = anchor,
): PopupWindow {
	fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
	fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
		setColor(color)
		cornerRadius = dp(radius).toFloat()
	}

	fun item(item: ReactionMenuItem, size: Float) = TextView(context).apply {
		text = item.label
		textSize = size
		setTextColor(Color.WHITE)
		maxLines = 1
		isFocusable = true
		background = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_focused), rounded(0x668B5CF6, 10)) }
		setOnClickListener(item.onClick)
		item.onHold?.let { hold ->
			setOnLongClickListener {
				hold(it)
				true
			}
		}
	}

	val content = LinearLayout(context).apply {
		orientation = LinearLayout.VERTICAL
		for (line in emojis.chunked(COLUMNS)) addView(LinearLayout(context).apply {
			for (emoji in line) addView(item(emoji, 20f).apply { gravity = Gravity.CENTER }, dp(44), dp(44))
		})
		if (hint != null) addView(TextView(context).apply {
			text = hint
			textSize = 12f
			setTextColor(0xB3FFFFFF.toInt())
			setPadding(dp(10), dp(4), dp(10), dp(8))
		})
		for (row in rows) addView(item(row, 14f).apply {
			gravity = Gravity.CENTER_VERTICAL
			setPadding(dp(10), 0, dp(10), 0)
		}, ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
	}

	val padding = dp(8)
	val scroll = ScrollView(context).apply {
		isVerticalScrollBarEnabled = false
		setPadding(padding, padding, padding, padding)
		clipToPadding = false
		addView(content)
		measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
	}

	val screen = context.resources.displayMetrics
	val at = IntArray(2).also(anchor::getLocationOnScreen)
	val width = scroll.measuredWidth
	val height = min(scroll.measuredHeight, screen.heightPixels * 3 / 5)

	return PopupWindow(scroll, width, height, true).apply {
		setBackgroundDrawable(rounded(if (window === anchor) 0xF2141418.toInt() else 0xFF1C1C22.toInt(), 16).apply { setStroke(dp(1), 0x1FFFFFFF) })
		showAtLocation(
			window,
			Gravity.TOP or Gravity.START,
			at[0].coerceAtMost(screen.widthPixels - width - dp(24)).coerceAtLeast(0),
			(at[1] - height - dp(8)).coerceAtLeast(0),
		)
		content.requestFocus()
	}
}
