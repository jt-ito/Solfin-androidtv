package org.jellyfin.androidtv.ui.shared.sidemenu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.playback.syncplay.SyncPlayManager
import org.jellyfin.sdk.model.api.GroupInfoDto
import org.koin.compose.koinInject

/**
 * Watch parties (SyncPlay): lists the groups on the server to join, starts a new one, or shows the one this device is in
 * so it can be left. Playing something while in a group plays it for everybody in it.
 */
@Composable
fun SyncPlayDialog(visible: Boolean, onDismissRequest: () -> Unit) {
	val manager = koinInject<SyncPlayManager>()
	val current by manager.group.collectAsState()
	val firstFocus = remember { FocusRequester() }

	var groups by remember { mutableStateOf<List<GroupInfoDto>?>(null) }

	LaunchedEffect(visible, current?.groupId) {
		if (!visible) return@LaunchedEffect
		groups = if (current == null) manager.listGroups() else emptyList()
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
				Button(
					modifier = Modifier.focusRequester(firstFocus),
					onClick = {
						manager.leave()
						onDismissRequest()
					},
				) { Text(stringResource(R.string.syncplay_leave)) }
			} else {
				Button(
					modifier = Modifier.focusRequester(firstFocus),
					onClick = {
						manager.create()
						onDismissRequest()
					},
				) { Text(stringResource(R.string.syncplay_start)) }

				val list = groups
				when {
					list == null -> Text(stringResource(R.string.syncplay_loading), color = JellyfinTheme.colorScheme.onBackground)
					list.isEmpty() -> Text(stringResource(R.string.syncplay_none), color = JellyfinTheme.colorScheme.listCaption)
					else -> Column(
						modifier = Modifier.verticalScroll(rememberScrollState()),
						verticalArrangement = Arrangement.spacedBy(8.dp),
					) {
						for (item in list) {
							Button(onClick = {
								manager.join(item.groupId)
								onDismissRequest()
							}) {
								Text("${item.groupName}  ·  ${item.participants.joinToString(", ")}")
							}
						}
					}
				}
			}
		}
	}
}
