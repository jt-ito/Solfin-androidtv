package org.jellyfin.androidtv.ui.playback.syncplay

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.api.sockets.SocketConnection
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.api.sockets.SocketConnectionState
import timber.log.Timber

/**
 * Makes the SDK's socket connection, with one difference: every message is also handed to [tap], in the order it came in.
 *
 * The SDK hands its messages to the app through a state flow, which keeps only the last one when the server sends a few at
 * once. A watch party does exactly that all the time (a command and a state update go out together), and a lost command
 * means this device plays on while the group has paused. The server sends each message to one connection of a session
 * only, so a second connection next to this one would not help: the messages would be split between them.
 */
internal class SyncPlaySocketConnectionFactory(
	private val http: OkHttpFactory,
	private val tap: (String) -> Unit,
	private val onConnected: () -> Unit,
) : SocketConnectionFactory {
	override fun create(clientOptions: HttpClientOptions, scope: CoroutineScope): SocketConnection =
		SyncPlaySocketConnection(http.createClient(clientOptions), scope, tap, onConnected)
}

private class SyncPlaySocketConnection(
	private val client: OkHttpClient,
	private val scope: CoroutineScope,
	private val tap: (String) -> Unit,
	private val onConnected: () -> Unit,
) : SocketConnection {
	private var webSocket: WebSocket? = null

	private val _state = MutableStateFlow<SocketConnectionState>(SocketConnectionState.Disconnected())
	override val state: StateFlow<SocketConnectionState> = _state.asStateFlow()

	private val listener = object : WebSocketListener() {
		override fun onOpen(webSocket: WebSocket, response: Response) {
			Timber.d("WebSocket has opened")
			runCatching { onConnected() }
		}

		override fun onMessage(webSocket: WebSocket, text: String) {
			// Only the watch party needs every single message, in order
			if (text.contains("\"SyncPlay")) runCatching { tap(text) }.onFailure { Timber.w(it, "SyncPlay: a message could not be handled") }

			scope.launch { _state.value = SocketConnectionState.Message(text) }
		}

		override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
			Timber.d("WebSocket has closed, code=$code, reason=$reason")
			_state.value = SocketConnectionState.Disconnected()
			if (this@SyncPlaySocketConnection.webSocket == webSocket) this@SyncPlaySocketConnection.webSocket = null
		}

		override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
			Timber.w(t, "WebSocket has failed")
			_state.value = SocketConnectionState.Disconnected(t)
			if (this@SyncPlaySocketConnection.webSocket == webSocket) this@SyncPlaySocketConnection.webSocket = null
		}
	}

	override suspend fun connect(
		url: String,
		clientName: String,
		clientVersion: String,
		deviceId: String,
		deviceName: String,
		accessToken: String,
	): Boolean {
		if (webSocket != null) disconnect()

		val request = Request.Builder().apply {
			url(url)
			header(
				"Authorization",
				AuthorizationHeaderBuilder.buildHeader(
					clientName = clientName,
					clientVersion = clientVersion,
					deviceId = deviceId,
					deviceName = deviceName,
					accessToken = accessToken,
				)
			)
			header("User-Agent", "$clientName/$clientVersion")
		}.build()

		_state.value = SocketConnectionState.Connecting
		Timber.i("Connecting to $url")
		webSocket = client.newWebSocket(request, listener)

		// Wait until the first message that is not about connecting, to know the connection is valid
		return state.first { it != SocketConnectionState.Connecting } !is SocketConnectionState.Disconnected
	}

	override suspend fun send(message: String): Boolean {
		val socket = webSocket
		if (socket == null) {
			Timber.w("Unable to send message: webSocket is null")
			return false
		}
		return socket.send(message)
	}

	override suspend fun disconnect() {
		webSocket?.close(CLOSE_REASON_NORMAL, null)
		webSocket = null
	}

	private companion object {
		const val CLOSE_REASON_NORMAL = 1000
	}
}
