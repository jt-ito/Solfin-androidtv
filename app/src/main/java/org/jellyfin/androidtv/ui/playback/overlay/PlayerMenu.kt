package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListPopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.jellyfin.androidtv.R
import kotlin.math.min

/**
 * The list of choices over the player buttons (subtitles, audio, speed, quality), in the look of the web client:
 * a near black rounded card just above the button, with the choice in use ticked and tinted.
 */
fun showPlayerMenu(
	context: Context,
	anchor: View,
	items: List<Pair<Int, String>>,
	checkedId: Int,
	onDismiss: () -> Unit,
	onPick: (Int) -> Unit,
): ListPopupWindow {
	fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
	fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
		setColor(color)
		cornerRadius = dp(radius).toFloat()
	}

	val checked = items.indexOfFirst { it.first == checkedId }
	val rowHeight = dp(40)
	val padding = dp(8)

	val adapter = object : ArrayAdapter<String>(context, 0, items.map { it.second }) {
		override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
			val row = convertView as? TextView ?: TextView(context).apply {
				layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeight)
				gravity = Gravity.CENTER_VERTICAL
				textSize = 14f
				setTextColor(Color.WHITE)
				maxLines = 1
				ellipsize = TextUtils.TruncateAt.END
				setPadding(dp(14), 0, dp(14), 0)
				compoundDrawablePadding = dp(12)
			}
			row.text = getItem(position)
			val tick = if (position == checked) ContextCompat.getDrawable(context, R.drawable.ic_check_lucide) else null
			tick?.setBounds(0, 0, dp(16), dp(16))
			row.setCompoundDrawablesRelative(null, null, tick, null)
			row.background = if (position == checked) rounded(0x338B5CF6, 10) else null
			return row
		}
	}

	return ListPopupWindow(context).apply {
		anchorView = anchor
		setAdapter(adapter)
		isModal = true
		width = dp(300)
		// The buttons are at the bottom, so there is only room above them and the list opens upwards
		height = min(items.size * rowHeight + padding * 2, context.resources.displayMetrics.heightPixels * 3 / 5)
		// Lined up with the other side of the button where it would run into the edge of the screen
		val left = IntArray(2).also(anchor::getLocationOnScreen)[0]
		val fits = left + width + padding <= context.resources.displayMetrics.widthPixels
		setDropDownGravity(if (fits) Gravity.START else Gravity.END)
		verticalOffset = -dp(8)
		setBackgroundDrawable(rounded(0xF2141418.toInt(), 16).apply {
			setStroke(dp(1), 0x1FFFFFFF)
			setPadding(padding, padding, padding, padding)
		})
		setOnItemClickListener { _, _, position, _ ->
			dismiss()
			onPick(items[position].first)
		}
		setOnDismissListener { onDismiss() }
		show()
		listView?.apply {
			selector = StateListDrawable().apply { addState(intArrayOf(), rounded(0x668B5CF6, 10)) }
			isVerticalScrollBarEnabled = false
			setSelection(checked.coerceAtLeast(0))
		}
	}
}
