package org.jellyfin.androidtv.ui.playback.overlay

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.ui.PlayerView
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ToridameRepository
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.shared.SpoilerGuard
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.seriesPrimaryImage
import org.jellyfin.androidtv.util.apiclient.parentImages
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.koin.java.KoinJavaComponent

private const val DELAY_MS = 5000L
private const val CHECK_MS = 500L
private const val POSTER_HEIGHT = 400
private const val FADE_MS = 180L
private const val FRAME_WIDTH = 320

/** The picture the video was paused at, small as it is only shown blurred, and where on the screen the video is. */
private class PausedFrame(val image: ImageBitmap, val offset: IntOffset, val size: IntSize)

/**
 * A paused video shows the poster, title and synopsis at the side of the picture, when an administrator has switched it
 * on (the web client's pause screen). It never takes a key press, and goes away when playback goes on.
 */
class PauseScreen(
	private val parent: ViewGroup,
	private val controller: () -> PlaybackController?,
	/** While this is true something else is on screen (the episode panel, a menu), which the title card must not cover. */
	private val covered: () -> Boolean,
	/** The controls make way for the title card: it would lie over them, and say the title twice. */
	private val hideControls: () -> Unit,
) {
	private var item by mutableStateOf<BaseItemDto?>(null)
	private var frame by mutableStateOf<PausedFrame?>(null)
	private var showing = false
	private var enabled = false
	private var pausedSince = 0L
	private val handler = Handler(Looper.getMainLooper())
	private var scope: CoroutineScope? = null

	private val view = ComposeView(parent.context).apply {
		visibility = View.GONE
		isFocusable = false
		setContent { JellyfinTheme { PauseScreenContent(item, frame) } }
	}

	private val check = object : Runnable {
		override fun run() {
			val paused = controller()?.isPaused == true
			if (paused && enabled && !covered()) {
				if (pausedSince == 0L) pausedSince = System.currentTimeMillis()
				if (!showing && System.currentTimeMillis() - pausedSince >= DELAY_MS) show()
			} else {
				hide()
			}
			handler.postDelayed(this, CHECK_MS)
		}
	}

	init {
		parent.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
	}

	private fun show() {
		showing = true
		hideControls()
		item = controller()?.currentlyPlayingItem
		captureFrame {
			// Playback may have gone on in the meantime
			if (!showing) return@captureFrame
			frame = it
			view.alpha = 0f
			view.visibility = View.VISIBLE
			view.animate().alpha(1f).setDuration(FADE_MS)
		}
	}

	private fun hide() {
		pausedSince = 0L
		if (!showing) return
		showing = false
		view.animate().cancel()
		view.visibility = View.GONE
		frame = null
	}

	/** The video has a surface of its own that no effect of the views over it reaches, so blurring it takes a copy. */
	private fun captureFrame(onResult: (PausedFrame?) -> Unit) {
		val surface = parent.findViewById<PlayerView>(R.id.exoPlayerView)?.videoSurfaceView as? SurfaceView
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || surface == null || surface.width <= 0 || surface.height <= 0) {
			return onResult(null)
		}

		val location = IntArray(2).also(surface::getLocationInWindow)
		val origin = IntArray(2).also(parent::getLocationInWindow)
		val height = (FRAME_WIDTH * surface.height / surface.width).coerceAtLeast(1)
		val bitmap = Bitmap.createBitmap(FRAME_WIDTH, height, Bitmap.Config.ARGB_8888)

		// Fails for a surface that is gone or protected: the card then only has its shade
		runCatching {
			PixelCopy.request(surface, bitmap, { result ->
				onResult(
					if (result != PixelCopy.SUCCESS) null
					else PausedFrame(
						image = bitmap.asImageBitmap(),
						offset = IntOffset(location[0] - origin[0], location[1] - origin[1]),
						size = IntSize(surface.width, surface.height),
					)
				)
			}, handler)
		}.onFailure { onResult(null) }
	}

	/** A button was pressed: the card goes, and only comes back when nothing has been pressed for a while. */
	fun onUserInteraction() = hide()

	fun start() {
		scope?.cancel()
		val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
		scope = newScope
		newScope.launch {
			enabled = KoinJavaComponent.get<ToridameRepository>(ToridameRepository::class.java).customization().pauseScreenEnabled
		}

		handler.removeCallbacks(check)
		handler.post(check)
	}

	fun stop() {
		handler.removeCallbacks(check)
		scope?.cancel()
		scope = null
		hide()
	}
}

@androidx.compose.runtime.Composable
private fun PauseScreenContent(item: BaseItemDto?, frame: PausedFrame?) {
	if (item == null) return
	val api = org.koin.compose.koinInject<ApiClient>()

	// A poster of the series for an episode
	val posterImage = if (item.type == BaseItemKind.EPISODE) {
		item.parentImages[ImageType.PRIMARY] ?: item.seriesPrimaryImage
	} else {
		item.itemImages[ImageType.PRIMARY]
	}
	val posterUrl = posterImage?.getUrl(api, maxHeight = POSTER_HEIGHT)

	androidx.compose.foundation.layout.Box(
		modifier = Modifier
			.fillMaxWidth()
			.fillMaxHeight(),
		contentAlignment = Alignment.CenterEnd,
	) {
		// The same look as the open side menu: the screen blurred, with a dark shade of the theme behind the text
		if (frame != null) {
			Canvas(modifier = Modifier.fillMaxSize().blur(14.dp)) {
				drawRect(Color.Black)
				drawImage(frame.image, dstOffset = frame.offset, dstSize = frame.size)
			}
		}

		val shade = JellyfinTheme.colorScheme.background
		Row(
			modifier = Modifier
				.fillMaxHeight()
				.width(680.dp)
				.background(
					Brush.horizontalGradient(
						0f to Color.Transparent,
						0.25f to shade.copy(alpha = 0.85f),
						1f to shade.copy(alpha = 0.95f),
					)
				)
				.padding(start = 150.dp, end = 56.dp, top = 56.dp, bottom = 56.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(24.dp),
		) {
			if (posterUrl != null) {
				Image(
					painter = rememberAsyncImagePainter(posterUrl),
					contentDescription = null,
					contentScale = ContentScale.Crop,
					modifier = Modifier
						.height(220.dp)
						.width(150.dp)
						.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
				)
			}

			Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
				Text(
					text = item.seriesName ?: item.name.orEmpty(),
					fontSize = 28.sp,
					fontWeight = FontWeight.Bold,
					color = Color.White,
					maxLines = 2,
					overflow = TextOverflow.Ellipsis,
				)

				val subtitle = listOfNotNull(
					if (item.type == BaseItemKind.EPISODE && item.parentIndexNumber != null && item.indexNumber != null) "S${item.parentIndexNumber} E${item.indexNumber}" else null,
					if (item.type == BaseItemKind.EPISODE) item.name else null,
					item.productionYear?.toString(),
				).joinToString(" · ")
				if (subtitle.isNotBlank()) Text(text = subtitle, fontSize = 18.sp, color = Color(0xCCFFFFFF))

				item.overview?.takeIf { it.isNotBlank() && !SpoilerGuard.covers(item) }?.let {
					Text(text = it, fontSize = 16.sp, color = Color(0xCCFFFFFF), maxLines = 8, overflow = TextOverflow.Ellipsis)
				}
			}
		}
	}
}
