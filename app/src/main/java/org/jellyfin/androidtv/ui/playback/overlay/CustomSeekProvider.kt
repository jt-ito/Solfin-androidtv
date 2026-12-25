package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.content.ContextCompat
import androidx.leanback.widget.PlaybackSeekDataProvider
import coil3.ImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Dimension
import coil3.size.Size
import coil3.toBitmap
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.trickplayApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.TrickplayInfoDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull

/** The sheet of images, and the place on it, that shows a position in the video. */
internal data class TrickplayTile(val sheet: Int, val x: Int, val y: Int)

internal fun getTrickplayTile(info: TrickplayInfoDto, positionMs: Long): TrickplayTile {
	val tilesPerSheet = info.tileWidth * info.tileHeight
	// The last image stands for everything after it, the video can be a little longer
	val tile = (positionMs / info.interval).toInt().coerceIn(0, (info.thumbnailCount - 1).coerceAtLeast(0))
	val offset = tile % tilesPerSheet

	return TrickplayTile(
		sheet = tile / tilesPerSheet,
		x = offset % info.tileWidth * info.width,
		y = offset / info.tileWidth * info.height,
	)
}

/** The height of the time under a thumbnail. */
internal fun thumbnailLabelHeight(width: Int) = width / 9

/** The largest images that are not wider than asked for, or else the smallest there are. */
internal fun pickTrickplay(available: Collection<TrickplayInfoDto>, maxWidth: Int): TrickplayInfoDto? =
	available.filter { it.width <= maxWidth }.maxByOrNull { it.width } ?: available.minByOrNull { it.width }

class CustomSeekProvider(
	private val videoPlayerAdapter: VideoPlayerAdapter,
	private val imageLoader: ImageLoader,
	private val api: ApiClient,
	private val context: Context,
	private val forwardTime: Long
) : PlaybackSeekDataProvider() {
	// Loaded sheets of images by their number, only the few last used: one is over 20 MB
	private val sheets = object : LinkedHashMap<Int, Bitmap>(4, 0.75f, true) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>) = size > 2
	}
	private val requests = mutableMapOf<Int, Disposable>()
	private val pending = mutableMapOf<Int, MutableList<(Bitmap) -> Unit>>()
	private val labelPaint by lazy {
		Paint(Paint.ANTI_ALIAS_FLAG).apply {
			color = Color.WHITE
			textAlign = Paint.Align.CENTER
			setShadowLayer(3f, 0f, 1f, Color.BLACK)
		}
	}
	private var currentSeekPositions = LongArray(0)

	private var cachedPlaceholderThumbnail: Bitmap? = null

	override fun getSeekPositions(): LongArray {
		if (!videoPlayerAdapter.canSeek()) return LongArray(0)

		val currentSeekPosition = videoPlayerAdapter.currentPosition
		val videoEndPosition = videoPlayerAdapter.duration

		val firstSeekPosition = currentSeekPosition % forwardTime
		val lastSeekPosition = videoEndPosition - ((videoEndPosition - currentSeekPosition) % forwardTime)
		val seekPositionCount = ((lastSeekPosition - firstSeekPosition) / forwardTime).toInt() + 1

		val seekPositions = ArrayList<Long>(seekPositionCount + 2) // intermediate seek positions + beginning + end position
		seekPositions.add(0L)
		// Omit the first seek position if it represents the beginning of the video
		if (firstSeekPosition != 0L) {
			seekPositions.add(firstSeekPosition)
		}
		// Add all available seek positions but the last one
		for (i in 1..<seekPositionCount - 1) {
			seekPositions.add(firstSeekPosition + (i * forwardTime))
		}
		// Omit the last seek position if it represents the end of the video
		if (lastSeekPosition != videoEndPosition) {
			seekPositions.add(lastSeekPosition)
		}
		// Omit the video end seek position if it represents the beginning of the video
		if (videoEndPosition != 0L) {
			seekPositions.add(videoEndPosition)
		}

		currentSeekPositions = seekPositions.toLongArray()
		return currentSeekPositions
	}

	override fun getThumbnail(index: Int, callback: ResultCallback) {
		if (index >= currentSeekPositions.size) return

		val item = videoPlayerAdapter.currentlyPlayingItem
		val mediaSource = videoPlayerAdapter.currentMediaSource
		val mediaSourceId = mediaSource?.id?.toUUIDOrNull()
		if (item == null || mediaSource == null || mediaSourceId == null) return

		val maxWidth = context.resources.displayMetrics.widthPixels / 5
		val info = item.trickplay?.get(mediaSource.id)?.values?.let { pickTrickplay(it, maxWidth) } ?: return

		val position = currentSeekPositions[index]
		val tile = getTrickplayTile(info, position)

		val sheet = sheets[tile.sheet]
		if (sheet != null) {
			callback.onThumbnailLoaded(createThumbnail(sheet, tile, info, position), index)
			return
		}

		callback.onThumbnailLoaded(getPlaceholderThumbnail(info.width, info.height + labelHeight(info)), index)

		// Neighbouring thumbnails are on the same sheet: load it once and hand out the pieces
		val waiting = pending.getOrPut(tile.sheet) { mutableListOf() }
		waiting.add { loaded -> callback.onThumbnailLoaded(createThumbnail(loaded, tile, info, position), index) }
		if (waiting.size > 1) return

		val url = api.trickplayApi.getTrickplayTileImageUrl(
			itemId = item.id,
			width = info.width,
			index = tile.sheet,
			mediaSourceId = mediaSourceId,
		)

		requests[tile.sheet] = imageLoader.enqueue(ImageRequest.Builder(context).apply {
			data(url)
			size(Size.ORIGINAL)
			maxBitmapSize(Size(Dimension.Undefined, Dimension.Undefined))
			// The pieces are cut out by the CPU
			allowHardware(false)
			httpHeaders(NetworkHeaders.Builder().apply {
				set(
					key = "Authorization",
					value = AuthorizationHeaderBuilder.buildHeader(
						api.clientInfo.name,
						api.clientInfo.version,
						api.deviceInfo.id,
						api.deviceInfo.name,
						api.accessToken
					)
				)
			}.build())

			target(
				onError = { _ -> pending.remove(tile.sheet) },
				onSuccess = { image ->
					val loaded = image.toBitmap()
					sheets[tile.sheet] = loaded
					pending.remove(tile.sheet)?.forEach { it(loaded) }
				}
			)
		}.build())
	}

	private fun labelHeight(info: TrickplayInfoDto) = thumbnailLabelHeight(info.width)

	private fun createThumbnail(sheet: Bitmap, tile: TrickplayTile, info: TrickplayInfoDto, position: Long): Bitmap {
		val labelHeight = labelHeight(info)
		val result = Bitmap.createBitmap(info.width, info.height + labelHeight, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(result)
		canvas.drawBitmap(
			sheet,
			Rect(tile.x, tile.y, tile.x + info.width, tile.y + info.height),
			Rect(0, 0, info.width, info.height),
			null
		)

		labelPaint.textSize = labelHeight * 0.8f
		canvas.drawText(TimeUtils.formatMillis(position), info.width / 2f, result.height - labelHeight * 0.2f, labelPaint)
		return result
	}

	override fun reset() {
		for (request in requests.values) request.dispose()
		requests.clear()
		pending.clear()
		sheets.clear()

		currentSeekPositions = LongArray(0)
	}

	fun getPlaceholderThumbnail(width: Int, height: Int): Bitmap {
		if (cachedPlaceholderThumbnail?.width == width && cachedPlaceholderThumbnail?.height == height) {
			return cachedPlaceholderThumbnail!!
		}

		val color = ContextCompat.getColor(context, R.color.black_transparent_light)
		val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		result.eraseColor(color)
		cachedPlaceholderThumbnail = result
		return result
	}
}
