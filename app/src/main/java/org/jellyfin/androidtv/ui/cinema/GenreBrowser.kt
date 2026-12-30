package org.jellyfin.androidtv.ui.cinema

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject

private val tileGap = 10.dp
internal val genrePadding = PaddingValues(
	start = CinemaDimens.PageGutter, end = CinemaDimens.PageGutter,
	top = CinemaDimens.PageGutter, bottom = CinemaDimens.Overscan,
)

@Composable
private fun GenreCategory.label(media: CinemaMediaType) = when (key.kind) {
	GenreKind.Decade -> stringResource(R.string.genre_decade, key.value)
	GenreKind.Short -> stringResource(if (media == CinemaMediaType.Movies) R.string.genre_short else R.string.genre_episodes)
	GenreKind.Rated -> stringResource(R.string.genre_rated)
	else -> name
}

/** Supplies bands for the home list, or renders a standalone detail page instead. */
@Composable
internal fun genreBrowser(
	state: CinemaHomeState,
	actions: CinemaHomeActions,
	posterUrl: (BaseItemDto) -> String?,
	rail: FocusRequester,
	width: Dp,
	list: LazyListState,
): (LazyListScope.() -> Unit)? {
	val index = state.genres
	val categories = index?.categories.orEmpty()
	val available = width - CinemaDimens.PageGutter * 2
	val columns = (available / 125.dp).toInt().coerceIn(4, 9)
	val bands = remember(index, columns) {
		val decades = categories.takeWhile { it.key.kind == GenreKind.Decade }.map { it.titles.size }
		bentoLayout(columns, decades, categories.size - decades.size)
	}
	var selected by rememberSaveable(state.mediaType) { mutableStateOf<String?>(null) }
	var restore by remember { mutableStateOf<String?>(null) }
	val current = categories.find { it.key.id == selected }
	if (current != null && index != null) {
		val back = { restore = selected; selected = null }
		BackHandler { back() }
		val posterColumns = (available / 96.dp).toInt().coerceIn(4, 12)
		GenreDetail(current, current.label(state.mediaType), state, actions, posterUrl, rail, posterColumns)
		return null
	}

	val requester = remember { FocusRequester() }
	LaunchedEffect(restore, bands) {
		val target = restore ?: return@LaunchedEffect
		val band = bands.indexOfFirst { row -> row.any { categories[it.index].key.id == target } }
		if (band >= 0) {
			if (list.layoutInfo.visibleItemsInfo.none { it.index == band + 1 }) list.scrollToItem(band + 1)
		} else restore = null
	}
	return {
		items(bands.size) { band ->
			val cells = bands[band]
			BentoBand(cells, columns) {
				for (cell in cells) {
					val category = categories[cell.index]
					val id = category.key.id
					key(id) {
						if (restore == id) CinemaInitialFocus(requester, id)
						val api = koinInject<ApiClient>()
						val image = remember(category.backdrop, cell.width, api) {
							category.backdrop?.let { art ->
								art.item.asItem().itemBackdropImages[art.index].getUrl(api, maxWidth = 480 * cell.width)
							}
						}
						GenreTile(
							title = category.label(state.mediaType),
							subtitle = genreCount(category.titles.size),
							image = image,
							large = cell.height == 2 && cell.width >= 2,
							modifier = Modifier.railOnLeft(rail, cell.x == 0)
								.then(if (restore == id) Modifier.focusRequester(requester).onFocusChanged {
									if (it.isFocused) restore = null
								} else Modifier),
							onClick = { selected = id },
						)
					}
				}
			}
		}
		if (state.loading && categories.isEmpty()) item { CinemaSkeletonRow() }
		else if (!state.loading && (state.genreError || categories.isEmpty())) item {
			GenreRetry(state.genreError, actions.onRetryGenres)
		}
	}
}

@Composable
private fun BentoBand(cells: List<BentoCell>, columns: Int, content: @Composable () -> Unit) {
	Layout(content, Modifier.fillMaxWidth()) { children, constraints ->
		val gap = tileGap.roundToPx()
		val pitch = constraints.maxWidth + gap
		fun x(column: Int) = pitch * column / columns
		fun width(cell: BentoCell) = x(cell.x + cell.width) - x(cell.x) - gap
		// Grow both rows together for long translated labels instead of clipping them.
		val height = maxOf(86.dp.roundToPx(), x(1) * 9 / 16, cells.indices.maxOf { i ->
			val cell = cells[i]
			(children[i].minIntrinsicHeight(width(cell)) + cell.height - 1) / cell.height
		})
		val tiles = children.mapIndexed { i, child ->
			val cell = cells[i]
			child.measure(Constraints.fixed(width(cell), (height + gap) * cell.height - gap))
		}
		val rows = cells.maxOf { it.y + it.height }
		layout(constraints.maxWidth, (height + gap) * rows - gap) {
			tiles.forEachIndexed { i, tile -> tile.placeRelative(x(cells[i].x), (height + gap) * cells[i].y) }
		}
	}
}

@Composable
internal fun genreCount(count: Int) = pluralStringResource(R.plurals.genre_count, count, count)

@Composable
internal fun GenreRetry(error: Boolean, retry: () -> Unit) {
	Column(verticalArrangement = Arrangement.spacedBy(tileGap)) {
		Text(stringResource(if (error) R.string.genre_error else R.string.genre_empty), color = CinemaColors.Text)
		CinemaButton(stringResource(R.string.genre_retry), retry)
	}
}

@Composable
internal fun GenreTile(
	title: String,
	subtitle: String,
	image: String?,
	modifier: Modifier = Modifier,
	large: Boolean = false,
	progress: Float? = null,
	onClick: () -> Unit,
) {
	var focused by remember { mutableStateOf(false) }
	Box(
		modifier.onFocusChanged { focused = it.isFocused }
			.cinemaFocusGlow(focused).cinemaFocusable(focused)
			.shadow(if (LocalCinemaPerformanceMode.current) 0.dp else 3.dp, CinemaDimens.CardShape)
			.clip(CinemaDimens.CardShape).background(CinemaColors.CardPlaceholder).clickable(onClick = onClick),
		contentAlignment = Alignment.BottomStart,
	) {
		if (image != null) CinemaAsyncImage(image, null, Modifier.matchParentSize())
		Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .9f)))))
		Column(Modifier.padding(8.dp)) {
			Text(
				title, color = CinemaColors.OnMedia, fontWeight = FontWeight.Bold,
				fontSize = if (large) 18.sp else 14.sp, lineHeight = if (large) 21.sp else 16.sp,
				maxLines = 2, overflow = TextOverflow.Ellipsis,
			)
			if (subtitle.isNotEmpty()) Text(subtitle, color = CinemaColors.OnMediaSoft, fontSize = 12.sp, lineHeight = 14.sp)
		}
		if (progress != null) CinemaProgressBar(progress, Modifier.fillMaxWidth())
	}
}
