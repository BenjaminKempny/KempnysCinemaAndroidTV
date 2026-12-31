package org.jellyfin.androidtv.ui.cinema

import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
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
	GenreKind.Long -> stringResource(if (media == CinemaMediaType.Movies) R.string.genre_long else R.string.genre_long_episodes)
	GenreKind.Rated -> stringResource(R.string.genre_rated)
	GenreKind.Added -> stringResource(R.string.genre_added)
	else -> name
}

private class GenreZoom(
	val bounds: RectF,
	val image: String?,
	val opening: Boolean,
	val sourceSection: GenreSection?,
	val sourceCategory: String?,
) {
	var showingSource by mutableStateOf(true)
	val movement = Animatable(if (opening) 0f else 1f)
	val fade = Animatable(if (opening) 0f else 1f)
}

@Composable
internal fun GenreBrowser(
	state: CinemaHomeState,
	actions: CinemaHomeActions,
	posterUrl: (BaseItemDto) -> String?,
	rail: FocusRequester,
) = key(state.mediaType) {
	val index = state.genres
	val sections = index?.sections.orEmpty()
	var section by rememberSaveable { mutableStateOf<GenreSection?>(null) }
	var selected by rememberSaveable { mutableStateOf<String?>(null) }
	var zoom by remember { mutableStateOf<GenreZoom?>(null) }
	val animation = zoom
	// Commit the destination immediately. Only the outgoing frame is transient.
	val source = animation?.takeIf { it.showingSource }
	val active = (if (source != null) source.sourceSection else section)?.takeIf { it in sections }
	val categoryId = if (source != null) source.sourceCategory else selected
	val categories = sections[active].orEmpty()
	val current = categories.find { it.key.id == categoryId }
	val roots = remember(index) { sections.keys.toList() }
	val rootList = rememberLazyListState()
	val subList = rememberLazyListState()
	val list = if (active == null) rootList else subList
	var rootBounds by rememberSaveable { mutableStateOf<RectF?>(null) }
	var subBounds by rememberSaveable { mutableStateOf<RectF?>(null) }
	var rootImage by rememberSaveable { mutableStateOf<String?>(null) }
	var subImage by rememberSaveable { mutableStateOf<String?>(null) }
	var origin by remember { mutableStateOf(Offset.Zero) }
	var restore by rememberSaveable { mutableStateOf<String?>(null) }
	val reduced = rememberReducedMotion()
	fun transition(bounds: RectF?, image: String?, opening: Boolean, navigate: () -> Unit) {
		if (zoom != null) return
		if (!reduced && bounds != null && !bounds.isEmpty) zoom = GenreZoom(bounds, image, opening, active, categoryId)
		navigate()
	}
	BackHandler(active != null || zoom != null) {
		if (current != null) transition(subBounds, subImage, false) {
			restore = current.key.id
			selected = null
		} else if (active != null) transition(rootBounds, rootImage, false) {
			restore = active.name
			section = null
		}
	}
	LaunchedEffect(animation) {
		if (animation == null) return@LaunchedEffect
		val move = tween<Float>(380, easing = CinemaMotion.EaseOutQuint)
		val fade = tween<Float>(300, easing = LinearEasing)
		if (animation.opening) {
			animation.movement.animateTo(1f, move)
			animation.showingSource = false
			animation.fade.animateTo(1f, fade)
		} else {
			animation.fade.animateTo(0f, fade)
			animation.showingSource = false
			animation.movement.animateTo(0f, move)
		}
		zoom = null
	}
	BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().onGloballyPositioned { origin = it.positionInRoot() }
		.onPreviewKeyEvent { animation != null && it.key != Key.Back }) {
		val available = maxWidth - CinemaDimens.PageGutter * 2
		val viewportHeight = constraints.maxHeight
		Box(Modifier.matchParentSize().graphicsLayer {
			alpha = if (animation == null) 1f else maxOf(1f - animation.movement.value, animation.fade.value)
		}) {
			if (current != null) {
				GenreDetail(current, current.label(state.mediaType), state, actions, posterUrl, rail, (available / 96.dp).toInt().coerceIn(4, 12))
			} else key(active) {
				GenreGrid(state, active, roots, categories, list, rail, available, viewportHeight, origin, if (source == null) restore else null,
					onRestored = { restore = null }, retry = actions.onRetryGenres,
				) { position, bounds, image ->
					transition(bounds, image, true) {
						if (active == null) {
							val root = roots[position]
							rootBounds = bounds
							rootImage = image
							subList.requestScrollToItem(0)
							section = root
							selected = null
							restore = sections.getValue(root).first().key.id
						} else {
							subBounds = bounds
							subImage = image
							selected = categories[position].key.id
						}
					}
				}
			}
		}
		if (animation != null) {
			Box(Modifier.matchParentSize().graphicsLayer {
				val start = animation.bounds
				val remaining = 1f - animation.movement.value
				transformOrigin = TransformOrigin(0f, 0f)
				translationX = start.left * remaining
				translationY = start.top * remaining
				scaleX = 1f + (start.width() / size.width - 1f) * remaining
				scaleY = 1f + (start.height() / size.height - 1f) * remaining
				alpha = (.55f + .45f * remaining) * (1f - animation.fade.value)
			}.clip(CinemaDimens.CardShape).background(CinemaColors.CardPlaceholder)) {
				if (animation.image != null) CinemaAsyncImage(animation.image, null, Modifier.matchParentSize().graphicsLayer {
					// Compensate for the tile changing aspect ratio without stretching the artwork.
					val remaining = 1f - animation.movement.value
					val x = 1f + (animation.bounds.width() / size.width - 1f) * remaining
					val y = 1f + (animation.bounds.height() / size.height - 1f) * remaining
					scaleX = maxOf(x, y) / x
					scaleY = maxOf(x, y) / y
				}, crossfade = false)
			}
		}
	}
}

@Composable
private fun GenreGrid(
	state: CinemaHomeState,
	active: GenreSection?,
	roots: List<GenreSection>,
	categories: List<GenreCategory>,
	list: LazyListState,
	rail: FocusRequester,
	available: Dp,
	viewportHeight: Int,
	origin: Offset,
	restore: String?,
	onRestored: () -> Unit,
	retry: () -> Unit,
	open: (Int, RectF, String?) -> Unit,
) {
	val index = state.genres
	val columns = if (active == null) 4 else (available / 125.dp).toInt().coerceIn(4, 9)
	val bands = remember(index, columns, active) {
		when (active) {
			null -> bentoLayout(columns, emptyList(), roots.size)
			GenreSection.Decades -> bentoLayout(columns, categories.map { it.titles.size }, 0)
			else -> bentoLayout(columns, emptyList(), categories.size)
		}
	}
	val requester = remember { FocusRequester() }
	val api = koinInject<ApiClient>()
	var titleHeight by remember { mutableIntStateOf(0) }
	val rows = remember(bands) { bands.sumOf { band -> band.maxOf { it.y + it.height } } }
	val minimumRowHeight = with(LocalDensity.current) {
		val availableHeight = viewportHeight - genrePadding.calculateTopPadding().roundToPx() -
			genrePadding.calculateBottomPadding().roundToPx() - titleHeight
		if (rows == 0 || titleHeight == 0) 0 else availableHeight / rows - tileGap.roundToPx()
	}
	CinemaLazyColumn(
		state = list, modifier = Modifier.fillMaxSize(), centerFocus = false,
		contentPadding = genrePadding, verticalArrangement = Arrangement.spacedBy(tileGap),
	) {
		item {
			CinemaPageTitle(
				text = stringResource(active?.labelId ?: R.string.cinema_tab_genres),
				modifier = Modifier.onSizeChanged { titleHeight = it.height },
			)
		}
		items(bands.size) { band ->
			val cells = bands[band]
			BentoBand(cells, columns, minimumRowHeight) {
				for (cell in cells) {
					val root = if (active == null) roots[cell.index] else null
					val category = categories.getOrNull(cell.index)
					val id = root?.name ?: requireNotNull(category).key.id
					key(id) {
						if (restore == id) CinemaInitialFocus(requester, id)
						val art = if (root != null) index?.covers?.get(root) else category?.backdrop
						val image = remember(art, cell.width, api) {
							art?.let { it.item.asItem().itemBackdropImages[it.index].getUrl(api, maxWidth = 480 * cell.width) }
						}
						val bounds = remember { RectF() }
						val count = if (root != null) requireNotNull(index).sections.getValue(root).size else requireNotNull(category).titles.size
						GenreTile(
							title = if (root != null) stringResource(root.labelId) else requireNotNull(category).label(state.mediaType),
							subtitle = if (root != null) pluralStringResource(R.plurals.genre_subcategories, count, count) else genreCount(count),
							image = image,
							large = root != null || cell.height == 2 && cell.width >= 2,
							modifier = Modifier.railOnLeft(rail, cell.x == 0).onGloballyPositioned {
								val pos = it.positionInRoot() - origin
								bounds.set(pos.x, pos.y, pos.x + it.size.width, pos.y + it.size.height)
							}.then(if (restore == id) Modifier.focusRequester(requester).onFocusChanged {
								if (it.isFocused) onRestored()
							} else Modifier),
							onClick = { open(cell.index, RectF(bounds), image) },
						)
					}
				}
			}
		}
		if (state.loading && bands.isEmpty()) item { CinemaSkeletonRow() }
		else if (!state.loading && (state.genreError || bands.isEmpty())) item { GenreRetry(state.genreError, retry) }
	}
}

@Composable
private fun BentoBand(cells: List<BentoCell>, columns: Int, minimumRowHeight: Int, content: @Composable () -> Unit) {
	Layout(content, Modifier.fillMaxWidth()) { children, constraints ->
		val gap = tileGap.roundToPx()
		val pitch = constraints.maxWidth + gap
		fun x(column: Int) = pitch * column / columns
		fun width(cell: BentoCell) = x(cell.x + cell.width) - x(cell.x) - gap
		// Grow both rows together for long translated labels instead of clipping them.
		val height = maxOf(minimumRowHeight, 86.dp.roundToPx(), x(1) * 9 / 16, cells.indices.maxOf { i ->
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
			.cinemaFocusGlow(focused).cinemaFocusRing(focused)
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
