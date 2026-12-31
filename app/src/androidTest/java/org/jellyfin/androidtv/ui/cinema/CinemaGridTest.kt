package org.jellyfin.androidtv.ui.cinema

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.ColorScheme
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.navigation.focus.FocusPersistManager
import org.jellyfin.androidtv.ui.navigation.focus.LocalFocusPersistManager
import org.jellyfin.androidtv.ui.playback.cinema.CinemaPlaybackSnapshot
import org.jellyfin.androidtv.ui.playback.cinema.CinemaPlayerHost
import org.jellyfin.androidtv.ui.playback.cinema.CinemaPlayerOption
import org.jellyfin.androidtv.ui.playback.cinema.CinemaPlayerOverlay
import org.jellyfin.androidtv.ui.playback.cinema.CinemaPlayerOverlayState
import org.jellyfin.androidtv.ui.playback.cinema.CinemaPlayerPanel
import org.jellyfin.androidtv.ui.settings.screen.customization.CinemaThemePicker
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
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
	fun themePickerUpdatesOpenControlsAndPersistsSelection() {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val preferences = UserPreferences(context)
		val key = UserPreferences.cinemaLightThemeEnabled
		val original = preferences[key]
		lateinit var scheme: ColorScheme
		try {
			compose.setContent {
				JellyfinTheme {
					val colors = JellyfinTheme.colorScheme
					SideEffect { scheme = colors }
					CompositionLocalProvider(LocalFocusPersistManager provides remember { FocusPersistManager() }) {
						CinemaThemePicker(preferences)
					}
				}
			}
			val dark = compose.onNodeWithText(context.getString(R.string.pref_theme_dark))
			val light = compose.onNodeWithText(context.getString(R.string.pref_theme_light))
			dark.performSemanticsAction(SemanticsActions.RequestFocus)
				.performKeyInput { pressKey(Key.DirectionRight) }
			light.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
			light.assertIsSelected().assertIsFocused()
			val lightBackground = compose.runOnIdle {
				assertTrue(UserPreferences(context)[key])
				assertEquals(CinemaColors.AccentFocused, scheme.buttonFocused)
				scheme.background
			}
			light.performKeyInput { pressKey(Key.DirectionLeft) }
			dark.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
			dark.assertIsSelected().assertIsFocused()
			compose.runOnIdle {
				assertTrue(!UserPreferences(context)[key])
				assertTrue(lightBackground != scheme.background)
				assertEquals(CinemaColors.PageBase, scheme.background)
			}
		} finally {
			preferences[key] = original
			setCinemaLightTheme(original)
		}
	}

	@Test
	fun legacyAndComposeActionsHaveMatchingTargets() {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val label = context.getString(R.string.lbl_save)
		compose.setContent {
			JellyfinTheme { CinemaButton(label, {}) }
		}
		val height = compose.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.height
		compose.runOnIdle {
			val inflater = LayoutInflater.from(ContextThemeWrapper(context, R.style.Theme_Jellyfin))
			val save = inflater.inflate(R.layout.new_program_record_popup, null).findViewById<View>(R.id.okButton)
			val home = inflater.inflate(R.layout.clock_user_bug, null).findViewById<View>(R.id.home)
			save.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
			assertEquals(height, save.measuredHeight.toFloat(), 1f)
			assertEquals(height, home.layoutParams.height.toFloat(), 1f)
			assertEquals(home.layoutParams.height, home.layoutParams.width)
		}
	}

	@Test
	fun legacyCollectionChoicesMigrateOnceAndStayIndependent() {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val name = "genres-test-${UUID.randomUUID()}"
		try {
			context.getSharedPreferences(name, 0).edit()
				.putBoolean("decades", false)
				.putStringSet("categories", setOf("curated"))
				.putStringSet("ungrouped", setOf("excluded"))
				.apply()
			val account = GenreAccount(context, name)
			val old = account.read()
			assertEquals(setOf("curated"), old.categories)
			assertEquals(setOf("curated"), old.excludedCollections)
			assertEquals(setOf("curated", "excluded"), old.ungrouped)
			assertTrue(GenreSection.Decades !in old.sections)
			val changed = old.copy(excludedCollections = emptySet(), ungrouped = setOf("excluded"), automatic = emptySet())
			account.write(changed)
			assertEquals(changed, GenreAccount(context, name).read())
		} finally {
			context.deleteSharedPreferences(name)
		}
	}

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
					quizContent = { rail, actions, height ->
						val state = quiz.state.collectAsState().value.copy(genresLoading = false,
							availableGenres = listOf("Comedy", "Drama", "Thriller", "Action", "Fantasy", "History", "Horror"))
						BackHandler(state.previousStep != null) { quiz.previous() }
						CinemaRecommendationScreen(state, quiz, actions, rail, height) { null }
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
		fun checkFocusClearance() {
			val grid = compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().last().boundsInRoot
			val focused = compose.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
			val ring = with(compose.density) { 6.dp.toPx() }
			assertTrue(focused.top - grid.top >= ring && grid.bottom - focused.bottom >= ring)
		}
		checkFocusClearance()
		press(Key.DirectionDown)
		checkFocusClearance()
		press(Key.DirectionUp)
		button(R.string.reco_mood_laugh).assertIsFocused()
		press(Key.DirectionRight)
		press(Key.DirectionCenter)
		button(R.string.reco_company_alone).assertIsFocused()
		checkFocusClearance()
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
	fun playerTimelineControlsPlaybackAndHidesAboveSettings() {
		val state = CinemaPlayerOverlayState().apply { showControls() }
		var toggles = 0
		var seek = 0L
		val host = object : CinemaPlayerHost {
			override fun snapshot() = CinemaPlaybackSnapshot(positionMs = 30_000, durationMs = 120_000)
			override fun canSeek() = true
			override fun rewindSeconds() = 5
			override fun forwardSeconds() = 10
			override fun playPause() { toggles++ }
			override fun seekTo(positionMs: Long) { seek = positionMs }
			override fun hasAudioChoice() = false
			override fun hasSubtitles() = false
			override fun panelContent(panel: CinemaPlayerPanel) = null
			override fun selectOption(panel: CinemaPlayerPanel, option: CinemaPlayerOption) = null
			override fun isSkipPromptVisible() = false
			override fun confirmSkip() = Unit
			override fun dismissSkip() = Unit
		}
		compose.setContent { JellyfinTheme { CinemaPlayerOverlay(state, host) } }
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val options = hasContentDescription(context.getString(R.string.cinema_player_options))
		val timeline = compose.onNode(hasClickAction() and !options)
		timeline.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
		compose.runOnIdle { assertEquals(1, toggles) }
		timeline.performKeyInput { pressKey(Key.DirectionDown) }
		compose.onNode(options).assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
		timeline.assertIsFocused().performKeyInput {
			pressKey(Key.DirectionRight)
			pressKey(Key.DirectionLeft)
			pressKey(Key.DirectionUp)
		}
		compose.runOnIdle {
			assertEquals(35_000L, seek)
			assertTrue(!state.visible)
		}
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
					quizContent = { rail, actions, height -> CinemaRecommendationScreen(answers.value, quiz, actions, rail, height) { null } },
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
		val plays = compose.onAllNodes(hasContentDescription(context.getString(R.string.lbl_play)) and hasClickAction())
		compose.onNodeWithText("A very long introduction.", substring = true).assertDoesNotExist()
		repeat(3) { plays[it].assertIsDisplayed() }
		plays[0].assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
		compose.runOnIdle { assertEquals(movies.first().item.id, played) }
		val buttons = plays.fetchSemanticsNodes()
		assertEquals(3, buttons.size)
		// The focused button scales around its center.
		buttons.forEach { assertEquals(buttons.first().boundsInRoot.center.y, it.boundsInRoot.center.y, 1f) }
		val details = compose.onAllNodes(hasContentDescription(context.getString(R.string.cinema_details)) and hasClickAction())
		buttons.forEachIndexed { index, play ->
			val info = details[index].assertIsDisplayed().fetchSemanticsNode().boundsInRoot
			assertEquals(play.boundsInRoot.center.y, info.center.y, 1f)
			assertTrue(play.boundsInRoot.right < info.left)
			assertEquals(info.height, info.width, 1f)
		}
		plays[0].performKeyInput { pressKey(Key.DirectionRight) }
		details[0].assertIsDisplayed().assertIsFocused()
		details[0].performKeyInput { pressKey(Key.DirectionLeft) }
		plays[0].assertIsFocused()
	}

	@Test
	fun genreBackReturnsToScrolledTileWithoutMovingHeader() {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val genres = (10..69).map { "Genre $it" }
		val movie = BaseItemDto(id = UUID(0, 1), type = BaseItemKind.MOVIE, name = "Test", genres = genres)
		val index = GenreIndex(listOf(GenreTitle(movie)), CinemaMediaType.Movies, emptyList(), GenreOptions())
		compose.setContent {
			JellyfinTheme {
				CinemaHomeScreen(
					CinemaHomeState(view = CinemaView.Genres, loading = false, genres = index),
					CinemaHomeActions({}, {}, {}, {}, {}, {}, onRetryGenres = {}),
					{ null }, { null }, {}, {}, {}, quizContent = { _, _, _ -> },
				)
			}
		}
		val header = compose.onNode(hasText(context.getString(R.string.cinema_tab_all)) and hasClickAction())
		val headerBounds = header.fetchSemanticsNode().boundsInRoot
		val root = compose.onNodeWithText(context.resources.getQuantityString(R.plurals.genre_subcategories, 60, 60))
		root.performSemanticsAction(SemanticsActions.RequestFocus).performKeyInput { pressKey(Key.DirectionCenter) }
		compose.waitForIdle()
		compose.onAllNodes(hasScrollAction())[1].performScrollToNode(hasText(genres.last()))
		val tile = compose.onNodeWithText(genres.last())
		tile.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus)
		val bounds = tile.assertIsFocused().fetchSemanticsNode().boundsInRoot
		tile.performKeyInput { pressKey(Key.DirectionCenter) }
		compose.waitForIdle()
		compose.onNodeWithText(context.getString(R.string.genre_pick)).assertIsFocused()
		assertEquals(headerBounds, header.fetchSemanticsNode().boundsInRoot)
		InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
		compose.waitForIdle()
		assertEquals(bounds, tile.assertIsFocused().fetchSemanticsNode().boundsInRoot)
	}

	@Test
	fun sixCollectionsFillTheAvailableBentoArea() {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val film = GenreTitle(BaseItemDto(id = UUID(0, 1), type = BaseItemKind.MOVIE, name = "Film"))
		val boxes = (1L..6L).map { GenreCollection(UUID(1, it), "Box $it", setOf(film.id)) }
		val index = GenreIndex(listOf(film), CinemaMediaType.Movies, boxes, GenreOptions())
		compose.setContent {
			JellyfinTheme {
				GenreBrowser(
					CinemaHomeState(view = CinemaView.Genres, loading = false, genres = index),
					CinemaHomeActions({}, {}, {}, {}, {}, {}, onRetryGenres = {}),
					{ null }, remember { FocusRequester() },
				)
			}
		}
		compose.onNodeWithText(context.resources.getQuantityString(R.plurals.genre_subcategories, 6, 6))
			.performSemanticsAction(SemanticsActions.RequestFocus).performKeyInput { pressKey(Key.DirectionCenter) }
		compose.waitForIdle()
		val grid = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
		val tiles = boxes.map { compose.onNodeWithText(it.name).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
		val bottom = with(compose.density) { genrePadding.calculateBottomPadding().toPx() }
		assertEquals(grid.bottom - bottom, tiles.maxOf { it.bottom }, 2f)
		assertTrue(tiles.first().height > tiles.last().height * 2)
		assertTrue(tiles.last().top > tiles.first().top)
	}

	@Test
	fun topAndRandomPicksWithoutHistorySpanThePosterGrid() = checkHighlightWidths(false)

	@Test
	fun topAndLastWatchedSpanThePosterGrid() = checkHighlightWidths(true)

	private fun checkHighlightWidths(withHistory: Boolean) {
		val context = InstrumentationRegistry.getInstrumentation().targetContext
		val films = (1L..if (withHistory) 2L else 6L).map {
			val id = UUID(0, it)
			val data = if (withHistory && it == 1L) UserItemDataDto(
				playbackPositionTicks = 0L, playCount = 1, isFavorite = false, played = true, key = "1", itemId = id,
			) else null
			GenreTitle(BaseItemDto(id = id, type = BaseItemKind.MOVIE, name = "Film $it", userData = data))
		}
		val category = GenreCategory(GenreKey(GenreKind.Genre), "Drama", films, null)
		val index = GenreIndex(films, CinemaMediaType.Movies, emptyList(), GenreOptions())
		index.cardsFor(category)
		compose.setContent {
			JellyfinTheme {
				GenreDetail(
					category, category.name, CinemaHomeState(loading = false, genres = index),
					CinemaHomeActions({}, {}, {}, {}, {}, {}, onRetryGenres = {}),
					{ null }, remember { FocusRequester() }, columns = films.size,
				)
			}
		}
		val top = compose.onNodeWithText(context.getString(R.string.genre_pick)).fetchSemanticsNode().boundsInRoot
		val label = if (withHistory) R.string.genre_recent else R.string.genre_random
		val second = compose.onNodeWithText(context.getString(label)).fetchSemanticsNode().boundsInRoot
		val posters = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot }
			.filter { it.top >= top.bottom }
		assertEquals(films.size, posters.size)
		assertEquals(posters.minOf { it.left }, top.left, 1f)
		assertEquals(posters.maxOf { it.right }, second.right, 1f)
		assertEquals(top.width, second.width, 1f)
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
						quizContent = { _, _, _ -> },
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
		val genreTile = hasText(context.getString(R.string.cinema_tab_genres)) and
			hasText(context.resources.getQuantityString(R.plurals.genre_subcategories, 2, 2))
		compose.onNode(genreTile).performSemanticsAction(SemanticsActions.RequestFocus).performKeyInput { pressKey(Key.DirectionCenter) }
		compose.waitForIdle()
		waitForFocus("Drama")
		compose.onNodeWithText("Drama").performKeyInput { pressKey(Key.DirectionRight) }
		compose.onNodeWithText("Western").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
		compose.waitUntil(5_000) { compose.onAllNodes(hasText("Saga")).fetchSemanticsNodes().isNotEmpty() }
		waitForFocus(context.getString(R.string.genre_pick))
		val top = compose.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
		assertTrue(top.width > top.height)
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
		compose.waitForIdle()
		back()
		compose.waitForIdle()
		compose.onNode(genreTile).assertIsFocused()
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

