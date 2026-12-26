package org.jellyfin.androidtv.ui.browsing

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.leanback.widget.ObjectAdapter
import kotlinx.coroutines.android.awaitFrame
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.SmoothBringIntoViewSpec
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.presentation.CardViewHolderContent

/** What the grid tells the screen around it. */
interface LibraryGridListener {
	fun onItemFocused(item: BaseRowItem, position: Int)
	fun onItemClicked(item: BaseRowItem)
	fun onMenu()
	fun onLetter(letter: String)

	/** Up was pressed on the first row: the focus goes on to the buttons above. */
	fun onLeaveTop()
}

/** What the screen tells the grid: what to show, and where the focus should go. */
class LibraryGridState {
	var adapter by mutableStateOf<ItemRowAdapter?>(null)
	var columns by mutableIntStateOf(6)
	var imageType by mutableStateOf(ImageType.POSTER)

	/** Whether the strip of letters at the side is shown (only when the list is sorted by name). */
	var showLetters by mutableStateOf(false)

	/** The letter the list was jumped to, if any. */
	var activeLetter by mutableStateOf<String?>(null)

	/** Counts up to send the grid back to its first title (after a jump along the alphabet or a new sort). */
	var scrollToTop by mutableIntStateOf(0)

	/** Set to move the focus to the first title as soon as there is one. */
	var wantFocus by mutableStateOf(false)

	internal val gridFocus = FocusRequester()
	internal var focusedLetter by mutableStateOf<String?>(null)
}

@OptIn(ExperimentalFoundationApi::class)
private val GridScroll = SmoothBringIntoViewSpec(CenterFocusedSpec)

private val GridStartPadding = 56.dp
private val GridSpacing = 14.dp
private const val FOCUS_SCALE = 1.05f

/** Keeps the row that has the focus in the middle of the grid, the way a TV list is expected to move. */
@OptIn(ExperimentalFoundationApi::class)
private object CenterFocusedSpec : BringIntoViewSpec {
	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
		offset - (containerSize - size) / 2f
}

/**
 * The titles of a library as a grid of posters with the name and the year under each, and a strip of letters at the side
 * to jump along the alphabet. The titles come from [LibraryGridState.adapter], which pages them in as the end is reached.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun LibraryGrid(
	state: LibraryGridState,
	listener: LibraryGridListener,
	modifier: Modifier = Modifier,
) {
	val adapter = state.adapter ?: return
	val items by adapter.snapshotItems()
	val gridState = rememberLazyGridState()

	LaunchedEffect(state.scrollToTop) { gridState.scrollToItem(0) }

	LaunchedEffect(state.wantFocus, items.isNotEmpty()) {
		if (state.wantFocus && items.isNotEmpty()) {
			awaitFrame()
			runCatching { state.gridFocus.requestFocus() }
			state.wantFocus = false
		}
	}

	Row(modifier = modifier.fillMaxSize()) {
		BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxHeight()) {
			val columns = state.columns.coerceAtLeast(1)
			val endPadding = 8.dp
			val cardWidth = (maxWidth - GridStartPadding - endPadding - GridSpacing * (columns - 1)) / columns

			CompositionLocalProvider(LocalBringIntoViewSpec provides GridScroll) {
				LazyVerticalGrid(
					columns = GridCells.Fixed(columns),
					state = gridState,
					contentPadding = PaddingValues(start = GridStartPadding, end = endPadding, top = 12.dp, bottom = 40.dp),
					horizontalArrangement = Arrangement.spacedBy(GridSpacing),
					verticalArrangement = Arrangement.spacedBy(10.dp),
					modifier = Modifier
						.fillMaxSize()
						.focusRequester(state.gridFocus)
						.focusRestorer()
						.focusGroup(),
				) {
					itemsIndexed(items) { index, item ->
						if (item is BaseRowItem) {
							LibraryGridItem(
								item = item,
								index = index,
								columns = columns,
								cardWidth = cardWidth,
								state = state,
								listener = listener,
							)
						}
					}
				}
			}
		}

		if (state.showLetters) LetterStrip(state, listener)
	}
}

@Composable
private fun LibraryGridItem(
	item: BaseRowItem,
	index: Int,
	columns: Int,
	cardWidth: Dp,
	state: LibraryGridState,
	listener: LibraryGridListener,
) {
	val context = LocalContext.current
	var focused by remember { mutableStateOf(false) }
	val scale by animateFloatAsState(if (focused) FOCUS_SCALE else 1f, label = "LibraryCardScale")
	val shape = JellyfinTheme.shapes.medium

	Column(
		horizontalAlignment = Alignment.CenterHorizontally,
		modifier = Modifier
			.width(cardWidth)
			.graphicsLayer {
				scaleX = scale
				scaleY = scale
			}
			.onPreviewKeyEvent {
				if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp && index < columns) {
					listener.onLeaveTop()
					true
				} else if (it.type == KeyEventType.KeyUp && it.key == Key.Menu) {
					listener.onMenu()
					true
				} else {
					false
				}
			}
			.onFocusChanged {
				focused = it.isFocused
				if (it.isFocused) {
					state.focusedLetter = letterOf(item, context)
					listener.onItemFocused(item, index)
				}
			}
			.combinedClickable(
				interactionSource = remember { MutableInteractionSource() },
				indication = null,
				onClick = { listener.onItemClicked(item) },
				onLongClick = { listener.onMenu() },
			),
	) {
		Box(
			modifier = Modifier
				.then(if (focused) Modifier.border(3.dp, JellyfinTheme.colorScheme.focusRing, shape) else Modifier)
				.padding(2.dp)
		) {
			CardViewHolderContent(
				item = item,
				focused = focused,
				showInfo = false,
				imageType = state.imageType,
				staticHeight = 0,
				uniformAspect = true,
				fixedWidth = cardWidth - 4.dp,
			)
		}

		val title = item.getCardName(context).orEmpty()
		val year = item.baseItem?.productionYear?.toString() ?: item.getSubText(context).orEmpty()

		Text(
			text = title,
			fontSize = 15.sp,
			fontWeight = FontWeight.SemiBold,
			color = JellyfinTheme.colorScheme.onBackground,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			textAlign = TextAlign.Center,
			modifier = Modifier.padding(top = 6.dp),
		)
		Text(
			text = year,
			fontSize = 13.sp,
			color = JellyfinTheme.colorScheme.onBackground.copy(alpha = 0.7f),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			textAlign = TextAlign.Center,
		)
	}
}

/** The letter a title is filed under in an A to Z list; '#' for anything that does not start with one. */
private fun letterOf(item: BaseRowItem, context: android.content.Context): String {
	val name = item.baseItem?.sortName ?: item.getName(context) ?: return "#"
	val first = name.trimStart().firstOrNull()?.uppercaseChar() ?: return "#"
	return if (first in 'A'..'Z') first.toString() else "#"
}

@Composable
private fun LetterStrip(state: LibraryGridState, listener: LibraryGridListener) {
	val letters = "#" + stringResource(R.string.byletter_letters)
	val current = state.activeLetter ?: state.focusedLetter

	Column(
		verticalArrangement = Arrangement.SpaceEvenly,
		horizontalAlignment = Alignment.CenterHorizontally,
		modifier = Modifier
			.fillMaxHeight()
			.width(34.dp)
			.padding(vertical = 10.dp, horizontal = 2.dp),
	) {
		for (letter in letters) {
			val text = letter.toString()
			var focused by remember { mutableStateOf(false) }
			val active = text == current
			val colors = JellyfinTheme.colorScheme

			Box(
				contentAlignment = Alignment.Center,
				modifier = Modifier
					.weight(1f)
					.width(26.dp)
					.clip(CircleShape)
					.background(if (focused) colors.buttonFocused else androidx.compose.ui.graphics.Color.Transparent)
					.then(if (focused) Modifier.border(2.dp, colors.buttonFocusedOutline, CircleShape) else Modifier)
					.onFocusChanged { focused = it.isFocused }
					.combinedClickable(
						interactionSource = remember { MutableInteractionSource() },
						indication = null,
						onClick = { listener.onLetter(text) },
					),
			) {
				Text(
					text = text,
					fontSize = 12.sp,
					fontWeight = if (active || focused) FontWeight.Bold else FontWeight.Normal,
					color = when {
						focused -> colors.onButtonFocused
						active -> colors.badge
						else -> colors.onBackground.copy(alpha = 0.6f)
					},
				)
			}
		}
	}
}

/** What is in the adapter, as state that changes whenever the adapter does. */
@Composable
private fun ObjectAdapter.snapshotItems(): State<List<Any?>> {
	val state = remember(this) { mutableStateOf<List<Any?>>(List(size()) { get(it) }) }

	DisposableEffect(this) {
		val observer = object : ObjectAdapter.DataObserver() {
			override fun onChanged() {
				state.value = List(size()) { get(it) }
			}
		}
		registerObserver(observer)
		state.value = List(size()) { get(it) }
		onDispose { unregisterObserver(observer) }
	}

	return state
}

/** Shows the grid in this view. */
fun androidx.compose.ui.platform.ComposeView.setLibraryGrid(state: LibraryGridState, listener: LibraryGridListener) {
	setContent {
		JellyfinTheme {
			LibraryGrid(state = state, listener = listener)
		}
	}
}
