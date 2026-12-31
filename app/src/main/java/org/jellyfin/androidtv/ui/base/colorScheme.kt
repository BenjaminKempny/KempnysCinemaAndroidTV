package org.jellyfin.androidtv.ui.base

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import org.jellyfin.androidtv.ui.cinema.CinemaPalette
import org.jellyfin.design.Tokens

internal fun CinemaPalette.colorScheme(): ColorScheme = ColorScheme(
	background = PageBase,
	onBackground = Text,
	button = Button,
	onButton = Text,
	buttonFocused = AccentFocused,
	onButtonFocused = AccentFocusedText,
	buttonDisabled = Button.copy(alpha = 0.35f),
	onButtonDisabled = Text.copy(alpha = 0.4f),
	buttonActive = Accent,
	onButtonActive = AccentText,
	input = Input,
	onInput = TextSoft,
	inputFocused = ButtonFocused,
	onInputFocused = Text,
	rangeControlBackground = ButtonFocused,
	rangeControlFill = if (isLight) Focus else Accent,
	rangeControlKnob = Text,
	seekbarBuffer = Muted,
	recording = Tokens.Color.colorRed300,
	onRecording = Tokens.Color.colorRed25,
	badge = Apricot,
	onBadge = AccentText,
	listHeader = SectionTitle,
	listOverline = if (isLight) AccentFocused else Accent,
	listHeadline = Text,
	listCaption = TextSoft,
	listButton = Color.Transparent,
	listButtonFocused = ButtonFocused,
	surface = Surface,
	scrim = Tokens.Color.colorBlack.copy(alpha = 0.67f),
)

@Immutable
data class ColorScheme(
	val background: Color,
	val onBackground: Color,

	val button: Color,
	val onButton: Color,
	val buttonFocused: Color,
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

internal val LocalColorScheme = staticCompositionLocalOf<ColorScheme?> { null }
