package org.jellyfin.androidtv.ui.shared.sidemenu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ToridameRepository
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.playback.syncplay.SyncPlayManager
import org.jellyfin.androidtv.ui.startup.StartupTextField
import org.koin.compose.koinInject

/**
 * Watch parties (SyncPlay): lists the groups on the server to join, starts a new one, or shows the one this device is in
 * so it can be left or configured by its host. Playing something while in a group plays it for everybody in it.
 */
@Composable
fun SyncPlayDialog(visible: Boolean, onDismissRequest: () -> Unit) {
	val manager = koinInject<SyncPlayManager>()
	val toridame = koinInject<ToridameRepository>()
	val current by manager.group.collectAsState()
	val settings by manager.groupSettings.collectAsState()
	val firstFocus = remember { FocusRequester() }
	val scope = rememberCoroutineScope()

	var groups by remember { mutableStateOf<List<ToridameRepository.SyncPlayGroupSettings>?>(null) }
	var pinTarget by remember { mutableStateOf<ToridameRepository.SyncPlayGroupSettings?>(null) }
	var pinInput by remember { mutableStateOf("") }
	var pinError by remember { mutableStateOf<String?>(null) }
	var editingPin by remember { mutableStateOf(false) }
	var creatingPrivate by remember { mutableStateOf(false) }
	val away by manager.away.collectAsState()

	LaunchedEffect(visible, current?.groupId) {
		if (!visible) return@LaunchedEffect
		pinTarget = null
		pinInput = ""
		pinError = null
		editingPin = false
		creatingPrivate = false
		groups = if (current == null) toridame.listSyncPlayGroups() else emptyList()
		runCatching { firstFocus.requestFocus() }
	}

	DialogBase(visible = visible, onDismissRequest = onDismissRequest) {
		Column(
			modifier = Modifier
				.width(640.dp)
				.clip(RoundedCornerShape(16.dp))
				.background(JellyfinTheme.colorScheme.surface)
				.padding(28.dp),
			verticalArrangement = Arrangement.spacedBy(14.dp),
		) {
			Text(text = stringResource(R.string.syncplay_title), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = JellyfinTheme.colorScheme.onBackground)

			val group = current
			if (group != null) {
				Text(text = group.groupName, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = JellyfinTheme.colorScheme.onBackground)
				Text(
					text = stringResource(R.string.syncplay_watching, group.participants.joinToString(", ")),
					fontSize = 16.sp,
					color = JellyfinTheme.colorScheme.listCaption,
				)
				Text(text = stringResource(R.string.syncplay_hint), fontSize = 16.sp, color = JellyfinTheme.colorScheme.onBackground)

				val activeSettings = settings
				if (manager.isHost() && activeSettings != null) {
					val everyone = stringResource(R.string.syncplay_everyone)
					val hostOnly = stringResource(R.string.syncplay_host_only)
					val onLabel = stringResource(R.string.syncplay_on)
					val offLabel = stringResource(R.string.syncplay_off)
					val pinRequiredMsg = stringResource(R.string.syncplay_pin_required)

					Column(
						modifier = Modifier.verticalScroll(rememberScrollState()),
						verticalArrangement = Arrangement.spacedBy(8.dp),
					) {
						Button(onClick = {
							if (activeSettings.isPrivate) {
								scope.launch { toridame.updateSyncPlayGroupSettings(isPrivate = false) }
								editingPin = false
							} else {
								pinInput = ""
								pinError = null
								editingPin = true
							}
						}) {
							Text(stringResource(R.string.syncplay_setting_private, if (activeSettings.isPrivate) onLabel else offLabel))
						}

						if (editingPin) {
							Text(text = stringResource(R.string.syncplay_pin_label), fontSize = 14.sp, color = JellyfinTheme.colorScheme.listCaption)
							StartupTextField(
								value = pinInput,
								onValueChange = { pinInput = it; pinError = null },
								password = true,
							)
							if (pinError != null) {
								Text(text = pinError!!, fontSize = 14.sp, color = JellyfinTheme.colorScheme.recording)
							}
							Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
								Button(onClick = {
									val trimmed = pinInput.trim()
									if (trimmed.isEmpty()) {
										pinError = pinRequiredMsg
									} else {
										scope.launch {
											toridame.updateSyncPlayGroupSettings(isPrivate = true, pin = trimmed)
											editingPin = false
											pinInput = ""
										}
									}
								}) { Text(stringResource(R.string.syncplay_on)) }
								Button(onClick = { editingPin = false; pinInput = "" }) {
									Text(stringResource(R.string.syncplay_back))
								}
							}
						}

						Button(onClick = {
							scope.launch {
								toridame.updateSyncPlayGroupSettings(allowAllPlaybackControl = !activeSettings.allowAllPlaybackControl)
							}
						}) {
							Text(stringResource(R.string.syncplay_setting_playback, if (activeSettings.allowAllPlaybackControl) everyone else hostOnly))
						}

						Button(onClick = {
							scope.launch {
								toridame.updateSyncPlayGroupSettings(allowAllQueueControl = !activeSettings.allowAllQueueControl)
							}
						}) {
							Text(stringResource(R.string.syncplay_setting_queue, if (activeSettings.allowAllQueueControl) everyone else hostOnly))
						}

						Button(onClick = {
							scope.launch {
								toridame.updateSyncPlayGroupSettings(allowAllReactions = !activeSettings.allowAllReactions)
							}
						}) {
							Text(stringResource(R.string.syncplay_setting_reactions, if (activeSettings.allowAllReactions) everyone else hostOnly))
						}
					}
				}

				if (away) {
					Button(onClick = {
						manager.resume()
						onDismissRequest()
					}) { Text(stringResource(R.string.syncplay_resume)) }
				}

				Button(
					modifier = Modifier.focusRequester(firstFocus),
					onClick = {
						manager.leave()
						onDismissRequest()
					},
				) { Text(stringResource(R.string.syncplay_leave)) }
			} else if (pinTarget != null) {
				val target = pinTarget!!
				val wrongPinMsg = stringResource(R.string.syncplay_pin_wrong)
				val lockedMsg = stringResource(R.string.syncplay_pin_locked)
				Text(text = target.groupName, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = JellyfinTheme.colorScheme.onBackground)
				Text(text = stringResource(R.string.syncplay_pin_label), fontSize = 14.sp, color = JellyfinTheme.colorScheme.listCaption)
				StartupTextField(
					value = pinInput,
					onValueChange = { pinInput = it; pinError = null },
					password = true,
					modifier = Modifier.focusRequester(firstFocus),
				)
				if (pinError != null) {
					Text(text = pinError!!, fontSize = 14.sp, color = JellyfinTheme.colorScheme.recording)
				}
				Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
					Button(onClick = {
						scope.launch {
							when (toridame.joinSyncPlayGroup(target.groupId, pinInput)) {
								in 200..299 -> onDismissRequest()
								429 -> pinError = lockedMsg
								else -> pinError = wrongPinMsg
							}
						}
					}) { Text(stringResource(R.string.syncplay_join)) }
					Button(onClick = { pinTarget = null; pinInput = ""; pinError = null }) {
						Text(stringResource(R.string.syncplay_back))
					}
				}
			} else {
				Button(
					modifier = Modifier.focusRequester(firstFocus),
					onClick = {
						manager.create()
						onDismissRequest()
					},
				) { Text(stringResource(R.string.syncplay_start)) }

				val pinRequiredMsg = stringResource(R.string.syncplay_pin_required)
				val partyName = manager.defaultGroupName()
				if (creatingPrivate) {
					Text(text = stringResource(R.string.syncplay_pin_label), fontSize = 14.sp, color = JellyfinTheme.colorScheme.listCaption)
					StartupTextField(
						value = pinInput,
						onValueChange = { pinInput = it.take(32); pinError = null },
						password = true,
					)
					if (pinError != null) {
						Text(text = pinError!!, fontSize = 14.sp, color = JellyfinTheme.colorScheme.recording)
					}
					Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
						Button(onClick = {
							val pin = pinInput.trim()
							if (pin.isEmpty()) {
								pinError = pinRequiredMsg
							} else {
								scope.launch {
									if (toridame.createPrivateSyncPlayGroup(partyName, pin)) onDismissRequest()
								}
							}
						}) { Text(stringResource(R.string.syncplay_start)) }
						Button(onClick = { creatingPrivate = false; pinInput = ""; pinError = null }) {
							Text(stringResource(R.string.syncplay_back))
						}
					}
				} else {
					Button(onClick = { creatingPrivate = true; pinInput = ""; pinError = null }) {
						Text(stringResource(R.string.syncplay_start_private))
					}
				}

				val list = groups
				when {
					list == null -> Text(stringResource(R.string.syncplay_loading), color = JellyfinTheme.colorScheme.onBackground)
					list.isEmpty() -> Text(stringResource(R.string.syncplay_none), color = JellyfinTheme.colorScheme.listCaption)
					else -> Column(
						modifier = Modifier.verticalScroll(rememberScrollState()),
						verticalArrangement = Arrangement.spacedBy(8.dp),
					) {
						val pinLabel = stringResource(R.string.syncplay_pin_label)
						for (item in list) {
							Button(onClick = {
								if (item.isPrivate) {
									pinTarget = item
									pinInput = ""
									pinError = null
								} else {
									manager.join(item.groupId)
									onDismissRequest()
								}
							}) {
								val pin = if (item.isPrivate) "  ·  $pinLabel" else ""
								Text("${item.groupName}  ·  ${item.participants.joinToString(", ")}$pin")
							}
						}
					}
				}
			}
		}
	}
}
