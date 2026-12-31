package org.jellyfin.androidtv.ui.cinema

import androidx.compose.foundation.Image
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.sdk.model.api.BaseItemDto

/**
 * D-Pad contract (spec §2.1): the first focusable of every row hands `DPAD_LEFT` over to
 * the sidebar. Without it Compose keeps searching inside the scrolling content and the
 * page jumps back to the very top instead of leaving it.
 */
internal fun Modifier.railOnLeft(
	railFocusRequester: FocusRequester?,
	enabled: Boolean,
): Modifier = if (railFocusRequester == null || !enabled) this
else focusProperties { left = railFocusRequester }

/**
 * D-Pad contract (spec §2.1): the sidebar is only entered with `DPAD_LEFT`. Vertical
 * navigation must never leave the content — otherwise the 2D focus search picks a rail
 * icon whenever it finds no target above/below, and the rail switches the page as soon
 * as it gets the focus.
 */
internal fun Modifier.keepVerticalFocusInside(): Modifier = this
	.focusProperties {
		onExit = {
			if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down) {
				cancelFocusChange()
			}
		}
	}
	.focusGroup()

/** Callbacks the host fragment wires up to navigation and playback. */
data class CinemaHomeActions(
	val onOpenItem: (BaseItemDto) -> Unit,
	val onPlayItem: (BaseItemDto) -> Unit,
	val onOpenHeroItem: (CinemaHeroItem) -> Unit,
	val onPlayHeroItem: (CinemaHeroItem) -> Unit,
	val onItemMenu: (BaseItemDto) -> Unit,
	val onRailSelect: (CinemaRailItem) -> Unit,
	val onRetryGenres: () -> Unit,
)

/**
 * The cinema home screen (`CinemaHome.tsx`).
 *
 * Layout: a fixed icon rail on the left, the rounded shell on the right holding the app
 * icon, the media-specific tabs and the scrolling content.
 * Content order in the `all` view is Spotlight hero -> Continue Watching -> catalog grid,
 * exactly as on the web.
 */
@Composable
fun CinemaHomeScreen(
	state: CinemaHomeState,
	actions: CinemaHomeActions,
	posterUrl: (BaseItemDto) -> String?,
	thumbUrl: (BaseItemDto) -> String?,
	onSelectView: (CinemaView) -> Unit,
	onSelectSort: (CinemaSort) -> Unit,
	onLoadNextPage: () -> Unit,
	quizContent: @Composable (FocusRequester, CinemaHomeActions, Dp) -> Unit,
	modifier: Modifier = Modifier,
	selectedRailItem: CinemaRailItem? = null,
	secondaryContent: (@Composable (FocusRequester) -> Unit)? = null,
) {
	val focusMemory = LocalCinemaFocusMemory.current
	val listState = rememberCinemaLazyListState("home")
	val heroFocusRequester = remember { FocusRequester() }
	// DPAD_LEFT at the left edge of the content must enter the sidebar (spec §2.1) — the
	// default focus search walks up into the scrollable instead and jumps to the top.
	val railFocusRequester = remember { FocusRequester() }
	// The hero is recycled by the LazyColumn whenever it leaves the viewport. Without
	// this guard it would request the focus again on every re-entry, yanking the user
	// out of the catalog grid (and out of the tab row) back to the spotlight.
	var heroFocusRequested by rememberSaveable { mutableStateOf(false) }
	val views = state.tabs
	val tabs = views.map {
		stringResource(when (it) {
			CinemaView.All -> R.string.cinema_tab_all
			CinemaView.Quiz -> R.string.cinema_tab_quiz
			CinemaView.Collections -> R.string.cinema_tab_collections
			CinemaView.Genres -> R.string.cinema_tab_genres
		})
	}

	val railSelection = selectedRailItem ?: when (state.mediaType) {
		CinemaMediaType.Movies -> CinemaRailItem.Movies
		CinemaMediaType.Shows -> CinemaRailItem.Shows
	}
	LaunchedEffect(state.mediaType, state.view) {
		// Only jump to the top when the content really changed — not when the view is
		// recreated after returning from a detail screen.
		val key = "${state.mediaType}/${state.view}"
		val previous = focusMemory?.scrollResetKey
		if (focusMemory == null || (previous != null && previous != key)) listState.scrollToItem(0)
		focusMemory?.scrollResetKey = key
	}

	CinemaBackground(modifier) {
		Row(Modifier.fillMaxSize()) {
			CinemaRail(
				selected = railSelection,
				onSelect = { heroFocusRequested = true; actions.onRailSelect(it) },
				focusRequester = railFocusRequester,
				modifier = Modifier.onFocusChanged { if (it.hasFocus) heroFocusRequested = true },
			)

			if (secondaryContent != null) {
				Box(Modifier.weight(1f).fillMaxSize()) { secondaryContent(railFocusRequester) }
				return@Row
			}

			CinemaShell(
				modifier = Modifier
					.fillMaxSize()
					.keepVerticalFocusInside()
					.semantics { testTagsAsResourceId = true }
					.testTag(
						if (!state.loading && state.view == CinemaView.All && state.catalog.isNotEmpty()) "cinema-home-ready"
						else "cinema-home"
					)
					.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 24.dp),
			) {
				BoxWithConstraints(Modifier.fillMaxSize()) {
					val genres = state.view == CinemaView.Genres
					val quiz = state.view == CinemaView.Quiz
					val headerHeight = maxOf(headerLogoSize, CinemaDimens.TabHeight + CinemaDimens.TabRowPadding * 2)
					val gap = if (quiz || genres) 10.dp else CinemaDimens.SectionGap
					val genreHeight = maxHeight - CinemaDimens.PageGutter - headerHeight - gap
					val quizPadding = 12.dp
					val quizHeight = (maxHeight - quizPadding * 2 - headerHeight - gap).coerceAtLeast(1.dp)
					// Size the whole section to the viewport, not an estimated header height.
					val heroHeight = (
						maxHeight - CinemaDimens.PageGutter - CinemaDimens.Overscan
						).coerceIn(CinemaHeroMinHeight, CinemaHeroMaxHeight)

					CinemaLazyColumn(
						state = listState,
						// Restores focus to the last focused row instead of letting it fall
						// back to the header (which would scroll the page to the top).
						modifier = Modifier.fillMaxSize().then(if (quiz || genres) Modifier else Modifier.focusRestorer()),
						centerFocus = !quiz && !genres,
						contentPadding = PaddingValues(
							start = if (genres) 0.dp else CinemaDimens.PageGutter,
							end = if (genres) 0.dp else CinemaDimens.PageGutter,
							top = if (quiz) quizPadding else CinemaDimens.PageGutter,
							bottom = if (genres) 0.dp else if (quiz) quizPadding else CinemaDimens.Overscan,
						),
						verticalArrangement = Arrangement.spacedBy(gap),
					) {
						item(key = "header", contentType = "header") {
							CinemaHeader(
								modifier = if (genres) Modifier.padding(horizontal = CinemaDimens.PageGutter) else Modifier,
								tabs = tabs,
								selectedIndex = views.indexOf(state.view),
								onSelect = { onSelectView(views[it]) },
								leftFocusRequester = railFocusRequester,
								onNavigationFocus = { heroFocusRequested = true },
								title = if (quiz || genres) null else stringResource(
									when (state.view) {
										CinemaView.All, CinemaView.Quiz -> when (state.mediaType) {
											CinemaMediaType.Movies -> R.string.lbl_movies
											CinemaMediaType.Shows -> R.string.lbl_tv_series
										}

										CinemaView.Collections -> R.string.lbl_collections
										CinemaView.Genres -> R.string.cinema_tab_genres
									}
								),
							)
						}

						when (state.view) {
							CinemaView.All -> allView(
								state = state,
								actions = actions,
								onSelectSort = onSelectSort,
								posterUrl = posterUrl,
								thumbUrl = thumbUrl,
								heroFocusRequester = heroFocusRequester,
								requestHeroFocus = !heroFocusRequested && focusMemory?.isRestoring != true,
								onHeroFocusRequested = { heroFocusRequested = true },
								heroHeight = heroHeight,
								railFocusRequester = railFocusRequester,
							)

							CinemaView.Quiz -> item(key = "quiz") { quizContent(railFocusRequester, actions, quizHeight) }
							CinemaView.Collections -> collectionsView(state, actions, posterUrl, railFocusRequester)
							CinemaView.Genres -> item("genre-browser") {
								Box(Modifier.fillMaxWidth().height(genreHeight.coerceAtLeast(1.dp))) {
									GenreBrowser(state, actions, posterUrl, railFocusRequester)
								}
							}
						}

						if (state.loading && !genres) {
							item(key = "skeleton", contentType = "skeleton") { CinemaSkeletonRow() }
						}
					}
				}
			}
		}
	}

	// Only fetch more catalog items or probe more collections near the end of the list.
	val shouldLoadMore by remember {
		derivedStateOf {
			val info = listState.layoutInfo
			val last = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
			info.totalItemsCount > 0 && last >= info.totalItemsCount - LOAD_MORE_THRESHOLD
		}
	}

	val hasMore = when (state.view) {
		CinemaView.All -> state.catalogHasMore
		CinemaView.Collections -> state.collectionsHaveMore
		CinemaView.Quiz, CinemaView.Genres -> false
	}
	LaunchedEffect(shouldLoadMore, state.view, hasMore, state.catalog.size, state.collectionOffset, state.loading, secondaryContent == null) {
		if (secondaryContent == null && shouldLoadMore && !state.loading && hasMore) {
			onLoadNextPage()
		}
	}
}

private val headerLogoSize = 52.dp

@Composable
private fun CinemaHeader(
	tabs: List<String>,
	selectedIndex: Int,
	onSelect: (Int) -> Unit,
	title: String?,
	modifier: Modifier = Modifier,
	leftFocusRequester: FocusRequester? = null,
	onNavigationFocus: () -> Unit,
) {
	Column(
		modifier = modifier.cinemaFocusSection().onFocusChanged { if (it.hasFocus) onNavigationFocus() },
		verticalArrangement = Arrangement.spacedBy(18.dp),
	) {
		BoxWithConstraints(Modifier.fillMaxWidth()) {
			Image(
				painter = painterResource(R.drawable.kempnys_logo),
				contentDescription = null,
				modifier = Modifier
					.align(Alignment.CenterStart)
					.size(headerLogoSize),
			)

			CinemaTabRow(
				tabs = tabs,
				compact = maxWidth < 850.dp,
				selectedIndex = selectedIndex,
				onSelect = onSelect,
				leftFocusRequester = leftFocusRequester,
				modifier = Modifier.align(Alignment.Center),
			)
		}

		if (title != null) CinemaPageTitle(text = title)
	}
}

private fun LazyListScope.allView(
	state: CinemaHomeState,
	actions: CinemaHomeActions,
	onSelectSort: (CinemaSort) -> Unit,
	posterUrl: (BaseItemDto) -> String?,
	thumbUrl: (BaseItemDto) -> String?,
	heroFocusRequester: FocusRequester,
	requestHeroFocus: Boolean,
	onHeroFocusRequested: () -> Unit,
	heroHeight: Dp,
	railFocusRequester: FocusRequester?,
) {
	if (state.hero.isNotEmpty()) {
		item(key = "hero", contentType = "hero") {
			CinemaHero(
				items = state.hero,
				onPlay = actions.onPlayHeroItem,
				onDetails = actions.onOpenHeroItem,
				heroHeight = heroHeight,
				playFocusRequester = heroFocusRequester,
				requestInitialFocus = requestHeroFocus,
				onInitialFocusRequested = onHeroFocusRequested,
				leftFocusRequester = railFocusRequester,
			)
		}
	}

	if (state.continueWatching.isNotEmpty()) {
		item(key = "continue-watching", contentType = "continueWatching") {
			// The whole panel (title + cards) is centred when one of its cards gets focus.
			CinemaPanel(Modifier.fillMaxWidth().cinemaFocusSection()) {
				Column(
					modifier = Modifier.padding(vertical = 24.dp),
					verticalArrangement = Arrangement.spacedBy(16.dp),
				) {
					CinemaSectionTitle(
						text = stringResource(R.string.lbl_continue_watching),
						modifier = Modifier.padding(horizontal = 24.dp),
					)

					CinemaRowScroll {
						LazyRow(
							state = rememberCinemaLazyListState("continue-watching"),
							modifier = Modifier
								.fillMaxWidth()
								.focusRestorer(),
							contentPadding = PaddingValues(horizontal = 24.dp),
							horizontalArrangement = Arrangement.spacedBy(CinemaDimens.RowGap),
						) {
							itemsIndexed(state.continueWatching, key = { _, item -> item.id }, contentType = { _, _ -> "continueWatchingItem" }) { index, item ->
								CinemaWideCard(
									title = item.cinemaTitle,
									subtitle = item.cinemaSubtitle,
									imageUrl = thumbUrl(item),
									progress = item.cinemaProgress,
									onClick = { actions.onPlayItem(item) },
									onLongClick = { actions.onItemMenu(item) },
									modifier = Modifier.railOnLeft(railFocusRequester, index == 0),
									focusKey = "continue-${item.id}",
								)
							}
						}
					}
				}
			}
		}
	}

	if (state.catalog.isNotEmpty()) {
		item(key = "catalog-title", contentType = "catalogTitle") {
			Row(
				modifier = Modifier.fillMaxWidth(),
				verticalAlignment = Alignment.CenterVertically,
			) {
				CinemaSectionTitle(
					text = stringResource(
						when (state.mediaType) {
							CinemaMediaType.Movies -> R.string.cinema_all_movies
							CinemaMediaType.Shows -> R.string.cinema_all_shows
						}
					),
					modifier = Modifier.weight(1f),
				)

				CinemaSortSelector(sort = state.sort, onSelect = onSelectSort)
			}
		}

		cinemaGrid(
			items = state.catalog,
			posterUrl = posterUrl,
			onOpenItem = actions.onOpenItem,
			keyPrefix = "catalog",
			onItemMenu = actions.onItemMenu,
			railFocusRequester = railFocusRequester,
		)
	}
}

private fun LazyListScope.collectionsView(
	state: CinemaHomeState,
	actions: CinemaHomeActions,
	posterUrl: (BaseItemDto) -> String?,
	railFocusRequester: FocusRequester?,
) {
	item(key = "collections-subtitle", contentType = "collectionsSubtitle") {
		Text(
			text = stringResource(R.string.cinema_collections_subtitle),
			color = CinemaColors.Muted,
			fontSize = CinemaDimens.BodySize,
		)
	}

	cinemaGrid(
		items = state.collections,
		posterUrl = posterUrl,
		onOpenItem = actions.onOpenItem,
		keyPrefix = "collection",
		// Collections have no release year of their own.
		subtitle = { null },
		railFocusRequester = railFocusRequester,
	)
}

/** A7 — shimmering placeholder row shown while the first page is loading. */
@Composable
internal fun CinemaSkeletonRow() {
	Row(horizontalArrangement = Arrangement.spacedBy(CinemaDimens.GridHorizontalGap)) {
		repeat(SKELETON_CARDS) {
			Box(
				modifier = Modifier
					.width(CinemaDimens.GridCardWidth)
					.aspectRatio(CinemaDimens.PosterAspect)
					.clip(CinemaDimens.CardShape)
					.cinemaSkeleton(),
			)
		}
	}
}

private const val LOAD_MORE_THRESHOLD = 3
private const val SKELETON_CARDS = CinemaDimens.GridColumns
