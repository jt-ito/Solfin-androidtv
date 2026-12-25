package org.jellyfin.androidtv.ui.playback

import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.UriUtil
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.data.compat.PlaybackException
import org.jellyfin.androidtv.data.compat.StreamInfo
import org.jellyfin.androidtv.data.compat.VideoOptions
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.hlsSegmentApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

private fun createStreamInfo(
	api: ApiClient,
	options: VideoOptions,
	response: PlaybackInfoResponse,
): StreamInfo = StreamInfo().apply {
	val source = response.mediaSources.firstOrNull {
		options.mediaSourceId != null && it.id == options.mediaSourceId
	} ?: response.mediaSources.firstOrNull()

	itemId = options.itemId
	mediaSource = source
	runTimeTicks = source?.runTimeTicks
	playSessionId = response.playSessionId

	if (source == null) return@apply

	if (options.enableDirectPlay && source.supportsDirectPlay) {
		playMethod = PlayMethod.DIRECT_PLAY
		container = source.container
		mediaUrl = when {
			source.isRemote && source.path != null -> source.path
			else -> api.videosApi.getVideoStreamUrl(
				itemId = itemId,
				container = container,
				mediaSourceId = source.id,
				static = true,
				tag = source.eTag,
				liveStreamId = source.liveStreamId,
			)
		}
	} else if (options.enableDirectStream && source.supportsDirectStream) {
		playMethod = PlayMethod.DIRECT_STREAM
		container = source.transcodingContainer
		mediaUrl = api.createUrl(requireNotNull(source.transcodingUrl), ignorePathParameters = true)
	} else if (source.supportsTranscoding) {
		playMethod = PlayMethod.TRANSCODE
		container = source.transcodingContainer
		mediaUrl = api.createUrl(requireNotNull(source.transcodingUrl), ignorePathParameters = true)
	}
}

private val PREPARE_TIMEOUT = 15.seconds
private const val TICKS_PER_SECOND = 10_000_000L

/** The address in an HLS [playlist] of what plays at [seconds]. */
internal fun findSegment(playlist: String, seconds: Double): String? {
	var end = 0.0
	var address: String? = null
	for (line in playlist.lineSequence().map { it.trim() }) {
		if (line.startsWith("#EXTINF:")) end += line.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull() ?: 0.0
		if (line.isEmpty() || line.startsWith("#")) continue
		address = line
		if (end > seconds) break
	}
	return address
}

class PlaybackManager(
	private val api: ApiClient,
	private val httpDataSourceFactory: HttpDataSource.Factory,
) {
	/**
	 * Same as [getVideoStreamInfo], but only answers when the server has the video at that position ready, so the
	 * stream that is playing now can go on until then. A new stream also starts sooner: the player asks for the header
	 * first, and the server would start converting at the beginning for that.
	 */
	fun prepareVideoStream(
		lifecycleOwner: LifecycleOwner,
		options: VideoOptions,
		startTimeTicks: Long,
		callback: Response<StreamInfo>,
	) = lifecycleOwner.lifecycleScope.launch {
		getVideoStreamInfoInternal(options, startTimeTicks).fold(
			onSuccess = { stream ->
				if (startTimeTicks > 0 && stream.playMethod != PlayMethod.DIRECT_PLAY) withTimeoutOrNull(PREPARE_TIMEOUT) {
					runInterruptible(Dispatchers.IO) {
						runCatching { requestSegmentAt(stream.mediaUrl, startTimeTicks / TICKS_PER_SECOND.toDouble()) }
							.onFailure { Timber.w(it, "Could not prepare the stream, switching without") }
					}
				}
				callback.onResponse(stream)
			},
			onFailure = { callback.onError(Exception(it)) },
		)
	}

	/** Asking for a piece of the video makes the server start converting there; it answers when that piece is done. */
	@OptIn(UnstableApi::class)
	private fun requestSegmentAt(masterUrl: String?, seconds: Double) {
		if (masterUrl == null || !masterUrl.substringBefore('?').endsWith(".m3u8")) return

		val variant = findSegment(read(masterUrl), 0.0) ?: return
		val playlistUrl = UriUtil.resolve(masterUrl, variant)
		val segment = findSegment(read(playlistUrl), seconds) ?: return

		val source = httpDataSourceFactory.createDataSource()
		try {
			source.open(DataSpec(UriUtil.resolve(playlistUrl, segment).toUri()))
		} finally {
			source.close()
		}
	}

	@OptIn(UnstableApi::class)
	private fun read(url: String): String {
		val source = httpDataSourceFactory.createDataSource()
		try {
			source.open(DataSpec(url.toUri()))
			return DataSourceUtil.readToEnd(source).decodeToString()
		} finally {
			source.close()
		}
	}

	fun getVideoStreamInfo(
		lifecycleOwner: LifecycleOwner,
		options: VideoOptions,
		startTimeTicks: Long,
		callback: Response<StreamInfo>,
	) = lifecycleOwner.lifecycleScope.launch {
		getVideoStreamInfoInternal(options, startTimeTicks).fold(
			onSuccess = { callback.onResponse(it) },
			onFailure = { callback.onError(Exception(it)) },
		)
	}

	fun changeVideoStream(
		lifecycleOwner: LifecycleOwner,
		stream: StreamInfo,
		options: VideoOptions,
		startTimeTicks: Long,
		callback: Response<StreamInfo>
	) = lifecycleOwner.lifecycleScope.launch {
		if (stream.playSessionId != null && stream.playMethod != PlayMethod.DIRECT_PLAY) {
			withContext(Dispatchers.IO) {
				api.hlsSegmentApi.stopEncodingProcess(api.deviceInfo.id, stream.playSessionId)
			}
		}

		getVideoStreamInfoInternal(options, startTimeTicks).fold(
			onSuccess = { callback.onResponse(it) },
			onFailure = { callback.onError(Exception(it)) },
		)
	}

	private suspend fun getVideoStreamInfoInternal(
		options: VideoOptions,
		startTimeTicks: Long
	) = runCatching {
		val response = withContext(Dispatchers.IO) {
			api.mediaInfoApi.getPostedPlaybackInfo(
				itemId = requireNotNull(options.itemId) { "Item id cannot be null" },
				data = PlaybackInfoDto(
					mediaSourceId = options.mediaSourceId,
					startTimeTicks = startTimeTicks,
					deviceProfile = options.profile,
					enableDirectStream = options.enableDirectStream,
					enableDirectPlay = options.enableDirectPlay,
					maxAudioChannels = options.maxAudioChannels,
					audioStreamIndex = options.audioStreamIndex.takeIf { it != null && it >= 0 },
					subtitleStreamIndex = options.subtitleStreamIndex,
					allowVideoStreamCopy = true,
					allowAudioStreamCopy = true,
					autoOpenLiveStream = true,
					alwaysBurnInSubtitleWhenTranscoding = options.alwaysBurnInSubtitleWhenTranscoding,
				)
			).content
		}

		if (response.errorCode != null) {
			throw PlaybackException().apply {
				errorCode = response.errorCode!!
			}
		}

		createStreamInfo(api, options, response)
	}
}
