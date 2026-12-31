package org.jellyfin.androidtv.ui.base.button

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.ProvideTextStyle
import org.jellyfin.androidtv.ui.cinema.CinemaColors
import org.jellyfin.androidtv.ui.cinema.CinemaDimens
import org.jellyfin.androidtv.ui.cinema.CinemaMotion
import org.jellyfin.androidtv.ui.cinema.cinemaFocusRing
import org.jellyfin.androidtv.ui.cinema.rememberReducedMotion

@Composable
fun ButtonBase(
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	onLongClick: (() -> Unit)? = null,
	enabled: Boolean = true,
	shape: Shape = ButtonDefaults.Shape,
	colors: ButtonColors = ButtonDefaults.colors(),
	interactionSource: MutableInteractionSource? = null,
	content: @Composable BoxScope.() -> Unit
) {
	@Suppress("NAME_SHADOWING")
	val interactionSource = interactionSource ?: remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val hovered by interactionSource.collectIsHoveredAsState()
	val pressed by interactionSource.collectIsPressedAsState()

	val highlighted = enabled && (focused || hovered || pressed)
	val reducedMotion = rememberReducedMotion()
	val background by animateColorAsState(
		when {
			!enabled -> colors.disabledContainerColor
			highlighted -> colors.focusedContainerColor
			else -> colors.containerColor
		},
		animationSpec = if (reducedMotion) snap() else CinemaMotion.buttonFocus(),
		label = "buttonBackground",
	)
	val foreground by animateColorAsState(
		when {
			!enabled -> colors.disabledContentColor
			highlighted -> colors.focusedContentColor
			else -> colors.contentColor
		},
		animationSpec = if (reducedMotion) snap() else CinemaMotion.buttonFocus(),
		label = "buttonContent",
	)
	val scale by animateFloatAsState(
		when {
			enabled && pressed -> CinemaMotion.ButtonPressScale
			highlighted -> CinemaMotion.ButtonFocusScale
			else -> 1f
		},
		animationSpec = if (reducedMotion) snap() else CinemaMotion.buttonFocus(),
		label = "buttonScale",
	)

	ProvideTextStyle(JellyfinTheme.typography.default.copy(
		fontSize = CinemaDimens.ButtonTextSize, fontWeight = FontWeight.SemiBold, color = foreground,
	)) {
		Box(
			modifier = modifier
				.graphicsLayer { scaleX = scale; scaleY = scale }
				.cinemaFocusRing(enabled && focused, if (shape == ButtonDefaults.Shape) CinemaDimens.ButtonHeight / 2 else CinemaDimens.CardRadius)
				.clip(shape)
				.background(background)
				.border(1.dp, CinemaColors.Border, shape)
				.combinedClickable(
					interactionSource = interactionSource,
					indication = null,
					enabled = enabled,
					role = Role.Button,
					onClick = onClick,
					onLongClick = onLongClick,
				),
			content = content,
		)
	}
}
