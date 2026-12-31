package org.jellyfin.androidtv.ui.cinema

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.colorScheme

private val darkPalette = CinemaPalette(false)
private val lightPalette by lazy { CinemaPalette(true) }

// Fragments and dialogs have separate compositions, but share one live selection.
var CinemaColors by mutableStateOf(darkPalette)
	private set

internal fun setCinemaLightTheme(light: Boolean) {
	CinemaColors = if (light) lightPalette else darkPalette
}

@Immutable
class CinemaPalette internal constructor(val isLight: Boolean) {
	val PageBase = if (isLight) Color(0xFFF6F2FC) else Color(0xFF080C12)
	val Border = if (isLight) Color(0x337F6CD0) else Color(0x24E5F0FF)
	val BorderStrong = if (isLight) Color(0x597F6CD0) else Color(0x38E5F0FF)
	val Text = if (isLight) Color(0xFF2B2540) else Color(0xFFF6F8FC)
	val TextSoft = if (isLight) Color(0xFF4A4363) else Color(0xFFD2DDEA)
	val Muted = if (isLight) Color(0xFF696180) else Color(0xFFB6C0CD)
	val Accent = if (isLight) Color(0xFFB9AEEC) else Color(0xFFCDD0FF)
	val AccentText = if (isLight) Color(0xFF231C47) else Color(0xFF142232)
	val AccentFocused = if (isLight) Color(0xFF6A55C2) else Color.White
	val AccentFocusedText = if (isLight) Color.White else Color(0xFF0B1420)
	val Danger = if (isLight) Color(0xFF982942) else Color(0xFFFFB4AB)
	val Surface = if (isLight) Color(0xFFFFFCFE) else Color(0xFF1B2532)
	val Rail = if (isLight) Surface else Color(0xFF1A222E)
	val NavActive = if (isLight) Color(0x59C9BDF0) else Color(0x35B6ACFF)
	val NavActiveText = if (isLight) Color(0xFF3B2F63) else Color(0xFFF0F7FF)
	val Button = if (isLight) Color(0xE6FFFFFF) else Color(0xE0323D4C)
	val ButtonFocused = if (isLight) Color(0xFFE6DFF8) else Color(0xE048586E)
	val CardPlaceholder = if (isLight) Color(0xFFEDE7F7) else Color(0xFF24303E)
	val Input = if (isLight) Surface else Color(0xFF202A38)
	val Focus = if (isLight) Color(0xFF725BC8) else Color(0xFFD4E8FF)
	val FocusRing = if (isLight) Color(0x667F6CD0) else Color(0x40A9CFFF)
	val Tag = if (isLight) Color(0xF2FFF4EA) else Color(0xB81A232F)
	val TagBorder = if (isLight) Color(0x66F29A5E) else Color(0x38E4EFFF)
	val Star = if (isLight) Color(0xFFC77818) else Color(0xFFF5B82E)
	val PageBackground = if (isLight) {
		Brush.linearGradient(listOf(Color(0xFFFCEEF3), Color(0xFFF1EDFB), Color(0xFFFFF5DD)))
	} else {
		Brush.verticalGradient(0f to Color(0xFF243142), 0.55f to Color(0xFF111821), 1f to PageBase)
	}
	val ShellBackground = if (isLight) {
		Brush.verticalGradient(listOf(Color(0xEBFFFCFE), Color(0xF2F4F0FC)))
	} else {
		Brush.verticalGradient(listOf(Color(0xEB28313E), Color(0xF50E131B)))
	}

	// Artwork always has a dark scrim, even on light pages.
	val HeroBackground = Color(0xFF172330)
	val OnMedia = Color(0xFFF6F8FC)
	val OnMediaSoft = Color(0xFFD2DDEA)
	val OnMediaMuted = Color(0xFFB6C0CD)
	val Apricot = Color(0xFFFFD98A)
	val HeroScrimHorizontal = Brush.horizontalGradient(
		0f to Color(0xD9040A12),
		0.6f to Color(0x52040A12),
		1f to Color(0x14040A12),
	)
	val HeroScrimVertical = Brush.verticalGradient(
		0f to Color.Transparent,
		0.2f to Color.Transparent,
		1f to Color(0xE00B0B13),
	)
	val WideCardScrim = Brush.verticalGradient(
		listOf(Color.Transparent, Color(0xE6030910)),
	)
	val ShimmerColors = if (isLight) listOf(CardPlaceholder, Surface, CardPlaceholder)
	else listOf(Color(0xFF1C2735), Color(0xFF2B394A), Color(0xFF1C2735))
	val SectionTitle = if (isLight) Color(0xFF3B2F63) else Text
	val TitleBrush = Brush.horizontalGradient(
		if (isLight) listOf(AccentFocused, Color(0xFFA14E87), Color(0xFFAE5424))
		else listOf(Accent, Color(0xFFF0C6ED), Color(0xFFFFC9A3))
	)
	val Progress = Brush.horizontalGradient(listOf(if (isLight) Focus else Accent, Color(0xFFF29A5E)))
	internal val scheme = colorScheme()
}

/**
 * Geometry tokens (spec §1.2). CSS pixel values are carried over 1:1 but typography and
 * focus targets are scaled for a 10-foot viewing distance.
 */
@Immutable
object CinemaDimens {
	val CardRadius = 14.dp
	val HeroRadius = 26.dp
	val ShellRadius = 30.dp
	val PosterRadius = 18.dp
	val PanelRadius = 26.dp
	val InputRadius = 18.dp

	val CardShape = RoundedCornerShape(CardRadius)
	val HeroShape = RoundedCornerShape(HeroRadius)
	val ShellShape = RoundedCornerShape(ShellRadius)
	val PanelShape = RoundedCornerShape(PanelRadius)
	val PillShape = RoundedCornerShape(percent = 50)

	val RailWidth = 64.dp
	val RailWidthExpanded = 240.dp
	val ButtonHeight = 48.dp
	val ButtonIcon = 21.dp
	val ButtonGap = 9.dp
	val ButtonPadding = 22.dp
	val RailItemSize = ButtonHeight
	val RailIconSize = ButtonIcon
	val RailGap = 16.dp

	val RowGap = 20.dp
	val PosterCardWidth = 240.dp

	/**
	 * Grid geometry measured from the reference screenshots: seven poster columns fill the
	 * shell with a 12 dp gutter between them, so a card is ~108 dp wide on a 960 dp screen.
	 */
	const val GridColumns = 7
	val GridCardWidth = 108.dp
	/** Genre and recommendation rails use slightly larger cards than the dense grid. */
	val RowCardWidth = 150.dp

	/** Horizontal padding between the shell edge and its content. */
	val PageGutter = 32.dp

	/** Vertical rhythm between the header, hero, rails and the grid. */
	val SectionGap = 32.dp
	const val PosterAspect = 2f / 3f
	const val WideAspect = 16f / 10f
	const val HeroAspect = 2.35f
	val HeroMinHeight = 450.dp

	val GridMinCellWidth = 155.dp
	val GridVerticalGap = 28.dp
	val GridHorizontalGap = 20.dp

	/** Overscan safe padding for TV. */
	val Overscan = 48.dp

	val TabHeight = ButtonHeight
	val TabRowPadding = 7.dp
	val ProgressHeight = 3.dp
	val PlayBadgeSize = 36.dp

	// Typography — web rem values scaled ~1.3x for 10-foot viewing (spec §1.2 note).
	val HeroTitleSize = 56.sp
	val PageTitleSize = 38.sp
	val SectionTitleSize = 26.sp
	val CardTitleSize = 19.sp
	val CardSubtitleSize = 17.sp
	val TabTextSize = 18.sp
	val ButtonTextSize = 18.sp
	val BodySize = 18.sp
	val EyebrowSize = 14.sp
	val TagTextSize = 15.sp
	val MetaSize = 15.sp
}
