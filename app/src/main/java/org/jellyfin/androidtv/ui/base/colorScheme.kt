package org.jellyfin.androidtv.ui.base

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import org.jellyfin.design.Tokens

/**
 * Which set of colors the screens drawn with Compose use. It follows the theme that was picked in the settings; as it is
 * state, what is on screen follows a change of it.
 */
object ActiveColors {
	/** True for the Nebula theme, false for the Jellyfin colors. */
	var nebula by mutableStateOf(true)

	internal val values: ColorSchemeValues
		get() = if (nebula) nebulaColors else jellyfinColors
}

private val jellyfinColors = ColorSchemeValues(
	background = Tokens.Color.colorGrey975,
	onBackground = Tokens.Color.colorBluegrey25,
	button = Color(0xB3747474),
	onButton = Color(0xFFDDDDDD),
	buttonFocused = Color(0xE6CCCCCC),
	buttonFocusedOutline = Color.Transparent,
	focusRing = Color(0xE6CCCCCC),
	onButtonFocused = Color(0xFF444444),
	buttonDisabled = Color(0x33747474),
	onButtonDisabled = Color(0xFF686868),
	buttonActive = Color(0x4DCCCCCC),
	onButtonActive = Color(0xFFDDDDDD),
	input = Color(0xB3747474),
	onInput = Color(0xE6CCCCCC),
	inputFocused = Color(0xE6CCCCCC),
	onInputFocused = Color(0xFFDDDDDD),
	rangeControlBackground = Tokens.Color.colorBluegrey700,
	rangeControlFill = Tokens.Color.colorCyan500,
	rangeControlKnob = Tokens.Color.colorBluegrey100,
	seekbarBuffer = Tokens.Color.colorBluegrey300,
	recording = Tokens.Color.colorRed300,
	onRecording = Tokens.Color.colorRed25,
	badge = Tokens.Color.colorCyan500,
	onBadge = Tokens.Color.colorBluegrey100,
	listHeader = Tokens.Color.colorGrey50,
	listOverline = Tokens.Color.colorGrey500,
	listHeadline = Tokens.Color.colorGrey25,
	listCaption = Tokens.Color.colorGrey200,
	listButton = Color.Transparent,
	listButtonFocused = Tokens.Color.colorBluegrey800,
	surface = Tokens.Color.colorBluegrey900,
	scrim = Tokens.Color.colorBlack.copy(alpha = 0.67f),
)

// The colors of the Nebula theme of the web client: near black with a pastel periwinkle lavender accent
private val nebulaViolet = Color(0xFFB4A5F8)
private val nebulaOnAccent = Color(0xFF110E1A)
private val nebulaText = Color(0xFFECECF1)
private val nebulaMuted = Color(0xFF8B8B96)

private val nebulaColors = ColorSchemeValues(
	background = Color(0xFF0B0B0D),
	onBackground = nebulaText,
	button = Color(0xCC141418),
	onButton = nebulaText,
	buttonFocused = Color(0xF2252236),
	buttonFocusedOutline = nebulaViolet,
	focusRing = nebulaViolet,
	onButtonFocused = Color.White,
	buttonDisabled = Color(0x331C1C22),
	onButtonDisabled = Color(0xFF55555F),
	buttonActive = nebulaViolet.copy(alpha = 0.3f),
	onButtonActive = nebulaText,
	input = Color(0xCC1C1C22),
	onInput = nebulaText,
	inputFocused = Color(0xFFDDD6FE),
	onInputFocused = Color(0xFF1C1C22),
	rangeControlBackground = Color(0xFF2A2A33),
	rangeControlFill = nebulaViolet,
	rangeControlKnob = Color.White,
	seekbarBuffer = Color(0xFF3A3A46),
	recording = Tokens.Color.colorRed300,
	onRecording = Tokens.Color.colorRed25,
	badge = nebulaViolet,
	onBadge = nebulaOnAccent,
	listHeader = nebulaText,
	listOverline = nebulaMuted,
	listHeadline = nebulaText,
	listCaption = nebulaMuted,
	listButton = Color.Transparent,
	listButtonFocused = nebulaViolet.copy(alpha = 0.28f),
	surface = Color(0xFF141418),
	scrim = Color.Black.copy(alpha = 0.67f),
)

private val activeScheme = ColorScheme { ActiveColors.values }

fun colorScheme(): ColorScheme = activeScheme

/** The colors of the screen, those of the theme in use; see [ActiveColors]. */
@Stable
class ColorScheme internal constructor(private val values: () -> ColorSchemeValues) {
	/** The same colors, with another color for buttons. */
	fun copy(button: Color = this.button): ColorScheme {
		val parent = values
		return ColorScheme { parent().copy(button = button) }
	}

	val background: Color get() = values().background
	val onBackground: Color get() = values().onBackground

	val button: Color get() = values().button
	val onButton: Color get() = values().onButton
	val buttonFocused: Color get() = values().buttonFocused
	val buttonFocusedOutline: Color get() = values().buttonFocusedOutline

	/** The ring around cards, pictures and text fields that have the focus. */
	val focusRing: Color get() = values().focusRing
	val onButtonFocused: Color get() = values().onButtonFocused
	val buttonDisabled: Color get() = values().buttonDisabled
	val onButtonDisabled: Color get() = values().onButtonDisabled
	val buttonActive: Color get() = values().buttonActive
	val onButtonActive: Color get() = values().onButtonActive

	val input: Color get() = values().input
	val onInput: Color get() = values().onInput
	val inputFocused: Color get() = values().inputFocused
	val onInputFocused: Color get() = values().onInputFocused

	val rangeControlBackground: Color get() = values().rangeControlBackground
	val rangeControlFill: Color get() = values().rangeControlFill
	val rangeControlKnob: Color get() = values().rangeControlKnob
	val seekbarBuffer: Color get() = values().seekbarBuffer

	val recording: Color get() = values().recording
	val onRecording: Color get() = values().onRecording

	val badge: Color get() = values().badge
	val onBadge: Color get() = values().onBadge

	val listHeader: Color get() = values().listHeader
	val listOverline: Color get() = values().listOverline
	val listHeadline: Color get() = values().listHeadline
	val listCaption: Color get() = values().listCaption
	val listButton: Color get() = values().listButton
	val listButtonFocused: Color get() = values().listButtonFocused

	val surface: Color get() = values().surface
	val scrim: Color get() = values().scrim
}

internal data class ColorSchemeValues(
	val background: Color,
	val onBackground: Color,

	val button: Color,
	val onButton: Color,
	val buttonFocused: Color,
	val buttonFocusedOutline: Color,
	val focusRing: Color,
	val onButtonFocused: Color,
	val buttonDisabled: Color,
	val onButtonDisabled: Color,
	val buttonActive: Color,
	val onButtonActive: Color,

	val input: Color,
	val onInput: Color,
	val inputFocused: Color,
	val onInputFocused: Color,

	val rangeControlBackground: Color,
	val rangeControlFill: Color,
	val rangeControlKnob: Color,
	val seekbarBuffer: Color,

	val recording: Color,
	val onRecording: Color,

	val badge: Color,
	val onBadge: Color,

	val listHeader: Color,
	val listOverline: Color,
	val listHeadline: Color,
	val listCaption: Color,
	val listButton: Color,
	val listButtonFocused: Color,

	val surface: Color,
	val scrim: Color,
)

val LocalColorScheme = staticCompositionLocalOf { colorScheme() }
