package org.jellyfin.androidtv.ui.playback.overlay

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.widget.ImageView
import androidx.core.view.children
import androidx.leanback.widget.ThumbsBar

private const val BORDER_WIDTH_DP = 2f

/** Draws a border around the picture that is selected in the row of thumbnails, in the colour of the theme. */
@SuppressLint("RestrictedApi")
fun addSelectedThumbnailBorder(bar: ThumbsBar) {
	// Leanback makes the images again when the size of the row changes
	bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
		bar.children.filterIsInstance<ImageView>().forEachIndexed { index, image ->
			if (index != bar.heroIndex) image.foreground = null
			else if (image.foreground !is SeekThumbnailBorder) image.foreground = SeekThumbnailBorder(image)
		}
	}
}

private class SeekThumbnailBorder(private val image: ImageView) : Drawable() {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeWidth = BORDER_WIDTH_DP * image.resources.displayMetrics.density
		color = TypedValue().also { image.context.theme.resolveAttribute(android.R.attr.colorAccent, it, true) }.data
	}

	override fun draw(canvas: Canvas) {
		val picture = image.drawable ?: return
		// The picture keeps its shape within the image, and the time under it stays outside of the border
		val width = picture.intrinsicWidth
		val rect = RectF(0f, 0f, width.toFloat(), (picture.intrinsicHeight - thumbnailLabelHeight(width)).toFloat())
		image.imageMatrix.mapRect(rect)
		rect.offset(image.paddingLeft.toFloat(), image.paddingTop.toFloat())
		rect.inset(paint.strokeWidth / 2, paint.strokeWidth / 2)
		canvas.drawRect(rect, paint)
	}

	override fun setAlpha(alpha: Int) = Unit
	override fun setColorFilter(colorFilter: ColorFilter?) = Unit

	@Deprecated("Deprecated in Java")
	override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
