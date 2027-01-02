package org.jellyfin.androidtv.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.databinding.TextUnderButtonBinding
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.androidtv.util.dp

class TextUnderButton @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
	defStyleAttr: Int = 0,
	defStyleRes: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr, defStyleRes) {
	val binding = TextUnderButtonBinding.inflate(LayoutInflater.from(context), this, true)

	init {
		isFocusable = true
		isFocusableInTouchMode = true
		descendantFocusability = FOCUS_BLOCK_DESCENDANTS
		if (AndroidVersion.isAtLeastO) defaultFocusHighlightEnabled = false
	}

	/** The main thing to do on a page: a wide button in the accent colors with its text inside. */
	var isPrimary = false
		set(value) {
			field = value
			binding.button.setBackgroundResource(if (value) R.drawable.button_primary else R.drawable.button_round)
			binding.button.setPaddingRelative(if (value) 18.dp(context) else 0, 0, if (value) 24.dp(context) else 0, 0)
			binding.insideLabel.isVisible = value
			binding.imageButton.supportImageTintList =
				if (value) ColorStateList.valueOf(0xFF110E1A.toInt()) else AppCompatResources.getColorStateList(context, R.drawable.button_icon_tint)
			if (value) binding.insideLabel.setTextColor(0xFF110E1A.toInt())
			showLabel()
		}

	fun setLabel(text: String?) {
		binding.label.text = text
		binding.insideLabel.text = text
		contentDescription = text
	}

	private fun showLabel() {
		// The room for the text is always there, so nothing moves when it shows
		binding.label.visibility = if (isPrimary) GONE else if (isFocused) VISIBLE else INVISIBLE
	}

	override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
		super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
		showLabel()
	}

	fun setIcon(@DrawableRes resource: Int, maxHeight: Int? = null) {
		binding.imageButton.setImageResource(resource)
		binding.imageButton.maxHeight = maxHeight ?: Int.MAX_VALUE
	}

	fun setPadding(padding: Int?) {
		binding.imageButton.setPadding(padding?.dp(context) ?: 0)
	}

	companion object {
		@JvmStatic
		@Suppress("LongParameterList")
		fun create(
			context: Context,
			@DrawableRes icon: Int,
			maxHeight: Int? = null,
			padding: Int? = null,
			label: String? = null,
			onClickListener: OnClickListener
		) = TextUnderButton(context).apply {
			setLabel(label)
			setIcon(icon, maxHeight)
			setPadding(padding)
			setOnClickListener(onClickListener)
		}
	}
}
