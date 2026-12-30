package org.jellyfin.androidtv.ui.cinema

import androidx.lifecycle.ViewModelStore
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

class CinemaLibraryTests : FunSpec({
	val store = ViewModelStore()
	afterTest { store.clear() }

	test("genres page the catalog, box sets and members once and reuse them when preferences change") {
		val films = (1..3).map { libraryItem(it, BaseItemKind.MOVIE).copy(genres = listOf("Drama")) }
		val boxes = (4..5).map { libraryItem(it, BaseItemKind.BOX_SET) }
		val queries = ConcurrentLinkedQueue<Map<String, Any?>>()
		val api = LibraryTestApi { _, query ->
			if (query["limit"] != 300) return@LibraryTestApi libraryResponse(emptyList())
			queries.add(query)
			query["collapseBoxSetItems"] shouldBe false
			val source = when {
				query["includeItemTypes"] == setOf(BaseItemKind.BOX_SET) -> boxes
				query["parentId"] == boxes.first().id -> films.take(2)
				else -> films
			}
			libraryResponse(source.drop(query["startIndex"] as Int).take(1), source.size)
		}
		val vm = CinemaHomeViewModel(api, libraryViews())
		store.put("home", vm)
		vm.configureGenres("account", GenreOptions())
		vm.setView(CinemaView.Genres)
		val first = withTimeout(5_000) { vm.state.first { !it.loading }.genres!! }
		first.cardsFor(first.categories.single()).map { it.id } shouldBe listOf(films.last().id, boxes.first().id)
		queries.size shouldBe 10
		vm.configureGenres("account", GenreOptions(categories = setOf(boxes.last().id.toString())))
		val changed = withTimeout(5_000) { vm.state.first { !it.loading }.genres!! }
		changed.categories.size shouldBe 2
		queries.size shouldBe 10
	}

	test("empty tabs are cached and sorting reloads only the catalog") {
		val queries = ConcurrentLinkedQueue<Pair<String, Map<String, Any?>>>()
		val api = LibraryTestApi { path, query ->
			queries.add(path to query)
			libraryResponse(emptyList())
		}
		val vm = CinemaHomeViewModel(api, libraryViews())
		store.put("home", vm)
		withTimeout(5_000) { vm.state.first { !it.loading } }
		queries.size shouldBe 3
		listOf(CinemaView.Collections, CinemaView.Genres).forEach { view ->
			vm.setView(view)
			withTimeout(5_000) { vm.state.first { !it.loading } }
		}
		queries.size shouldBe 5
		CinemaView.entries.forEach { view ->
			vm.setView(view)
			vm.state.value.loading shouldBe false
		}
		queries.size shouldBe 5
		vm.setView(CinemaView.All)
		vm.setSort(CinemaSort.Year)
		withTimeout(5_000) { vm.state.first { !it.loading } }
		queries.size shouldBe 6
		queries.last().second["sortBy"] shouldBe setOf(ItemSortBy.PREMIERE_DATE)
		vm.refresh()
		withTimeout(5_000) { vm.state.first { !it.loading } }
		queries.size shouldBe 9
	}

	test("returning to a cached tab cancels an in-flight load without leaving a spinner") {
		val started = CompletableDeferred<Unit>()
		val release = CompletableDeferred<Unit>()
		val api = LibraryTestApi { _, query ->
			if (query["includeItemTypes"] == setOf(BaseItemKind.BOX_SET)) {
				started.complete(Unit)
				release.await()
			}
			libraryResponse(emptyList())
		}
		val vm = CinemaHomeViewModel(api, libraryViews())
		store.put("home", vm)
		withTimeout(5_000) { vm.state.first { !it.loading } }
		try {
			vm.setView(CinemaView.Collections)
			withTimeout(5_000) { started.await() }
			vm.state.value.loading shouldBe true
			vm.setView(CinemaView.All)
			vm.state.value.loading shouldBe false
			vm.state.value.loadedViews shouldBe setOf(CinemaView.All)
		} finally {
			release.complete(Unit)
		}
	}

	test("tab switching cancels pagination and allows it to restart") {
		val movies = (1..61).map { libraryItem(it, BaseItemKind.MOVIE) }
		val started = Channel<Unit>(Channel.UNLIMITED)
		val release = CompletableDeferred<Unit>()
		val api = LibraryTestApi { path, query ->
			when {
				query["startIndex"] == 60 -> {
					started.send(Unit)
					release.await()
					libraryResponse(movies.drop(60), movies.size)
				}
				path == "/UserItems/Resume" || query["includeItemTypes"] == setOf(BaseItemKind.BOX_SET) -> libraryResponse(emptyList())
				else -> libraryResponse(movies.take(60), movies.size)
			}
		}
		val vm = CinemaHomeViewModel(api, libraryViews())
		store.put("home", vm)
		withTimeout(5_000) { vm.state.first { !it.loading } }
		try {
			vm.loadNextCatalogPage()
			withTimeout(5_000) { started.receive() }
			vm.setView(CinemaView.Collections)
			withTimeout(5_000) { vm.state.first { !it.loading } }
			vm.setView(CinemaView.All)
			vm.state.value.catalogLoadingMore shouldBe false
			vm.loadNextCatalogPage()
			withTimeout(5_000) { started.receive() }
		} finally {
			release.complete(Unit)
		}
		withTimeout(5_000) { vm.state.first { it.catalog.size == 61 } }.catalog shouldBe movies
	}

	test("refresh invalidates collection membership including negative results") {
		val box = libraryItem(200, BaseItemKind.BOX_SET)
		val movie = libraryItem(1, BaseItemKind.MOVIE)
		val probes = ConcurrentLinkedQueue<Unit>()
		val api = LibraryTestApi { _, query ->
			when {
				query["includeItemTypes"] == setOf(BaseItemKind.BOX_SET) -> libraryResponse(listOf(box))
				query["parentId"] == box.id -> {
					probes.add(Unit)
					libraryResponse(if (probes.size == 1) emptyList() else listOf(movie))
				}
				else -> libraryResponse(emptyList())
			}
		}
		val vm = CinemaHomeViewModel(api, libraryViews())
		store.put("home", vm)
		withTimeout(5_000) { vm.state.first { !it.loading } }
		vm.setView(CinemaView.Collections)
		withTimeout(5_000) { vm.state.first { !it.loading } }.collections shouldBe emptyList()
		vm.refresh()
		withTimeout(5_000) { vm.state.first { !it.loading } }.collections shouldBe listOf(box)
		probes.size shouldBe 2
	}

	test("home starts independent requests in parallel") {
		val started = Channel<Unit>(Channel.UNLIMITED)
		val release = CompletableDeferred<Unit>()
		val api = LibraryTestApi { _, _ ->
			started.send(Unit)
			release.await()
			libraryResponse(emptyList())
		}
		val vm = CinemaHomeViewModel(api, libraryViews())
		store.put("home", vm)
		try {
			withTimeout(5_000) { repeat(3) { started.receive() } }
		} finally {
			release.complete(Unit)
		}
		withTimeout(5_000) { vm.state.first { !it.loading } }
	}

	test("all movies includes multiple libraries and every page without collapsing collections") {
		val movies = (1..125).map { libraryItem(it, BaseItemKind.MOVIE) }
		val collection = libraryItem(200, BaseItemKind.BOX_SET)
		val starts = ConcurrentLinkedQueue<Int>()
		val api = LibraryTestApi { path, query ->
			if (path == "/UserItems/Resume") {
				query["includeItemTypes"] shouldBe setOf(BaseItemKind.MOVIE)
				libraryResponse(emptyList())
			} else {
				query["parentId"] shouldBe null
				query["includeItemTypes"] shouldBe setOf(BaseItemKind.MOVIE)
				// Reproduce the server's user-configured collection grouping unless disabled.
				val source = if (query["collapseBoxSetItems"] == false) movies else listOf(collection, movies.first())
				val start = query["startIndex"] as? Int ?: 0
				if (query["sortBy"] == setOf(ItemSortBy.SORT_NAME)) starts.add(start)
				libraryResponse(source.drop(start).take(query["limit"] as? Int ?: source.size), source.size)
			}
		}
		val vm = CinemaHomeViewModel(api, libraryViews(
			libraryItem(300, BaseItemKind.COLLECTION_FOLDER).copy(collectionType = CollectionType.MOVIES),
			libraryItem(301, BaseItemKind.COLLECTION_FOLDER).copy(collectionType = CollectionType.MOVIES),
		))
		store.put("home", vm)
		withTimeout(5_000) { vm.state.first { !it.loading } }.catalog shouldBe movies.take(60)
		vm.loadNextCatalogPage()
		withTimeout(5_000) { vm.state.first { it.catalog.size == 120 } }
		vm.loadNextCatalogPage()
		val state = withTimeout(5_000) { vm.state.first { it.catalog.size == 125 } }
		state.catalog shouldBe movies
		state.catalogHasMore shouldBe false
		starts.toList() shouldBe listOf(0, 60, 120)
	}

	test("a mixed library is not lost when there is also a movie-only library") {
		val movie = libraryItem(1, BaseItemKind.MOVIE)
		val api = LibraryTestApi { _, query ->
			query["parentId"] shouldBe null
			libraryResponse(listOf(movie))
		}
		val vm = CinemaHomeViewModel(api, libraryViews(
			libraryItem(300, BaseItemKind.COLLECTION_FOLDER).copy(collectionType = CollectionType.MOVIES),
			libraryItem(301, BaseItemKind.COLLECTION_FOLDER),
		))
		store.put("home", vm)
		withTimeout(5_000) { vm.state.first { !it.loading } }.catalog shouldBe listOf(movie)
	}

	test("collection tabs include only collections with actual members of the selected kind") {
		val movie = libraryItem(1, BaseItemKind.MOVIE)
		val show = libraryItem(2, BaseItemKind.SERIES)
		val movieBox = libraryItem(200, BaseItemKind.BOX_SET)
		val showBox = libraryItem(201, BaseItemKind.BOX_SET)
		val mixedBox = libraryItem(202, BaseItemKind.BOX_SET)
		val members = mapOf(movieBox.id to listOf(movie), showBox.id to listOf(show), mixedBox.id to listOf(movie, show))
		val api = LibraryTestApi { _, query ->
			val types = query["includeItemTypes"] as? Collection<*>
			when {
				types == setOf(BaseItemKind.BOX_SET) -> libraryResponse(listOf(movieBox, showBox, mixedBox))
				query["parentId"] in members -> {
					query["collapseBoxSetItems"] shouldBe false
					query["limit"] shouldBe 1
					val matching = members[query["parentId"]].orEmpty().filter { it.type in types.orEmpty() }
					// A count alone must never admit a collection with no matching members.
					libraryResponse(matching.take(1), total = 999)
				}
				else -> libraryResponse(emptyList())
			}
		}
		val vm = CinemaHomeViewModel(api, libraryViews())
		store.put("home", vm)
		withTimeout(5_000) { vm.state.first { !it.loading } }
		vm.setView(CinemaView.Collections)
		withTimeout(5_000) { vm.state.first { !it.loading } }.collections shouldBe listOf(movieBox, mixedBox)
		vm.setMediaType(CinemaMediaType.Shows)
		withTimeout(5_000) { vm.state.first { !it.loading } }.collections shouldBe listOf(showBox, mixedBox)
	}

	CinemaMediaType.entries.forEach { mediaType ->
		test("$mediaType collection detail retains its filter after refresh and sorting") {
			val box = libraryItem(200, BaseItemKind.BOX_SET)
			val movie = libraryItem(1, BaseItemKind.MOVIE)
			val show = libraryItem(2, BaseItemKind.SERIES)
			val queries = Channel<Map<String, Any?>>(Channel.UNLIMITED)
			val api = LibraryTestApi { path, query ->
				if (path == "/Items/{itemId}") libraryResponse(box)
				else {
					queries.send(query)
					// Also guard the displayed children against unexpected server types.
					libraryResponse(listOf(movie, show, box))
				}
			}
			val vm = CinemaDetailViewModel(api)
			store.put("detail", vm)
			vm.load(box.id, mediaType)
			val expected = if (mediaType == CinemaMediaType.Movies) movie else show
			withTimeout(5_000) { vm.state.first { it.children.isNotEmpty() } }.children shouldBe listOf(expected)
			suspend fun assertFilter() {
				val query = withTimeout(5_000) { queries.receive() }
				query["parentId"] shouldBe box.id
				query["includeItemTypes"] shouldBe setOf(mediaType.itemKind)
				query["collapseBoxSetItems"] shouldBe false
			}
			assertFilter()
			vm.refresh()
			assertFilter()
			// Collections already default to Year; selecting it again correctly does no work.
			vm.setSort(CinemaSort.Name)
			assertFilter()
		}
	}

	test("collections opened without a media context still allow movies and series") {
		val box = libraryItem(200, BaseItemKind.BOX_SET)
		val members = listOf(libraryItem(1, BaseItemKind.MOVIE), libraryItem(2, BaseItemKind.SERIES))
		val api = LibraryTestApi { path, query ->
			if (path == "/Items/{itemId}") libraryResponse(box)
			else {
				query["includeItemTypes"] shouldBe setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)
				libraryResponse(members)
			}
		}
		val vm = CinemaDetailViewModel(api)
		store.put("detail", vm)
		vm.load(box.id)
		withTimeout(5_000) { vm.state.first { it.children.isNotEmpty() } }.children shouldBe members
	}
})

private fun libraryItem(id: Long, type: BaseItemKind) = BaseItemDto(id = UUID(0, id), type = type, name = "Item $id")
private fun libraryItem(id: Int, type: BaseItemKind) = libraryItem(id.toLong(), type)

private fun libraryViews(vararg libraries: BaseItemDto): UserViewsRepository = mockk {
	every { views } returns flowOf(libraries.toList())
}

private fun libraryResponse(items: List<BaseItemDto>, total: Int = items.size): RawResponse = RawResponse(
	Json.encodeToString(BaseItemDtoQueryResult(items = items, totalRecordCount = total, startIndex = 0)).encodeToByteArray(),
	200,
	emptyMap(),
)

private fun libraryResponse(item: BaseItemDto): RawResponse =
	RawResponse(Json.encodeToString(item).encodeToByteArray(), 200, emptyMap())

/** Exercise SDK parameter serialization without contacting or modifying a real server. */
private class LibraryTestApi(
	private val respond: suspend (String, Map<String, Any?>) -> RawResponse,
) : ApiClient() {
	override val baseUrl = "https://cinema.example"
	override val accessToken: String? = null
	override val clientInfo = ClientInfo("Cinema tests", "1")
	override val deviceInfo = DeviceInfo("tests", "Tests")
	override val httpClientOptions = HttpClientOptions()
	override val webSocket: SocketApi get() = error("No sockets in library tests")
	override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) = Unit
	override suspend fun request(
		method: HttpMethod,
		pathTemplate: String,
		pathParameters: Map<String, Any?>,
		queryParameters: Map<String, Any?>,
		requestBody: Any?,
	): RawResponse = respond(pathTemplate, queryParameters)
}

