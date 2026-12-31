package org.jellyfin.androidtv.ui.cinema

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SortOrder
import timber.log.Timber
import java.io.File
import java.util.UUID

/** The media type the cinema home is currently scoped to (web: `media` query param). */
enum class CinemaMediaType(val itemKind: BaseItemKind, val collectionType: CollectionType) {
	Movies(BaseItemKind.MOVIE, CollectionType.MOVIES),
	Shows(BaseItemKind.SERIES, CollectionType.TVSHOWS),
}

enum class CinemaView { All, Quiz, Collections, Genres }

/** Sort options offered by the catalog toolbar (web: `name` / `added` / `year`). */
enum class CinemaSort(val sortBy: ItemSortBy, val sortOrder: SortOrder) {
	Name(ItemSortBy.SORT_NAME, SortOrder.ASCENDING),
	Added(ItemSortBy.DATE_CREATED, SortOrder.DESCENDING),
	Year(ItemSortBy.PREMIERE_DATE, SortOrder.DESCENDING),
}

data class CinemaHomeState(
	val mediaType: CinemaMediaType = CinemaMediaType.Movies,
	val view: CinemaView = CinemaView.All,
	val showCollections: Boolean = true,
	val sort: CinemaSort = CinemaSort.Name,
	val loading: Boolean = true,
	val hero: List<CinemaHeroItem> = emptyList(),
	val continueWatching: List<BaseItemDto> = emptyList(),
	val catalog: List<BaseItemDto> = emptyList(),
	val catalogTotal: Int = 0,
	val catalogLoadingMore: Boolean = false,
	val collections: List<BaseItemDto> = emptyList(),
	val collectionOffset: Int = 0,
	val collectionsHaveMore: Boolean = false,
	val genres: GenreIndex? = null,
	val genreError: Boolean = false,
	val libraryId: UUID? = null,
	/** Explicit completion markers: an empty response is also a successfully loaded view. */
	val loadedViews: Set<CinemaView> = emptySet(),
	val spotlightLoaded: Boolean = false,
) {
	val catalogHasMore get() = catalog.size < catalogTotal
	val tabs get() = CinemaView.entries.filter {
		when (it) {
			CinemaView.Quiz -> mediaType == CinemaMediaType.Movies
			CinemaView.Collections -> showCollections
			else -> true
		}
	}
}

/**
 * Data layer for the cinema home screen. Mirrors the web queries in
 * `src/apps/modern/features/home/api.ts` and `librarySource.ts`.
 */
class CinemaHomeViewModel(
	private val api: ApiClient,
	private val userViewsRepository: UserViewsRepository,
	cacheDirectory: File? = null,
) : ViewModel() {
	private val itemsApi = api.itemsApi
	private val _state = MutableStateFlow(CinemaHomeState())
	val state: StateFlow<CinemaHomeState> = _state.asStateFlow()

	private var loadJob: Job? = null
	private var pageJob: Job? = null
	private var resumeJob: Job? = null
	private var cache = cacheDirectory?.let(::CinemaCache)
	private var genreData = GenreData(api, cache)
	private var genreAccount: String? = null
	private var genreOptions = GenreOptions()

	internal fun configureGenres(account: String?, options: GenreOptions) {
		if (account == genreAccount && genreOptions == options) return
		val switched = genreAccount != null && account != genreAccount
		val indexChanged = genreOptions.copy(showCollections = options.showCollections) != options
		genreAccount = account
		genreOptions = options
		if (switched) {
			cache = null
			genreData = GenreData(api, null)
			_state.value = CinemaHomeState(showCollections = options.showCollections)
			load()
			return
		}
		val leaveCollections = !options.showCollections && state.value.view == CinemaView.Collections
		_state.update {
			val updated = it.copy(
				view = if (leaveCollections) CinemaView.All else it.view,
				showCollections = options.showCollections,
			)
			if (indexChanged) updated.copy(genres = null, loadedViews = it.loadedViews - CinemaView.Genres) else updated
		}
		if (leaveCollections || (indexChanged && state.value.view == CinemaView.Genres)) load(force = false)
	}

	init {
		load(force = true)
	}

	fun setMediaType(mediaType: CinemaMediaType) {
		if (_state.value.mediaType == mediaType) return
		// Never show the previous media type's catalog or collections under the new heading.
		_state.update {
			CinemaHomeState(
				mediaType = mediaType, view = if (it.view == CinemaView.Quiz) CinemaView.All else it.view,
				sort = it.sort, showCollections = it.showCollections,
			)
		}
		load(force = true)
	}

	fun setView(view: CinemaView) {
		if (_state.value.view == view || view !in state.value.tabs) return
		_state.update { it.copy(view = view) }
		load(force = false)
	}

	fun setSort(sort: CinemaSort) {
		if (_state.value.sort == sort) return
		_state.update {
			it.copy(sort = sort, catalog = emptyList(), catalogTotal = 0, loadedViews = it.loadedViews - CinemaView.All)
		}
		load(force = false)
	}

	fun refresh() {
		genreData = GenreData(api, cache)
		load(force = true, invalidate = true)
	}

	/**
	 * Refreshes only the Continue Watching row. Called when returning from playback or a
	 * detail screen — a full reload would reset the scroll position and the focus memory
	 * (spec §2.7) and re-randomise the spotlight.
	 */
	fun refreshContinueWatching() {
		val snapshot = _state.value
		if (snapshot.view != CinemaView.All || !snapshot.spotlightLoaded) return

		resumeJob?.cancel()
		resumeJob = viewModelScope.launch(Dispatchers.IO) {
			try {
				val resume = loadContinueWatching(snapshot.libraryId, snapshot.mediaType)
				_state.update {
					ensureActive()
					if (it.mediaType == snapshot.mediaType && it.view == CinemaView.All && it.libraryId == snapshot.libraryId) {
						it.copy(continueWatching = resume)
					} else it
				}
			} catch (error: ApiClientException) {
				Timber.w(error, "Failed to refresh continue watching")
			}
		}
	}

	private fun load(force: Boolean = true, invalidate: Boolean = false) {
		loadJob?.cancel()
		pageJob?.cancel()
		resumeJob?.cancel()
		// Publish before launching IO: rapid tab switches must not see the old loading flag,
		// and cancelling pagination must not leave its spinner permanently enabled.
		_state.update {
			it.copy(
				loading = it.view != CinemaView.Quiz && (force || it.view !in it.loadedViews),
				catalogLoadingMore = false,
				loadedViews = if (force) emptySet() else it.loadedViews,
				spotlightLoaded = !force && it.spotlightLoaded,
			)
		}
		val snapshot = _state.value
		if (!snapshot.loading) return

		val data = genreData
		val options = genreOptions
		val disk = cache
		loadJob = viewModelScope.launch(Dispatchers.IO) {
			try {
				if (invalidate) disk?.invalidate()
				val libraryId = when {
					snapshot.view == CinemaView.Collections -> snapshot.libraryId
					CinemaView.Genres in snapshot.loadedViews || snapshot.spotlightLoaded -> snapshot.libraryId
					else -> resolveLibraryId(snapshot.mediaType)
				}

				// A newer load may have cancelled this job while requests were in flight;
				// without this the stale result would overwrite the fresh state.
				ensureActive()

				when (snapshot.view) {
					CinemaView.Quiz -> return@launch
					CinemaView.All -> {
						val needsHero = !snapshot.spotlightLoaded
						val needsCatalog = CinemaView.All !in snapshot.loadedViews
						val key = "home-$libraryId-${snapshot.mediaType}-${snapshot.sort}"
						if (!invalidate && needsHero && snapshot.catalog.isEmpty()) {
							disk?.read<HomePreview>(key)?.let { preview ->
								ensureActive()
								val hero = preview.hero.map { it.toHeroItem() }
								_state.update { it.copy(hero = hero, continueWatching = preview.resume, catalog = preview.catalog) }
							}
						}
						val heroItems = coroutineScope {
							val heroRequest = if (needsHero) async {
								val items = loadHero(libraryId, snapshot.mediaType)
								val hero = items.map { it.toHeroItem() }
								_state.update {
									ensureActive()
									it.copy(hero = hero)
								}
								items
							} else null
							if (needsHero) launch {
								val resume = loadContinueWatching(libraryId, snapshot.mediaType)
								_state.update {
									ensureActive()
									it.copy(continueWatching = resume)
								}
							}
							if (needsCatalog) launch {
								val page = loadCatalogPage(libraryId, snapshot, startIndex = 0)
								_state.update {
									ensureActive()
									it.copy(catalog = page.items, catalogTotal = page.total)
								}
							}
							heroRequest?.await()
						}
						ensureActive()

						_state.update {
							it.copy(
								loading = false,
								libraryId = libraryId,
								loadedViews = it.loadedViews + CinemaView.All,
								spotlightLoaded = true,
							)
						}
						if (heroItems != null && needsCatalog && disk != null) {
							val current = state.value
							ensureActive()
							disk.write(key, HomePreview(heroItems, current.continueWatching, current.catalog.take(CATALOG_PAGE_SIZE)))
						}
					}

					CinemaView.Collections -> {
						loadCollections(data, snapshot.mediaType, libraryId, 0)
					}

					CinemaView.Genres -> {
						val titles = data.library(libraryId, snapshot.mediaType)
						val preload = titles.isNotEmpty() && options.sections.isNotEmpty() &&
							(options.sections != setOf(GenreSection.Discover) || options.categories.isNotEmpty())
						val preview = GenreIndex(titles, snapshot.mediaType, emptyList(), options)
						if (preload) {
							ensureActive()
							_state.update { it.copy(libraryId = libraryId, genres = preview, genreError = false) }
						}
						val sets = if (preload) data.collections(snapshot.mediaType, options) else emptyList()
						val index = if (sets.isEmpty()) preview else GenreIndex(titles, snapshot.mediaType, sets, options)
						ensureActive()
						_state.update {
							it.copy(
								loading = false,
								libraryId = libraryId,
								genres = index,
								genreError = false,
								loadedViews = it.loadedViews + CinemaView.Genres,
							)
						}
					}
				}
			} catch (error: ApiClientException) {
				ensureActive()
				Timber.w(error, "Failed to load cinema home")
				_state.update { it.copy(loading = false, genreError = snapshot.view == CinemaView.Genres) }
			} catch (error: java.io.IOException) {
				ensureActive()
				Timber.w(error, "Failed to read cinema library")
				_state.update { it.copy(loading = false, genreError = snapshot.view == CinemaView.Genres) }
			}
		}
	}

	/** Infinite scroll — appends the next catalog page (web: `InfiniteScroll.tsx`). */
	fun loadNextCatalogPage() {
		val snapshot = _state.value
		if (snapshot.view == CinemaView.Collections && snapshot.collectionsHaveMore && !snapshot.loading) {
			val data = genreData
			_state.update { it.copy(loading = true) }
			pageJob = viewModelScope.launch(Dispatchers.IO) {
				loadCollections(data, snapshot.mediaType, snapshot.libraryId, snapshot.collectionOffset)
			}
			return
		}
		if (snapshot.loading || snapshot.view != CinemaView.All) return
		if (snapshot.catalogLoadingMore || !snapshot.catalogHasMore) return
		// State is published before the coroutine finishes. Checking Job.isActive here
		// can swallow the only load-more notification after a short first page.

		_state.update { it.copy(catalogLoadingMore = true) }
		pageJob = viewModelScope.launch(Dispatchers.IO) {
			try {
				val startIndex = snapshot.catalog.size
				val page = loadCatalogPage(snapshot.libraryId, snapshot, startIndex = startIndex)
				ensureActive()
				_state.update { current ->
					// A full reload may have replaced the catalog while this page was in
					// flight — appending then would corrupt the order, so drop the result.
					val stillValid = current.view == snapshot.view &&
						current.sort == snapshot.sort &&
						current.mediaType == snapshot.mediaType &&
						current.catalog.size == startIndex

					if (stillValid) {
						current.copy(
							catalog = current.catalog + page.items,
							catalogTotal = page.total,
							catalogLoadingMore = false,
						)
					} else {
						current.copy(catalogLoadingMore = false)
					}
				}
			} catch (error: ApiClientException) {
				Timber.w(error, "Failed to load next cinema catalog page")
				_state.update { it.copy(catalogLoadingMore = false) }
			}
		}
	}

	private suspend fun resolveLibraryId(mediaType: CinemaMediaType): UUID? = try {
		userViewsRepository.views.first()
			.filter { it.collectionType == mediaType.collectionType || it.collectionType == null }
			// With multiple matching (or mixed) libraries, query the user's entire
			// accessible catalog, filtered by item type, rather than just the first library.
			.singleOrNull()
			?.id
	} catch (error: ApiClientException) {
		Timber.w(error, "Failed to resolve library id")
		null
	}

	private suspend fun loadHero(libraryId: UUID?, mediaType: CinemaMediaType): List<BaseItemDto> {
		val result by itemsApi.getItems(
			parentId = libraryId,
			includeItemTypes = setOf(mediaType.itemKind),
			collapseBoxSetItems = false,
			recursive = true,
			sortBy = setOf(ItemSortBy.RANDOM),
			fields = setOf(ItemFields.GENRES, ItemFields.OVERVIEW),
			imageTypeLimit = 1,
			limit = HERO_LIMIT,
			enableTotalRecordCount = false,
		)

		return result.items
	}

	private suspend fun loadContinueWatching(libraryId: UUID?, mediaType: CinemaMediaType): List<BaseItemDto> = coroutineScope {
		val resumeDef = async {
			val result by itemsApi.getResumeItems(
				parentId = libraryId,
				includeItemTypes = setOf(if (mediaType == CinemaMediaType.Movies) BaseItemKind.MOVIE else BaseItemKind.EPISODE),
				limit = RESUME_LIMIT,
				fields = ItemRepository.browseFields,
				imageTypeLimit = 1,
				enableTotalRecordCount = false,
				mediaTypes = setOf(MediaType.VIDEO),
				excludeItemTypes = setOf(BaseItemKind.AUDIO_BOOK),
			)
			result.items
		}

		// Movies have no "next episode".
		if (mediaType == CinemaMediaType.Movies) return@coroutineScope resumeDef.await()

		// Next unwatched episode of series the user already started, so a finished
		// episode is followed by the next one even before it has been started.
		val nextUpDef = async {
			try {
				val result by api.tvShowsApi.getNextUp(
					parentId = libraryId,
					limit = RESUME_LIMIT,
					fields = ItemRepository.browseFields,
					imageTypeLimit = 1,
					enableTotalRecordCount = false,
					enableResumable = false,
					enableRewatching = false,
				)
				result.items
			} catch (error: ApiClientException) {
				Timber.w(error, "Failed to load next up episodes")
				emptyList()
			}
		}

		val resume = resumeDef.await()
		val nextUp = nextUpDef.await()

		// One entry per series; in-progress episodes take precedence.
		val seriesWithResume = resume.mapNotNull { it.seriesId }.toSet()
		(resume + nextUp.filter { it.seriesId == null || it.seriesId !in seriesWithResume })
			.distinctBy { it.id }
			.take(RESUME_LIMIT)
	}

	private data class Page(val items: List<BaseItemDto>, val total: Int)

	private suspend fun loadCatalogPage(
		libraryId: UUID?,
		snapshot: CinemaHomeState,
		startIndex: Int,
	): Page {
		val result by itemsApi.getItems(
			parentId = libraryId,
			includeItemTypes = setOf(snapshot.mediaType.itemKind),
			// Otherwise the server's GroupMoviesIntoBoxSets setting replaces movies
			// with collection tiles even though includeItemTypes contains only Movie.
			collapseBoxSetItems = false,
			recursive = true,
			sortBy = setOf(snapshot.sort.sortBy),
			sortOrder = setOf(snapshot.sort.sortOrder),
			imageTypeLimit = 1,
			startIndex = startIndex,
			limit = CATALOG_PAGE_SIZE,
		)

		return Page(result.items, result.totalRecordCount)
	}

	/**
	 * Box sets live in their own library, so they carry no hint about the media type they
	 * belong to. Each candidate is probed for members of the requested kind and only kept
	 * when it actually contains some — otherwise the movie collections would also show up
	 * under Shows.
	 */
	private suspend fun loadCollections(data: GenreData, mediaType: CinemaMediaType, libraryId: UUID?, start: Int) = coroutineScope {
		val boxes = data.boxSets(mediaType)
		var offset = start
		val matches = mutableListOf<BaseItemDto>()
		while (offset < boxes.size && matches.size < COLLECTION_PAGE_SIZE) {
			val end = minOf(offset + COLLECTION_PROBE_CHUNK, boxes.size)
			matches += boxes.subList(offset, end).map { box ->
				async {
					try {
						box.takeIf { data.contains(it.id, mediaType) }
					} catch (error: ApiClientException) {
						Timber.w(error, "Failed to probe collection %s", box.id)
						null
					}
				}
			}.awaitAll().filterNotNull()
			offset = end
		}
		ensureActive()
		_state.update {
			it.copy(
				loading = false,
				libraryId = libraryId,
				collections = if (start == 0) matches else it.collections + matches,
				collectionOffset = offset,
				collectionsHaveMore = offset < boxes.size,
				loadedViews = it.loadedViews + CinemaView.Collections,
			)
		}
	}

	/**
	 * Fetches the full item before navigating to playback, matching the web behaviour.
	 *
	 * The SDK reads and decodes the response body on the thread the coroutine resumes on.
	 * Called from the fragment's (main thread) lifecycle scope this used to throw a
	 * NetworkOnMainThreadException and crash the app when starting a Continue Watching item.
	 */
	suspend fun getFullItem(id: UUID): BaseItemDto? = withContext(Dispatchers.IO) {
		try {
			val item by api.userLibraryApi.getItem(itemId = id)
			item
		} catch (error: ApiClientException) {
			Timber.w(error, "Failed to load item %s", id)
			null
		}
	}

	fun posterUrl(item: BaseItemDto): String? = item.cinemaPosterUrl(api, POSTER_IMAGE_WIDTH)

	fun thumbUrl(item: BaseItemDto): String? = item.cinemaThumbUrl(api, THUMB_IMAGE_WIDTH)

	/** Hero uses the backdrop and only falls back to the poster when none is available. */
	private fun heroBackdropUrl(item: BaseItemDto): String? =
		item.cinemaBackdropUrl(api, HERO_IMAGE_WIDTH)

	private fun BaseItemDto.toHeroItem(): CinemaHeroItem {
		val meta = buildList {
			cinemaYearLabel?.let(::add)
			// Series report the runtime of a single episode, which would be misleading here.
			if (type != BaseItemKind.SERIES) runTimeTicks?.takeIf { it > 0L }?.let { add(formatCinemaRuntime(it)) }
			communityRating?.let { add("★ %.1f".format(it)) }
			if (type != BaseItemKind.SERIES) {
				cinemaEndTime(runTimeTicks, userData?.playbackPositionTicks)?.let { add(it) }
			}
		}

		return CinemaHeroItem(
			id = id,
			title = name.orEmpty(),
			overview = overview,
			backdropUrl = heroBackdropUrl(this),
			tags = genres.orEmpty().take(HERO_TAG_LIMIT),
			meta = meta,
			officialRating = officialRating,
			resumable = (userData?.playbackPositionTicks ?: 0L) > 0L,
		)
	}

	private companion object {
		const val HERO_LIMIT = 8
		const val HERO_TAG_LIMIT = 3
		const val RESUME_LIMIT = 20
		const val CATALOG_PAGE_SIZE = 60
		const val COLLECTION_PAGE_SIZE = 24
		const val COLLECTION_PROBE_CHUNK = 8
		const val POSTER_IMAGE_WIDTH = 360
		const val THUMB_IMAGE_WIDTH = 520
		const val HERO_IMAGE_WIDTH = 1600
	}
}

/** Playback progress of an item as a 0..1 fraction, or `null` when it was never started. */
val BaseItemDto.cinemaProgress: Float?
	get() {
		val position = userData?.playbackPositionTicks ?: return null
		val total = runTimeTicks ?: return null
		if (position <= 0L || total <= 0L) return null
		return (position.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
	}

/** Card subtitle: episodes render as `S1 E2 / Title`, everything else shows the year. */
val BaseItemDto.cinemaSubtitle: String?
	get() = when (type) {
		BaseItemKind.EPISODE -> buildString {
			parentIndexNumber?.let { append("S").append(it) }
			indexNumber?.let {
				if (isNotEmpty()) append(" ")
				append("E").append(it)
			}
			name?.takeIf { it.isNotBlank() }?.let {
				if (isNotEmpty()) append(" / ")
				append(it)
			}
		}.takeIf { it.isNotBlank() }

		else -> productionYear?.toString()
	}

/** Card title: episodes show the series name, everything else its own name. */
val BaseItemDto.cinemaTitle: String
	get() = when (type) {
		BaseItemKind.EPISODE -> seriesName ?: name.orEmpty()
		else -> name.orEmpty()
	}
