package org.jellyfin.androidtv.ui.cinema

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.compose.koinInject
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CinemaGridTest {
	@get:Rule
	val compose = createComposeRule()

	@Test
	fun quizTabKeepsDpadNavigationAndRestoresTheChosenAnswer() {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val view = mutableStateOf(CinemaView.All)
		val showCollections = mutableStateOf(true)
		compose.setContent {
			JellyfinTheme {
				val api = koinInject<ApiClient>()
				val views = koinInject<UserViewsRepository>()
				val quiz = remember { CinemaRecommendationViewModel(api, views) }
				CinemaHomeScreen(
					CinemaHomeState(view = view.value, loading = false, showCollections = showCollections.value),
					CinemaHomeActions({}, {}, {}, {}, {}, {}, onRetryGenres = {}),
					{ null }, { null }, { view.value = it }, {}, {},
					quizContent = { rail, actions ->
						val state = quiz.state.collectAsState().value.copy(genresLoading = false,
							availableGenres = listOf("Comedy", "Drama", "Thriller", "Action", "Fantasy", "History", "Horror"))
						BackHandler(state.previousStep != null) { quiz.previous() }
						CinemaRecommendationScreen(state, quiz, actions, rail) { null }
					},
				)
			}
		}
		fun button(id: Int) = compose.onNode(hasText(context.getString(id)) and hasClickAction())
		fun press(key: Key) = compose.onNode(isFocused()).performKeyInput { pressKey(key) }
		button(R.string.cinema_tab_all).performSemanticsAction(SemanticsActions.RequestFocus)
		press(Key.DirectionRight)
		button(R.string.cinema_tab_quiz).assertIsFocused()
		press(Key.DirectionRight)
		button(R.string.cinema_tab_collections).assertIsFocused()
		press(Key.DirectionLeft)
		compose.runOnIdle { showCollections.value = false }
		button(R.string.cinema_tab_collections).assertDoesNotExist()
		press(Key.DirectionDown)
		button(R.string.reco_mood_laugh).assertIsFocused()
		button(R.string.reco_mood_custom).assertIsDisplayed()
		val tile = button(R.string.reco_mood_custom).fetchSemanticsNode().boundsInRoot
		assertEquals(tile.width, tile.height, 1f)
		press(Key.DirectionRight)
		press(Key.DirectionCenter)
		button(R.string.reco_company_alone).assertIsFocused()
		val selected = button(R.string.reco_company_alone).fetchSemanticsNode().boundsInRoot
		val neighbor = button(R.string.reco_company_couple).fetchSemanticsNode().boundsInRoot
		assertTrue(selected.bottom > neighbor.bottom && selected.top < neighbor.top)
		button(R.string.cinema_back).assertDoesNotExist()
		InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
		button(R.string.reco_mood_thrill).assertIsFocused()
		button(R.string.reco_mood_custom).performSemanticsAction(SemanticsActions.RequestFocus)
		press(Key.DirectionCenter)
		val title = compose.onNodeWithText(context.getString(R.string.reco_genre_title)).fetchSemanticsNode().boundsInRoot
		val bar = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNode().boundsInRoot
		val counter = compose.onNodeWithText(context.getString(R.string.reco_question_of, 1, 4)).fetchSemanticsNode().boundsInRoot
		assertTrue(title.bottom <= bar.top && bar.bottom <= counter.top)
		assertTrue(bar.width > tile.width * 4)
		val comedy = compose.onNodeWithText("Comedy")
		comedy.assertIsFocused()
		press(Key.DirectionCenter)
		press(Key.DirectionRight)
		press(Key.DirectionCenter)
		val drama = compose.onNodeWithText("Drama")
		comedy.assertIsSelected()
		drama.assertIsSelected()
		button(R.string.reco_clear_genres).performSemanticsAction(SemanticsActions.RequestFocus)
		press(Key.DirectionCenter)
		comedy.assertIsNotSelected()
		drama.assertIsNotSelected()
		press(Key.DirectionRight)
		button(R.string.cinema_next).assertIsFocused()
		press(Key.DirectionCenter)
		button(R.string.reco_company_alone).assertIsFocused()
	}

	@Test
	fun quizResultsFocusFirstPlayAndKeepActionsAligned() {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val answers = mutableStateOf(RecommendationState(step = RecommendationStep.Company, genresLoading = false))
		val movies = (1L..3L).map {
			val movie = BaseItemDto(
				id = UUID(0, it), type = BaseItemKind.MOVIE, name = "Movie $it with a really long title", productionYear = 2020,
				overview = if (it == 1L) "A very long introduction. ".repeat(20) else null,
				genres = listOf("Drama", "Thriller", "Science Fiction"),
			)
			Recommendation(movie, listOf("Drama"))
		}
		var played: UUID? = null
		compose.setContent {
			JellyfinTheme {
				val api = koinInject<ApiClient>()
				val views = koinInject<UserViewsRepository>()
				val quiz = remember { CinemaRecommendationViewModel(api, views) }
				CinemaHomeScreen(
					CinemaHomeState(view = CinemaView.Quiz, loading = false),
					CinemaHomeActions({}, { played = it.id }, {}, {}, {}, {}, onRetryGenres = {}),
					{ null }, { null }, {}, {}, {},
					quizContent = { rail, actions -> CinemaRecommendationScreen(answers.value, quiz, actions, rail) { null } },
				)
			}
		}
		compose.onNodeWithText(context.getString(R.string.cinema_tab_quiz))
			.performSemanticsAction(SemanticsActions.RequestFocus).performKeyInput { pressKey(Key.DirectionDown) }
		compose.runOnIdle { answers.value = answers.value.copy(step = RecommendationStep.Loading) }
		compose.runOnIdle { answers.value = answers.value.copy(step = RecommendationStep.Result, results = movies, relaxed = RelaxedFilter.entries) }
		val title = compose.onNodeWithText(context.getString(R.string.reco_result_title), substring = true).assertIsDisplayed().fetchSemanticsNode()
		val shuffle = compose.onNodeWithText(context.getString(R.string.reco_reshuffle)).assertIsDisplayed().fetchSemanticsNode()
		val restart = compose.onNodeWithText(context.getString(R.string.reco_restart)).assertIsDisplayed().fetchSemanticsNode()
		assertTrue(shuffle.boundsInRoot.right <= title.boundsInRoot.left && restart.boundsInRoot.left >= title.boundsInRoot.right)
		compose.onNodeWithText(context.getString(R.string.cinema_tab_quiz)).assertIsDisplayed()
		val plays = compose.onAllNodes(hasText(context.getString(R.string.lbl_play)) and hasClickAction())
		compose.onNodeWithText("A very long introduction.", substring = true).assertDoesNotExist()
		repeat(3) { plays[it].assertIsDisplayed() }
		plays[0].assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
		compose.runOnIdle { assertEquals(movies.first().item.id, played) }
		val buttons = plays.fetchSemanticsNodes()
		assertEquals(3, buttons.size)
		// The focused button scales around its center.
		buttons.forEach { assertEquals(buttons.first().boundsInRoot.center.y, it.boundsInRoot.center.y, 1f) }
	}

	@Test
	fun genreStackAndCategoryRestoreDpadFocus() {
		val films = (1L..2L).map {
			BaseItemDto(id = UUID(0, it), type = BaseItemKind.MOVIE, name = "Film $it",
				genres = if (it == 1L) listOf("Drama", "Western") else listOf("Drama"))
		}
		val box = GenreCollection(UUID(0, 3), "Saga", films.map { it.id }.toSet())
		val index = GenreIndex(films.map(::GenreTitle), CinemaMediaType.Movies, listOf(box), GenreOptions())
		val view = mutableStateOf(CinemaView.Collections)
		compose.setContent {
			ProvideCinemaFocusMemory(remember { CinemaFocusMemory() }) {
				JellyfinTheme {
					CinemaHomeScreen(
						CinemaHomeState(view = view.value, loading = false, genres = index),
						CinemaHomeActions({}, {}, {}, {}, {}, {}, onRetryGenres = {}),
						{ null }, { null }, { view.value = it }, {}, {},
						quizContent = { _, _ -> },
					)
				}
			}
		}
		fun back() = InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
		fun waitForFocus(title: String) {
			compose.waitUntil(5_000) { compose.onAllNodes(hasText(title) and isFocused()).fetchSemanticsNodes().isNotEmpty() }
		}
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val collections = compose.onNode(hasText(context.getString(R.string.cinema_tab_collections)) and hasClickAction())
		collections.performSemanticsAction(SemanticsActions.RequestFocus)
		collections.performKeyInput { pressKey(Key.DirectionRight) }
		waitForFocus(context.getString(R.string.cinema_tab_genres))
		compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
		if (compose.onAllNodes(hasText("Western") and isFocused()).fetchSemanticsNodes().isNotEmpty()) {
			compose.onNodeWithText("Western").performKeyInput { pressKey(Key.DirectionLeft) }
		}
		compose.onNodeWithText("Drama").performKeyInput { pressKey(Key.DirectionRight) }
		compose.onNodeWithText("Western").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
		compose.waitUntil(5_000) { compose.onAllNodes(hasText("Saga")).fetchSemanticsNodes().isNotEmpty() }
		waitForFocus(context.getString(R.string.genre_pick))
		val top = compose.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
		assertEquals(top.width, top.height, 1f)
		compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
		waitForFocus("Saga")
		compose.onNodeWithText("Saga").performKeyInput { pressKey(Key.DirectionCenter) }
		waitForFocus("Film 1")
		compose.onNodeWithText(context.getString(R.string.genre_other)).assertExists()
		compose.onNode(hasText("Film 1") and isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
		waitForFocus("Film 2")
		back()
		waitForFocus("Saga")
		compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
		waitForFocus("Film 1")
		compose.onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
		waitForFocus("Saga")
		back()
		waitForFocus("Western")
	}

	@Test
	fun collectionWrapsEveryFilmInsideThePanel() {
		val films = (1L..7L).map {
			GenreTitle(BaseItemDto(id = UUID(0, it), type = BaseItemKind.MOVIE, name = "Part $it"))
		}
		val stack = GenreCard(UUID(0, 8), "Saga", films)
		val category = GenreCategory(GenreKey(GenreKind.Genre), "Drama", films, null)
		compose.setContent {
			JellyfinTheme {
				CollectionPanel(stack, category, {}, remember { FocusRequester() }, false, {})
			}
		}
		val panel = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Saga")).fetchSemanticsNode().boundsInRoot
		val cards = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
		assertEquals(films.size, cards.size)
		assertTrue(cards.last().boundsInRoot.top > cards.first().boundsInRoot.bottom)
		cards.forEach {
			val bounds = it.boundsInRoot
			assertTrue(bounds.left > panel.left && bounds.right < panel.right && bounds.top > panel.top && bounds.bottom < panel.bottom)
			assertEquals(16f / 9f, bounds.width / bounds.height, .02f)
		}
	}

	@Test
	fun fullAndPartialRowsHaveEqualCardSizes() {
		showGrid()
		val cards = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
		assertEquals(11, cards.size)
		val first = cards.first().boundsInRoot
		cards.forEach { card ->
			// Row weights can differ by one physical pixel due to rounding, never by a card fraction.
			assertEquals(first.width, card.boundsInRoot.width, 1f)
			assertEquals(first.height, card.boundsInRoot.height, 2f)
		}
	}

	@Test
	fun dpadReachesRightmostCardAndPartialRow() {
		showGrid()
		compose.onNodeWithText("Item 0").performSemanticsAction(SemanticsActions.RequestFocus)
		compose.onNodeWithText("Item 0").performKeyInput { repeat(6) { pressKey(Key.DirectionRight) } }
		compose.onNodeWithText("Item 6").assertIsFocused()
		compose.onNodeWithText("Item 6").performKeyInput { repeat(3) { pressKey(Key.DirectionLeft) } }
		compose.onNodeWithText("Item 3").performKeyInput { pressKey(Key.DirectionDown) }
		compose.onNodeWithText("Item 10").assertIsFocused()
	}

	private fun showGrid() {
		val items = (0..10).map {
			BaseItemDto(id = UUID(0, it.toLong()), type = BaseItemKind.MOVIE, name = "Item $it", productionYear = 2000)
		}
		compose.setContent {
			CompositionLocalProvider(LocalCinemaPerformanceMode provides true) {
				JellyfinTheme {
					// Smaller than 7 * GridCardWidth + gaps: previously the rightmost card was squeezed.
					LazyColumn(Modifier.requiredSize(600.dp, 400.dp)) {
						cinemaGrid(items, posterUrl = { null }, onOpenItem = {}, keyPrefix = "test")
					}
				}
			}
		}
	}
}

