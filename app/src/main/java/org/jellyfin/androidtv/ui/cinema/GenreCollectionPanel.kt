package org.jellyfin.androidtv.ui.cinema

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject

private const val COLLECTION_MS = 220
private val desaturated = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

@Composable
internal fun CollectionStack(
	stack: GenreCard,
	posterUrl: (BaseItemDto) -> String?,
	expanded: Boolean,
	modifier: Modifier,
	toggle: () -> Unit,
) {
	val source = remember { MutableInteractionSource() }
	val focused by source.collectIsFocusedAsState()
	val hovered by source.collectIsHoveredAsState()
	val fan = animateFloatAsState(
		if (focused || hovered) 1f else 0f,
		tween(if (rememberReducedMotion()) 0 else COLLECTION_MS),
		label = "collectionFan",
	)
	val status = stringResource(if (expanded) R.string.genre_collection_expanded else R.string.genre_collection_collapsed)
	val action = stringResource(if (expanded) R.string.genre_collection_close else R.string.genre_collection_expand)
	val years = remember(stack) { stack.years }
	val front = if (stack.posterTag != null) posterUrl(remember(stack) { stack.boxSet() }) else null
	val covers = remember(stack) { stack.parts.take(3).map { it.asItem() } }
	Column(
		modifier.semantics {
			stateDescription = status
			if (expanded) collapse { toggle(); true } else expand { toggle(); true }
		}
			.clickable(source, indication = null, role = Role.Button, onClickLabel = action, onClick = toggle),
		verticalArrangement = Arrangement.spacedBy(3.dp),
	) {
		Box(Modifier.fillMaxWidth().aspectRatio(CinemaDimens.PosterAspect)) {
			val offset = if (front == null) 0 else 1
			for (layer in minOf(2, covers.lastIndex + offset) downTo 1) {
				val cover = posterUrl(covers[layer - offset])
				Box(
					Modifier.fillMaxSize().graphicsLayer {
						transformOrigin = TransformOrigin(0f, 1f)
						translationX = layer * (3f + 1f * fan.value) * density
						translationY = -translationX
						rotationZ = layer * (2f + 1.5f * fan.value)
					}.clip(CinemaDimens.CardShape).background(CinemaColors.BorderStrong),
				) {
					if (cover != null) CinemaAsyncImage(cover, null, Modifier.fillMaxSize())
					Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (layer == 1) .28f else .5f)))
				}
			}
			Box(
				Modifier.fillMaxSize().cinemaFocusRing(focused, CinemaDimens.CardRadius)
					.shadow(if (LocalCinemaPerformanceMode.current) 0.dp else 6.dp, CinemaDimens.CardShape)
					.clip(CinemaDimens.CardShape).background(CinemaColors.CardPlaceholder)
					.then(if (expanded) Modifier.border(3.dp, CinemaColors.Accent, CinemaDimens.CardShape) else Modifier),
			) {
				val cover = front ?: posterUrl(covers.first())
				if (cover != null) CinemaAsyncImage(cover, null, Modifier.fillMaxSize())
			}
		}
		Text(stack.title, color = CinemaColors.Text, fontSize = 13.sp,
			fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
		Text(listOfNotNull(stringResource(R.string.genre_collection), years).joinToString(" · "),
			color = CinemaColors.Muted, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
internal fun CollectionPanel(
	stack: GenreCard,
	category: GenreCategory,
	open: (BaseItemDto) -> Unit,
	rail: FocusRequester,
	focusFirst: Boolean,
	onFocused: () -> Unit,
) {
	val reduced = rememberReducedMotion()
	val reveal = remember { Animatable(if (reduced) 1f else 0f) }
	val first = remember { FocusRequester() }
	val inCategory = remember(category) { category.titles.mapTo(hashSetOf()) { it.id } }
	val count = if (stack.parts.first().type == BaseItemKind.SERIES) genreCount(stack.parts.size)
	else pluralStringResource(R.plurals.movies, stack.parts.size, stack.parts.size.toString())
	val years = remember(stack) { stack.years }
	LaunchedEffect(Unit) {
		if (!reduced) reveal.animateTo(1f, tween(COLLECTION_MS))
	}
	Column(
		Modifier.fillMaxWidth().semantics { paneTitle = stack.title }
			.graphicsLayer {
				alpha = reveal.value
				translationY = (alpha - 1f) * 6.dp.toPx()
			}
			.shadow(if (LocalCinemaPerformanceMode.current) 0.dp else 5.dp, CinemaDimens.PanelShape)
			.clip(CinemaDimens.PanelShape).background(CinemaColors.Surface)
			.border(1.dp, CinemaColors.Border, CinemaDimens.PanelShape)
			.padding(16.dp),
		verticalArrangement = Arrangement.spacedBy(12.dp),
	) {
		Row(
			Modifier.fillMaxWidth(),
			horizontalArrangement = Arrangement.spacedBy(10.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Text(stack.title, Modifier.weight(1f), color = CinemaColors.SectionTitle, fontWeight = FontWeight.Bold,
				fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
			Text(listOfNotNull(count, years).joinToString(" · "), color = CinemaColors.Muted, fontSize = 12.sp)
		}
		BoxWithConstraints(Modifier.fillMaxWidth()) {
			val gap = 14.dp
			val columns = ((maxWidth + gap) / (160.dp + gap)).toInt().coerceAtLeast(1)
			Column(verticalArrangement = Arrangement.spacedBy(gap)) {
				stack.parts.chunked(columns).forEachIndexed { row, parts ->
					Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
						parts.forEachIndexed { col, part ->
							val initial = row == 0 && col == 0 && focusFirst
							if (initial) CinemaInitialFocus(first)
							val focus = "genre-part-${stack.id}-${part.id}"
							CollectionPart(
								part, part.id !in inCategory,
								Modifier.weight(1f).railOnLeft(rail, col == 0).then(cinemaRestoreFocus(focus))
									.then(if (initial) Modifier.focusRequester(first).onFocusChanged { if (it.isFocused) onFocused() } else Modifier),
								rememberCinemaOpenAction(focus) { open(part.asItem()) },
							)
						}
						repeat(columns - parts.size) { Spacer(Modifier.weight(1f)) }
					}
				}
			}
		}
	}
}

@Composable
private fun CollectionPart(part: GenreTitle, otherGenre: Boolean, modifier: Modifier, open: () -> Unit) {
	val api = koinInject<ApiClient>()
	val image = remember(api, part) { part.asItem().cinemaBackdropUrl(api, 720) }
	val source = remember { MutableInteractionSource() }
	val focused by source.collectIsFocusedAsState()
	val hovered by source.collectIsHoveredAsState()
	val dim = otherGenre && !focused && !hovered
	val shape = RoundedCornerShape(12.dp)
	Box(
		modifier.aspectRatio(16f / 9f).cinemaFocusRing(focused, 12.dp)
			.alpha(if (dim) .55f else 1f).clip(shape).background(CinemaColors.CardPlaceholder)
			.clickable(source, indication = null, role = Role.Button, onClick = open),
	) {
		if (image != null) CinemaAsyncImage(image, null, Modifier.fillMaxSize(), colorFilter = if (dim) desaturated else null)
		Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .9f)))))
		if (otherGenre) Text(stringResource(R.string.genre_other),
			Modifier.padding(7.dp).background(Color.Black.copy(alpha = .7f), CinemaDimens.PillShape).padding(horizontal = 7.dp, vertical = 2.dp),
			color = CinemaColors.OnMedia, fontSize = 10.sp)
		Column(Modifier.align(Alignment.BottomStart).padding(9.dp)) {
			Text(part.cinemaTitle, color = CinemaColors.OnMedia, fontWeight = FontWeight.Bold,
				fontSize = 13.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
			part.productionYear?.let { Text(it.toString(), color = CinemaColors.OnMediaSoft, fontSize = 11.sp) }
		}
		part.startedProgress?.let { CinemaProgressBar(it, Modifier.align(Alignment.BottomStart).fillMaxWidth()) }
	}
}
