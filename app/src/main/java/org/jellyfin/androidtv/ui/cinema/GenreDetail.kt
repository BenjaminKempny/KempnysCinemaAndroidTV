package org.jellyfin.androidtv.ui.cinema

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject
import java.util.UUID

private const val GRID_START = 2 // Category header and highlights.

@Composable
internal fun GenreDetail(
	category: GenreCategory,
	title: String,
	state: CinemaHomeState,
	actions: CinemaHomeActions,
	posterUrl: (BaseItemDto) -> String?,
	rail: FocusRequester,
	columns: Int,
) {
	val index = state.genres
	val cards by produceState(index?.cachedCards(category), index, state.loading, state.genreError) {
		value = if (index == null || state.loading || state.genreError) null
		else withContext(Dispatchers.Default) { index.cardsFor(category) }
	}
	val grid = cards
	val list = rememberCinemaLazyListState("category-${state.mediaType}-${category.key.id}")
	val first = remember { FocusRequester() }
	val memory = LocalCinemaFocusMemory.current
	var expanded by rememberSaveable(category.key.id) { mutableStateOf<UUID?>(null) }
	var pending by remember { mutableStateOf<UUID?>(null) }
	var panelReady by remember { mutableStateOf(false) }
	val reduced = rememberReducedMotion()
	val stackIndex = remember(grid, expanded) {
		if (expanded == null || grid == null) -1 else grid.indexOfFirst { it.id == expanded && it.isStack }
	}
	val panelRow = if (stackIndex < 0) -1 else stackIndex / columns + 1
	val close = {
		panelReady = false
		pending = expanded
		expanded = null
	}
	BackHandler(enabled = panelRow >= 0, onBack = close)
	LaunchedEffect(pending, expanded, grid, columns) {
		val id = pending ?: return@LaunchedEffect
		val position = grid?.indexOfFirst { it.id == id } ?: return@LaunchedEffect
		if (position < 0) return@LaunchedEffect
		val row = GRID_START + position / columns
		if (expanded == null) {
			if (list.layoutInfo.visibleItemsInfo.none { it.index == row }) list.scrollToItem(row)
		} else {
			if (reduced) list.scrollToItem(row + 1) else list.animateScrollToItem(row + 1)
			panelReady = true
		}
	}
	val focusTop = remember { memory?.isRestoring != true && expanded == null }
	if (focusTop && grid != null) {
		LaunchedEffect(list) { list.scrollToItem(0) }
		CinemaInitialFocus(first)
	}
	CinemaLazyColumn(
		state = list,
		modifier = Modifier.fillMaxSize().onPreviewKeyEvent {
			if (panelRow < 0 || it.key != Key.Escape) return@onPreviewKeyEvent false
			if (it.type == KeyEventType.KeyUp) close()
			true
		},
		contentPadding = genrePadding,
		verticalArrangement = Arrangement.spacedBy(12.dp),
	) {
		item("category-header") {
			CinemaPageTitle(
				text = title,
				brush = CinemaColors.TitleBrush ?: Brush.horizontalGradient(listOf(CinemaPastel.LavenderMid, CinemaPastel.Peach)),
			)
		}
		when {
			state.genreError && !state.loading -> item { GenreRetry(true, actions.onRetryGenres) }
			grid == null -> item { CinemaSkeletonRow() }
			else -> {
				item("highlights") { GenreHighlights(category, first, rail, actions.onOpenItem) }
				val rows = (grid.size + columns - 1) / columns
				fun gridRow(i: Int) = if (panelRow >= 0 && i > panelRow) i - 1 else i
				items(
					count = rows + if (panelRow >= 0) 1 else 0,
					key = { if (it == panelRow) "panel-$expanded" else "posters-${gridRow(it)}" },
				) { i ->
					if (i == panelRow) {
						CollectionPanel(
							grid[stackIndex], category, actions.onOpenItem, rail,
							focusFirst = panelReady && pending == expanded, onFocused = { pending = null },
						)
						return@items
					}
					val row = gridRow(i)
					Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
						repeat(columns) { col ->
							val card = grid.getOrNull(row * columns + col)
							if (card == null) Spacer(Modifier.weight(1f))
							else key(card.id) {
								val modifier = Modifier.weight(1f).padding(top = 8.dp).railOnLeft(rail, col == 0)
								if (card.isStack) {
									val restore = pending == card.id && expanded == null
									val requester = remember { FocusRequester() }
									if (restore) CinemaInitialFocus(requester)
									CollectionStack(
										card, posterUrl, expanded == card.id,
										modifier.focusRequester(requester).onFocusChanged {
											if (it.isFocused && restore) pending = null
										},
									) {
										if (expanded == card.id) close()
										else {
											panelReady = false
											pending = card.id
											expanded = card.id
										}
									}
								} else {
									val item = card.parts.single()
									val dto = remember(item) { item.asItem() }
									CinemaPosterCard(
										card.title, item.productionYear?.toString(), posterUrl(dto),
										{ actions.onOpenItem(dto) }, modifier.fillMaxWidth(),
										progress = item.startedProgress, focusKey = "genre-card-${card.id}", compact = true,
									)
								}
							}
						}
					}
				}
			}
		}
	}
}

@Composable
private fun GenreHighlights(category: GenreCategory, first: FocusRequester, rail: FocusRequester, open: (BaseItemDto) -> Unit) {
	val top = category.highlights.firstOrNull { it.kind == HighlightKind.Top } ?: category.highlights.first()
	val others = category.highlights.filterNot { it == top }
	val gap = 12.dp
	BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
		val side = minOf(240.dp, (maxWidth - gap) / 2)
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally)) {
			HighlightTile(top, Modifier.size(side).focusRequester(first).railOnLeft(rail, true), true, open)
			if (others.isNotEmpty()) {
				val size = if (others.size == 1) Modifier.size(side) else Modifier.weight(1f).height(side)
				Column(size, verticalArrangement = Arrangement.spacedBy(gap)) {
					others.forEach { highlight ->
						HighlightTile(highlight, Modifier.fillMaxWidth().weight(1f), others.size == 1, open)
					}
				}
			}
		}
	}
}

@Composable
private fun HighlightTile(highlight: GenreHighlight, modifier: Modifier, large: Boolean, open: (BaseItemDto) -> Unit) {
	val api = koinInject<ApiClient>()
	val (kind, item) = highlight
	val focus = "genre-highlight-${item.id}"
	GenreTile(
		title = item.cinemaTitle,
		subtitle = stringResource(when (kind) {
			HighlightKind.Recent -> R.string.genre_recent
			HighlightKind.Top -> R.string.genre_pick
			HighlightKind.Random -> R.string.genre_random
		}),
		image = remember(item, api) { item.asItem().cinemaBackdropUrl(api, 960) },
		modifier = modifier.then(cinemaRestoreFocus(focus)),
		large = large,
		progress = item.startedProgress,
		onClick = rememberCinemaOpenAction(focus) { open(item.asItem()) },
	)
}
