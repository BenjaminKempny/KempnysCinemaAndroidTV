package org.jellyfin.androidtv.ui.cinema

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject

@Composable
internal fun GenreDetail(
	category: GenreCategory,
	title: String,
	state: CinemaHomeState,
	actions: CinemaHomeActions,
	posterUrl: (BaseItemDto) -> String?,
	rail: FocusRequester,
	columns: Int,
	back: () -> Unit,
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
	var expanded by rememberSaveable { mutableStateOf<String?>(null) }
	val stack = expanded?.let { id -> grid?.find { it.id.toString() == id } }
	if (remember { memory?.isRestoring != true && expanded == null }) {
		LaunchedEffect(list) { list.scrollToItem(0) }
		CinemaInitialFocus(first)
	}
	CinemaLazyColumn(
		state = list, modifier = Modifier.fillMaxSize(), contentPadding = genrePadding,
		verticalArrangement = Arrangement.spacedBy(22.dp),
	) {
		item("category-header") {
			Row(
				Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp),
				verticalAlignment = Alignment.CenterVertically,
			) {
				CinemaButton(stringResource(R.string.genre_back), back, Modifier.focusRequester(first).railOnLeft(rail, true))
				GenreHeading(title, Modifier.weight(1f))
			}
		}
		when {
			state.genreError && !state.loading -> item { GenreRetry(true, actions.onRetryGenres) }
			grid == null -> item { CinemaSkeletonRow() }
			else -> {
				item("highlights") { GenreHighlights(category, rail, actions.onOpenItem) }
				items((grid.size + columns - 1) / columns) { row ->
					Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
						repeat(columns) { col ->
							val card = grid.getOrNull(row * columns + col)
							if (card == null) Spacer(Modifier.weight(1f))
							else key(card.id) {
								GenrePoster(
									card, posterUrl, Modifier.weight(1f).railOnLeft(rail, col == 0),
									"genre-card-${card.id}",
								) {
									if (card.parts.size > 1) expanded = card.id.toString()
									else actions.onOpenItem(card.parts.single().asItem())
								}
							}
						}
					}
				}
			}
		}
	}
	if (stack != null) {
		CollectionPanel(stack, posterUrl, actions.onOpenItem) {
			expanded = null
			memory?.markOpened("genre-card-${stack.id}")
			memory?.startRestore()
		}
	}
}

@Composable
private fun GenreHeading(title: String, modifier: Modifier = Modifier) {
	Text(title, modifier, color = CinemaColors.Text, fontSize = CinemaDimens.SectionTitleSize, fontWeight = FontWeight.Bold)
}

@Composable
private fun GenreHighlights(category: GenreCategory, rail: FocusRequester, open: (BaseItemDto) -> Unit) {
	val api = koinInject<ApiClient>()
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
		category.highlights.forEachIndexed { i, item ->
			val focus = "genre-highlight-${item.id}"
			GenreTile(
				title = item.cinemaTitle,
				subtitle = stringResource(if (item.startedProgress != null) R.string.lbl_continue_watching else R.string.genre_pick),
				image = remember(item, api) { item.asItem().cinemaBackdropUrl(api, 960) },
				modifier = Modifier.weight(if (i == 0) 1.4f else 1f).heightIn(min = 144.dp)
					.railOnLeft(rail, i == 0).then(cinemaRestoreFocus(focus)),
				progress = item.startedProgress,
				onClick = rememberCinemaOpenAction(focus) { open(item.asItem()) },
			)
		}
	}
}

@Composable
private fun GenrePoster(
	card: GenreCard,
	posterUrl: (BaseItemDto) -> String?,
	modifier: Modifier,
	focus: String,
	click: () -> Unit,
) {
	val item = card.parts.first()
	val stack = card.parts.size > 1
	Box(modifier.padding(top = 10.dp, end = 10.dp)) {
		for (layer in minOf(2, card.parts.lastIndex) downTo 1) {
			CinemaAsyncImage(
				posterUrl(remember(card.parts[layer]) { card.parts[layer].asItem() }), null,
				Modifier.offset((layer * 5).dp, (-layer * 5).dp).fillMaxWidth()
					.aspectRatio(CinemaDimens.PosterAspect).clip(CinemaDimens.CardShape).background(CinemaColors.BorderStrong),
			)
		}
		GenreTile(
			title = card.title,
			subtitle = if (stack) genreCount(card.parts.size) else item.productionYear?.toString().orEmpty(),
			image = posterUrl(remember(item) { item.asItem() }),
			modifier = Modifier.fillMaxWidth().then(cinemaRestoreFocus(focus)),
			poster = true,
			progress = if (stack) null else item.startedProgress,
			onClick = if (stack) click else rememberCinemaOpenAction(focus, click),
		)
	}
}

@Composable
private fun CollectionPanel(
	stack: GenreCard,
	posterUrl: (BaseItemDto) -> String?,
	open: (BaseItemDto) -> Unit,
	close: () -> Unit,
) {
	Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
		val first = remember { FocusRequester() }
		val memory = LocalCinemaFocusMemory.current
		val list = rememberCinemaLazyListState("stack-${stack.id}")
		val initial = remember { list.firstVisibleItemIndex }
		if (remember { memory?.isRestoring != true }) CinemaInitialFocus(first)
		Column(
			Modifier.fillMaxWidth(.9f).background(CinemaColors.Surface, CinemaDimens.PanelShape).padding(20.dp),
			verticalArrangement = Arrangement.spacedBy(12.dp),
		) {
			GenreHeading(stack.title)
			LazyRow(
				state = list,
				contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
			) {
				itemsIndexed(stack.parts, key = { _, item -> item.id }) { i, item ->
					GenrePoster(
						GenreCard(item.id, item.cinemaTitle, listOf(item)), posterUrl,
						Modifier.width(178.dp).then(if (i == initial) Modifier.focusRequester(first) else Modifier),
						"genre-part-${item.id}",
					) { open(item.asItem()) }
				}
			}
		}
	}
}
