package org.jellyfin.androidtv.ui.playback.syncplay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.data.repository.ToridameRepository
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.PlaybackControllerContainer
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.baseItem
import kotlin.time.Duration.Companion.milliseconds
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.syncPlayApi
import org.jellyfin.sdk.api.client.extensions.timeSyncApi
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BufferRequestDto
import org.jellyfin.sdk.model.api.GroupInfoDto
import org.jellyfin.sdk.model.api.GroupUpdate
import org.jellyfin.sdk.model.api.IgnoreWaitRequestDto
import org.jellyfin.sdk.model.api.JoinGroupRequestDto
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.NewGroupRequestDto
import org.jellyfin.sdk.model.api.NextItemRequestDto
import org.jellyfin.sdk.model.api.PingRequestDto
import org.jellyfin.sdk.model.api.PlayQueueUpdate
import org.jellyfin.sdk.model.api.PlayQueueUpdateReason
import org.jellyfin.sdk.model.api.PlayRequestDto
import org.jellyfin.sdk.model.api.PreviousItemRequestDto
import org.jellyfin.sdk.model.api.ReadyRequestDto
import org.jellyfin.sdk.model.api.SeekRequestDto
import org.jellyfin.sdk.model.api.SendCommand
import org.jellyfin.sdk.model.api.SendCommandType
import org.jellyfin.sdk.model.api.SyncPlayCommandMessage
import org.jellyfin.sdk.model.api.SyncPlayGroupDoesNotExistUpdate
import org.jellyfin.sdk.model.api.SyncPlayGroupUpdateMessage
import org.jellyfin.sdk.model.api.SyncPlayGroupJoinedUpdate
import org.jellyfin.sdk.model.api.SyncPlayGroupLeftUpdate
import org.jellyfin.sdk.model.api.SyncPlayLibraryAccessDeniedUpdate
import org.jellyfin.sdk.model.api.SyncPlayNotInGroupUpdate
import org.jellyfin.sdk.model.api.SyncPlayPlayQueueUpdate
import org.jellyfin.sdk.model.api.SyncPlayQueueItem
import org.jellyfin.sdk.model.api.SyncPlayUserJoinedUpdate
import org.jellyfin.sdk.model.api.SyncPlayUserLeftUpdate
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import timber.log.Timber
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

/**
 * Lets this device take part in a SyncPlay group: it follows the group's play, pause and seek commands and tells the
 * group when it pauses, seeks or stalls. The server keeps the state, the playing itself is kept in step here, by
 * measuring the time difference with the server.
 *
 * Everything but the network calls runs on the main thread. The old video player and the music player take part; the new
 * video player does not.
 */
class SyncPlayManager(
	private val context: Context,
	private val api: ApiClient,
	private val container: PlaybackControllerContainer,
) : KoinComponent {
	// Looked up when needed, as the launcher asks this manager whether to let a play request through
	private val launcher by inject<PlaybackLauncher>()
	private val userRepository by inject<UserRepository>()
	private val mediaManager by inject<MediaManager>()
	private val playbackManager by inject<PlaybackManager>()
	private val toridame by inject<ToridameRepository>()

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private val main = Handler(Looper.getMainLooper())

	private val _group = MutableStateFlow<GroupInfoDto?>(null)

	/** The name of who is signed in, as the other members of a group see them. */
	val userName: String? get() = userRepository.currentUser.value?.name

	/** The group this device is in, or null. */
	val group: StateFlow<GroupInfoDto?> = _group

	private val _groupSettings = MutableStateFlow<ToridameRepository.SyncPlayGroupSettings?>(null)
	val groupSettings: StateFlow<ToridameRepository.SyncPlayGroupSettings?> = _groupSettings

	// Clock: server time minus local time, from the exchange with the least delay of the last few
	private class Sample(val offset: Double, val delay: Double)

	private val samples = ArrayDeque<Sample>()
	private var offsetMs = 0.0
	private var timeJob: Job? = null

	// Set when the player was closed here while the party goes on, so the others don't wait for this device
	private val _away = MutableStateFlow(false)
	val away: StateFlow<Boolean> = _away

	// Queue
	private var playlist: List<SyncPlayQueueItem> = emptyList()
	private var playingIndex = -1
	private var lastQueueUpdate = 0L

	// Commands
	private var lastCommand: SendCommand? = null
	private var lastCommandEmitted = 0L
	private var queuedCommand: SendCommand? = null
	private var scheduled: Runnable? = null
	private var syncAfter = 0L

	// Set while the manager itself drives the player, so that is not reported to the group as the user's doing
	private var applyingRemote = false

	// Set while an item of the group is being loaded; the player is paused and the group told when it is ready
	private var loading = false
	private var loadToken = 0

	private var startedWith: String? = null

	// Whether the loaded item of the group is music, which plays in a different player than video
	private var audioMode = false

	private var bufferingReported = false
	private var bufferingTimer: Runnable? = null
	private var syncLoop: Runnable? = null

	private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

	// The SDK hands out dates as local date-times in the zone of this device, and sends them back the same way
	private fun LocalDateTime.ms() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
	private fun serverDate(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
	private fun serverNow() = System.currentTimeMillis() + offsetMs.toLong()
	private fun toLocal(serverMs: Long) = serverMs - offsetMs.toLong()

	/** What the manager needs from a player, so video and music are handled by the same code. */
	private interface Output {
		val position: Long
		val playing: Boolean
		val paused: Boolean
		val itemId: UUID?
		val speed: Float
		fun play()
		fun pause()
		fun seek(ms: Long)
		fun setSpeed(speed: Float)
		fun stop()
	}

	private class VideoOutput(private val c: PlaybackController) : Output {
		override val position get() = c.currentPosition
		override val playing get() = c.isPlaying
		override val paused get() = c.isPaused
		override val itemId get() = c.currentlyPlayingItem?.id
		override val speed get() = c.playbackSpeed
		override fun play() { if (c.isPaused) c.playPause() }
		override fun pause() = c.pause()
		override fun seek(ms: Long) = c.seek(ms)
		override fun setSpeed(speed: Float) = c.setPlaybackSpeed(speed)
		override fun stop() = c.endPlayback(true)
	}

	private inner class AudioOutput : Output {
		private val state get() = playbackManager.state
		override val position get() = state.positionInfo.active.inWholeMilliseconds
		override val playing get() = state.playState.value == PlayState.PLAYING
		override val paused get() = state.playState.value == PlayState.PAUSED
		override val itemId get() = playbackManager.queue.entry.value?.baseItem?.id
		override val speed get() = state.speed.value
		override fun play() = state.unpause()
		override fun pause() = state.pause()
		override fun seek(ms: Long) = state.seek(ms.milliseconds)
		override fun setSpeed(speed: Float) = state.setSpeed(speed)
		override fun stop() = mediaManager.stopAudio(true)
	}

	private val audioOutput = AudioOutput()

	private fun controller(): Output? =
		if (audioMode) audioOutput.takeIf { mediaManager.hasAudioQueueItems() }
		else container.playbackController?.takeIf { it.hasInitializedVideoManager() }?.let(::VideoOutput)

	private fun currentEntry() = playlist.getOrNull(playingIndex)

	private inline fun remote(block: () -> Unit) {
		val before = applyingRemote
		applyingRemote = true
		try {
			block()
		} finally {
			applyingRemote = before
		}
	}

	// ---- Joining and leaving

	fun defaultGroupName(): String = userName?.let { "$it's group" } ?: "Watch party"

	fun create() {
		val name = defaultGroupName()
		scope.launch {
			runCatching { api.syncPlayApi.syncPlayCreateGroup(NewGroupRequestDto(name)) }
				.onFailure { Timber.w(it, "SyncPlay: could not create a group") }
		}
	}

	fun join(groupId: UUID) {
		scope.launch {
			runCatching { api.syncPlayApi.syncPlayJoinGroup(JoinGroupRequestDto(groupId)) }
				.onFailure { Timber.w(it, "SyncPlay: could not join the group") }
		}
	}

	/** Called when the video player is closed on this device. */
	fun onPlayerClosed() {
		// A stop by the whole group is not this device stepping out
		if (_group.value == null || loading || audioMode || lastCommand?.command == SendCommandType.STOP) return
		setAway(true)
	}

	/** Comes back to what the party is playing: joining again makes the server send its queue. */
	fun resume() {
		val group = _group.value ?: return
		setAway(false)
		lastQueueUpdate = 0
		join(group.groupId)
	}

	private fun setAway(away: Boolean) {
		if (_away.value == away) return
		_away.value = away
		scope.launch {
			runCatching { api.syncPlayApi.syncPlaySetIgnoreWait(IgnoreWaitRequestDto(away)) }
				.onFailure { Timber.w(it, "SyncPlay: could not tell the group") }
		}
	}

	fun leave() {
		scope.launch {
			runCatching { api.syncPlayApi.syncPlayLeaveGroup() }
				.onFailure { Timber.w(it, "SyncPlay: could not leave the group") }
		}
		main.post { leaveLocal() }
	}

	/** Called with every raw socket message about a watch party, see [SyncPlaySocketConnectionFactory]. */
	fun onSocketMessage(text: String) {
		if (text.contains("\"GroupUpdate\"")) {
			_group.value?.groupId?.let { refreshGroupSettings(it) }
		}
		when (val message = ApiSerializer.decodeSocketMessage(text)) {
			is SyncPlayGroupUpdateMessage -> onGroupUpdate(message.data)
			is SyncPlayCommandMessage -> message.data?.let(::onCommand)
			else -> Unit
		}
	}

	private fun refreshGroupSettings(groupId: UUID) {
		scope.launch {
			val settings = toridame.getSyncPlayGroup(groupId)
			withContext(Dispatchers.Main) {
				if (_group.value?.groupId == groupId && settings != null) {
					_groupSettings.value = settings
				}
			}
		}
	}

	/**
	 * The connection is up again. If this device thinks it is in a watch party, the server may have dropped it from it while
	 * the connection was gone, so it joins again: the server puts it back with the current state of the party, or tells it the
	 * party is gone.
	 */
	fun onSocketConnected() {
		main.post {
			val group = _group.value ?: return@post
			// The party sends its queue again on joining, and it is wanted even though it has not changed: the player may
			// be gone
			lastQueueUpdate = 0
			join(group.groupId)
		}
	}

	/**
	 * The server keeps a session in its group when the app is closed or killed, but this manager starts out knowing of
	 * none, so it leaves once for each sign-in, to put the two in agreement. This is called whenever the app opens a screen
	 * after starting, which happens again while in a watch party, so a repeat must not leave the group again.
	 */
	fun start() {
		val token = api.accessToken ?: return
		if (token == startedWith) return
		startedWith = token

		scope.launch { runCatching { api.syncPlayApi.syncPlayLeaveGroup() } }
	}

	private fun joinLocal(info: GroupInfoDto) {
		if (_group.value?.groupId != info.groupId) {
			resetState()
			startTimeSync()
			startSyncLoop()
			toast("Joined ${info.groupName}")
		}
		_group.value = info
		refreshGroupSettings(info.groupId)
	}

	private fun leaveLocal() {
		SyncPlayReactions.clear()
		if (_group.value == null) return
		_group.value = null
		_groupSettings.value = null
		timeJob?.cancel()
		syncLoop?.let(main::removeCallbacks)
		syncLoop = null
		resetState()
		controller()?.let(::resetSpeed)
		toast("Left the watch party")
	}

	private fun resetState() {
		cancelScheduled()
		bufferingTimer?.let(main::removeCallbacks)
		bufferingReported = false
		_away.value = false
		playlist = emptyList()
		playingIndex = -1
		lastQueueUpdate = 0
		lastCommand = null
		lastCommandEmitted = 0
		queuedCommand = null
		loading = false
		loadToken++
	}

	// ---- Clock

	private fun startTimeSync() {
		timeJob?.cancel()
		samples.clear()
		timeJob = scope.launch {
			var count = 0
			while (isActive) {
				runCatching { measureClock() }.onFailure { Timber.d(it, "SyncPlay: clock measurement failed") }
				// A few quick measurements to start with, then once a minute
				delay(if (count++ < 3) 1000 else 60_000)
			}
		}
	}

	private suspend fun measureClock() {
		val sent = System.currentTimeMillis()
		val response = api.timeSyncApi.getUtcTime().content
		val received = System.currentTimeMillis()

		val requestReceived = response.requestReceptionTime.ms()
		val responseSent = response.responseTransmissionTime.ms()

		val offset = ((requestReceived - sent) + (responseSent - received)) / 2.0
		val delay = (received - sent) - (responseSent - requestReceived).toDouble()

		withContext(Dispatchers.Main) {
			samples.addLast(Sample(offset, delay))
			if (samples.size > 8) samples.removeFirst()
			offsetMs = samples.minBy { it.delay }.offset
		}

		api.syncPlayApi.syncPlayPing(PingRequestDto((delay / 2).toLong().coerceAtLeast(0)))
	}

	// ---- From the server

	fun onGroupUpdate(update: GroupUpdate) {
		Timber.d("SyncPlay: group update ${update::class.simpleName}")
		main.post {
			when (update) {
				is SyncPlayGroupJoinedUpdate -> joinLocal(update.data)
				is SyncPlayGroupLeftUpdate,
				is SyncPlayNotInGroupUpdate -> leaveLocal()

				is SyncPlayGroupDoesNotExistUpdate -> {
					toast("That watch party no longer exists")
					_group.value = null
					resetState()
				}
				is SyncPlayLibraryAccessDeniedUpdate -> toast("You don't have access to everything in that watch party")
				is SyncPlayUserJoinedUpdate -> {
					_group.value = _group.value?.let { it.copy(participants = (it.participants + update.data).distinct()) }
					toast("${update.data} joined")
				}
				is SyncPlayUserLeftUpdate -> {
					_group.value = _group.value?.let { it.copy(participants = it.participants - update.data) }
					toast("${update.data} left")
				}
				is SyncPlayPlayQueueUpdate -> if (_group.value != null) onPlayQueue(update.data)
				else -> Unit
			}
		}
	}

	private fun onPlayQueue(update: PlayQueueUpdate) {
		val stamp = update.lastUpdate.ms()
		if (stamp <= lastQueueUpdate) return
		lastQueueUpdate = stamp

		playlist = update.playlist
		playingIndex = update.playingItemIndex

		when (update.reason) {
			PlayQueueUpdateReason.NEW_PLAYLIST,
			PlayQueueUpdateReason.SET_CURRENT_ITEM,
			PlayQueueUpdateReason.NEXT_ITEM,
			PlayQueueUpdateReason.PREVIOUS_ITEM -> startItem(update.startPositionTicks)

			// Changes to the rest of the queue keep what is playing going
			else -> Unit
		}
	}

	fun onCommand(command: SendCommand) {
		main.post {
			Timber.d("SyncPlay: command ${command.command} at ${command.positionTicks} (group=${_group.value != null}, loading=$loading, same item=${command.playlistItemId == currentEntry()?.playlistItemId})")
			if (_group.value == null) return@post

			val emitted = command.emittedAt.ms()
			if (emitted < lastCommandEmitted) return@post
			lastCommandEmitted = emitted

			// The command may be for an item this device has not been told about or has not loaded yet
			if (loading || command.playlistItemId != currentEntry()?.playlistItemId) {
				queuedCommand = command
				return@post
			}

			apply(command)
		}
	}

	// ---- Loading an item

	private fun startItem(startTicks: Long) {
		val entry = currentEntry() ?: return
		val token = ++loadToken
		loading = true
		setAway(false)
		queuedCommand = null
		lastCommand = null
		cancelScheduled()

		val ids = playlist.map { it.itemId }
		val index = playingIndex
		val startMs = startTicks / TICKS_PER_MS

		scope.launch {
			val items = runCatching {
				val byId = api.itemsApi.getItems(ids = ids, fields = ItemRepository.itemFields).content.items.associateBy { it.id }
				ids.mapNotNull { byId[it] }
			}.getOrNull()

			withContext(Dispatchers.Main) {
				if (token != loadToken) return@withContext
				if (items == null || items.size != ids.size) {
					loading = false
					toast("Couldn't load the watch party's video")
					return@withContext
				}
				audioMode = items[index].mediaType == MediaType.AUDIO
				open(items, index, startMs)
				awaitLoaded(token, entry, startMs, System.currentTimeMillis() + LOAD_TIMEOUT)
			}
		}
	}

	private fun open(items: List<BaseItemDto>, index: Int, startMs: Long) = remote {
		if (audioMode) {
			// One song at a time: the group moves to the next one, so the player's own queue stays out of it
			if (mediaManager.hasAudioQueueItems()) mediaManager.playNow(context, listOf(items[index]), 0, false)
			else launcher.launch(context, listOf(items[index]), null, false, 0)
			return@remote
		}
		val player = container.playbackController
		if (player != null && player.hasFragment() && player.hasInitializedVideoManager()) {
			player.playItems(items, index, startMs)
		} else {
			launcher.launch(context, items, startMs.toInt(), false, index)
		}
	}

	/** Waits for the item to play at its start, then pauses it and tells the group this device is ready. */
	private fun awaitLoaded(token: Int, entry: SyncPlayQueueItem, startMs: Long, deadline: Long) {
		main.postDelayed({
			if (token != loadToken) return@postDelayed

			val player = controller()
			val loaded = player != null &&
				player.itemId == entry.itemId &&
				player.playing &&
				// The music player starts at the beginning, it is moved to the start point below
				(audioMode || abs(player.position - startMs) < 3000)

			when {
				loaded -> {
					remote {
						player.pause()
						if (audioMode && abs(player.position - startMs) > PAUSE_SEEK_THRESHOLD) player.seek(startMs)
					}
					loading = false
					sendReady(player, false, startMs)
					queuedCommand?.takeIf { it.playlistItemId == entry.playlistItemId }?.let {
						queuedCommand = null
						lastCommand = it
						apply(it)
					}
				}

				System.currentTimeMillis() > deadline -> {
					loading = false
					toast("The watch party's video didn't start")
				}

				else -> awaitLoaded(token, entry, startMs, deadline)
			}
		}, 250)
	}

	// ---- Applying commands

	private fun cancelScheduled() {
		scheduled?.let(main::removeCallbacks)
		scheduled = null
	}

	private fun schedule(whenServerMs: Long, action: () -> Unit) {
		cancelScheduled()
		val wait = toLocal(whenServerMs) - System.currentTimeMillis()
		if (wait <= 0) {
			action()
		} else {
			val task = Runnable { scheduled = null; action() }
			scheduled = task
			main.postDelayed(task, wait)
		}
	}

	private fun apply(command: SendCommand) {
		Timber.d("SyncPlay: applying ${command.command}, controller=${controller() != null}, in ${toLocal(command.`when`.ms()) - System.currentTimeMillis()} ms, offset=$offsetMs")
		lastCommand = command
		val position = (command.positionTicks ?: 0L) / TICKS_PER_MS
		val at = command.`when`.ms()

		when (command.command) {
			SendCommandType.UNPAUSE -> {
				val player = controller() ?: return
				val wait = toLocal(at) - System.currentTimeMillis()
				val offsetMs = player.position - position
				when {
					wait > 0 && wait + offsetMs >= 0 && offsetMs <= 1000L -> {
						// Zero-seek phase-shifted start absorbs small position differences cleanly
						schedule(at + offsetMs) {
							val current = controller() ?: return@schedule
							remote { current.play() }
							syncAfter = System.currentTimeMillis() + UNPAUSE_SETTLE_TIME
						}
					}

					wait > 0 && wait + offsetMs < 0 && -(wait + offsetMs) <= SEEK_THRESHOLD -> {
						// Slightly behind: start immediately without seeking so wait time is absorbed for free
						cancelScheduled()
						remote { player.play() }
						syncAfter = System.currentTimeMillis() + UNPAUSE_SETTLE_TIME
					}

					else -> {
						// Get to the start point while there is still time, when the player is off by a noticeable amount
						if (wait > 0 && abs(offsetMs) > PAUSE_SEEK_THRESHOLD) {
							remote { player.seek(position) }
						}

						schedule(at) {
							val current = controller() ?: return@schedule
							val target = position + (serverNow() - at).coerceAtLeast(0)
							remote {
								current.play()
								// Late for the start: jump to where the group is now
								if (serverNow() > at + PAUSE_SEEK_THRESHOLD) current.seek(target)
							}
							syncAfter = System.currentTimeMillis() + UNPAUSE_SETTLE_TIME
						}
					}
				}
			}

			SendCommandType.PAUSE -> schedule(at) {
				val current = controller() ?: return@schedule
				remote {
					if (!current.paused) current.pause()
					if (abs(current.position - position) > PAUSE_SEEK_THRESHOLD) current.seek(position)
				}
				resetSpeed(current)
			}

			SendCommandType.STOP -> schedule(at) {
				remote { controller()?.stop() }
			}

			SendCommandType.SEEK -> schedule(at) { seekAndReady(position) }
		}
	}

	/** Seeks to the position, pauses there and tells the group this device is ready. */
	private fun seekAndReady(position: Long) {
		val token = ++loadToken
		val started = System.currentTimeMillis()
		var lastSeek = 0L

		fun poll() {
			main.postDelayed({
				if (token != loadToken) return@postDelayed
				val player = controller() ?: return@postDelayed

				val there = (player.playing || player.paused) && abs(player.position - position) < 1000
				when {
					there -> {
						remote { if (player.playing) player.pause() }
						resetSpeed(player)
						sendReady(player, false, position)
					}

					System.currentTimeMillis() - started > LOAD_TIMEOUT -> Unit

					else -> {
						// A seek asked for while another is going on is ignored by the player, so ask again
						if (System.currentTimeMillis() - lastSeek > 1500) {
							lastSeek = System.currentTimeMillis()
							remote { player.seek(position) }
						}
						poll()
					}
				}
			}, 250)
		}

		poll()
	}

	// ---- Keeping in step while playing

	private fun startSyncLoop() {
		val task = object : Runnable {
			override fun run() {
				correctDrift()
				main.postDelayed(this, 1000)
			}
		}
		syncLoop = task
		main.postDelayed(task, 1000)
	}

	private fun correctDrift() {
		val command = lastCommand ?: return
		// Music stopped by hand empties the player's queue: this device steps out, the others carry on
		if (audioMode && !loading && command.command != SendCommandType.STOP && playbackManager.queue.estimatedSize == 0) {
			lastCommand = null
			setAway(true)
			return
		}
		// A song that ended: the group goes to the next one (every device asks, the server takes the first)
		if (audioMode && command.command == SendCommandType.UNPAUSE && !loading && System.currentTimeMillis() > syncAfter &&
			playbackManager.state.playState.value == PlayState.STOPPED
		) {
			lastCommand = null
			interceptNext(ended = true)
			return
		}
		if (command.command != SendCommandType.UNPAUSE || loading || bufferingReported) return
		if (System.currentTimeMillis() < syncAfter) return

		val player = controller() ?: return
		if (!player.playing || player.itemId != currentEntry()?.itemId) return

		val groupPosition = (command.positionTicks ?: 0L) / TICKS_PER_MS + (serverNow() - command.`when`.ms())
		val diff = groupPosition - player.position

		when {
			abs(diff) < SPEED_MIN -> resetSpeed(player)

			// A small difference is closed by playing a little faster or slower
			abs(diff) < SEEK_THRESHOLD -> remote {
				player.setSpeed((1f + diff / 1000f).coerceIn(0.85f, 1.2f))
			}

			// A big one by jumping
			else -> {
				remote { player.seek(groupPosition) }
				resetSpeed(player)
				syncAfter = System.currentTimeMillis() + SETTLE_TIME
			}
		}
	}

	private fun resetSpeed(player: Output) {
		if (player.speed != 1f) remote { player.setSpeed(1f) }
	}

	// ---- Buffering

	/** Called by the video player when it starts or stops buffering. */
	fun onPlayerBuffering(buffering: Boolean) {
		main.post {
			if (_group.value == null || loading) return@post

			bufferingTimer?.let(main::removeCallbacks)
			bufferingTimer = null

			if (buffering) {
				// A short stall is not worth stopping the others for
				val timer = Runnable {
					val player = controller() ?: return@Runnable
					if (player.paused) return@Runnable
					val entry = currentEntry() ?: return@Runnable
					bufferingReported = true
					scope.launch {
						runCatching {
							api.syncPlayApi.syncPlayBuffering(
								BufferRequestDto(serverDate(serverNow()), player.position * TICKS_PER_MS, !player.paused, entry.playlistItemId)
							)
						}
					}
				}
				bufferingTimer = timer
				main.postDelayed(timer, maxOf(BUFFERING_DELAY, syncAfter - System.currentTimeMillis()))
			} else if (bufferingReported) {
				bufferingReported = false
				controller()?.let { sendReady(it, !it.paused) }
			}
		}
	}

	/**
	 * @param positionMs Where to say this device is, when it is the position it was asked to go to: the player lands a
	 * moment past it while the pause is on its way, and the server wants it within half a second or asks again. The start
	 * of the playback puts that right.
	 */
	private fun sendReady(player: Output, playing: Boolean, positionMs: Long = player.position) {
		val entry = currentEntry() ?: return
		val ticks = positionMs * TICKS_PER_MS
		val now = serverDate(serverNow())
		scope.launch {
			runCatching { api.syncPlayApi.syncPlayReady(ReadyRequestDto(now, ticks, playing, entry.playlistItemId)) }
				.onFailure { Timber.w(it, "SyncPlay: could not report ready") }
		}
	}

	// ---- What the user does on this device, which goes to the group instead of the player

	private fun following() = _group.value != null && !applyingRemote && !loading && currentEntry() != null

	fun isHost(): Boolean {
		val hostId = _groupSettings.value?.hostUserId ?: return false
		val userId = userRepository.currentUser.value?.id ?: return false
		return hostId == userId
	}

	fun canControlPlayback(): Boolean {
		val settings = _groupSettings.value ?: return true
		return settings.allowAllPlaybackControl || isHost()
	}

	fun canEditQueue(): Boolean {
		val settings = _groupSettings.value ?: return true
		return settings.allowAllQueueControl || isHost()
	}

	fun canSendReaction(): Boolean {
		val settings = _groupSettings.value ?: return true
		return settings.allowAllReactions || isHost()
	}

	/** Whether the group's queue has a song after / before the current one, or null when not in a watch party. */
	// Asked while the song is still loading too, which is when the screen decides which buttons to enable
	fun hasNext(): Boolean? = if (_group.value != null && currentEntry() != null) playingIndex < playlist.lastIndex else null

	fun hasPrevious(): Boolean? = if (_group.value != null && currentEntry() != null) playingIndex > 0 else null

	/** @return true when the request went to the group and the player should leave it be. */
	fun interceptPause(): Boolean {
		if (!following()) return false
		if (!canControlPlayback()) {
			main.post { toast(context.getString(R.string.syncplay_playback_restricted)) }
			return true
		}
		scope.launch { runCatching { api.syncPlayApi.syncPlayPause() } }
		return true
	}

	fun interceptUnpause(): Boolean {
		if (!following()) return false
		if (!canControlPlayback()) {
			main.post { toast(context.getString(R.string.syncplay_playback_restricted)) }
			return true
		}
		scope.launch { runCatching { api.syncPlayApi.syncPlayUnpause() } }
		return true
	}

	fun interceptSeek(positionMs: Long): Boolean {
		if (!following()) return false
		if (!canControlPlayback()) {
			main.post { toast(context.getString(R.string.syncplay_playback_restricted)) }
			return true
		}
		scope.launch { runCatching { api.syncPlayApi.syncPlaySeek(SeekRequestDto(positionMs * TICKS_PER_MS)) } }
		return true
	}

	/** @param ended the item finished by itself, which the server lets anyone move on from. */
	fun interceptNext(ended: Boolean): Boolean {
		if (!following()) return false
		if (!ended && !canEditQueue()) {
			main.post { toast(context.getString(R.string.syncplay_queue_restricted)) }
			return true
		}
		val id = currentEntry()?.playlistItemId ?: return false
		scope.launch { runCatching { api.syncPlayApi.syncPlayNextItem(NextItemRequestDto(id)) } }
		return true
	}

	fun interceptPrevious(): Boolean {
		if (!following()) return false
		if (!canEditQueue()) {
			main.post { toast(context.getString(R.string.syncplay_queue_restricted)) }
			return true
		}
		val id = currentEntry()?.playlistItemId ?: return false
		scope.launch { runCatching { api.syncPlayApi.syncPlayPreviousItem(PreviousItemRequestDto(id)) } }
		return true
	}

	/** A request to play something: the group plays it, not only this device. */
	fun interceptLaunch(items: List<BaseItemDto>, index: Int, positionMs: Int?): Boolean {
		if (_group.value == null || applyingRemote) return false
		if (!canEditQueue()) {
			main.post { toast(context.getString(R.string.syncplay_queue_restricted)) }
			return true
		}
		scope.launch {
			runCatching {
				api.syncPlayApi.syncPlaySetNewQueue(
					PlayRequestDto(items.map { it.id }, index, (positionMs ?: 0) * TICKS_PER_MS)
				)
			}
		}
		return true
	}

	private companion object {
		const val TICKS_PER_MS = 10_000L

		// Keep paused/start alignment tight, but close larger drift during playback smoothly by speed
		const val PAUSE_SEEK_THRESHOLD = 300L
		const val SEEK_THRESHOLD = 3000L
		const val SPEED_MIN = 100L

		// Time to leave the player alone after it started or jumped, before looking at its drift
		const val UNPAUSE_SETTLE_TIME = 1000L
		const val SETTLE_TIME = 3000L
		const val BUFFERING_DELAY = 2000L
		const val LOAD_TIMEOUT = 30_000L
	}
}
