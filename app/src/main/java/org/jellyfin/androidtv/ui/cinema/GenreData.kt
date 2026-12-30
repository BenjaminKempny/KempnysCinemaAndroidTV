package org.jellyfin.androidtv.ui.cinema

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import timber.log.Timber
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private suspend fun <T> ApiClient.genrePages(
	types: Set<BaseItemKind>,
	parent: UUID? = null,
	artwork: Boolean = false,
	fields: Set<ItemFields> = emptySet(),
	transform: (BaseItemDto) -> T,
): List<T> {
	val items = linkedMapOf<UUID, T>()
	var start = 0
	do {
		val page by itemsApi.getItems(
			parentId = parent,
			includeItemTypes = types,
			recursive = true,
			collapseBoxSetItems = false,
			sortBy = setOf(ItemSortBy.SORT_NAME),
			startIndex = start,
			limit = 300,
			enableTotalRecordCount = true,
			enableImages = artwork,
			imageTypeLimit = 3,
			enableUserData = artwork,
			fields = fields,
		)
		currentCoroutineContext().ensureActive()
		val previous = items.size
		for (item in page.items) if (item.type in types) items[item.id] = transform(item)
		start += page.items.size
		if (items.size == previous && start < page.totalRecordCount) throw IOException("Incomplete Jellyfin genre page at $start")
	} while (start < page.totalRecordCount)
	return items.values.toList()
}

internal suspend fun ApiClient.genreBoxSets(artwork: Boolean = false) =
	genrePages(setOf(BaseItemKind.BOX_SET), artwork = artwork) { it }

/** Owned by the home ViewModel; replaced, not reused, when the signed-in account changes. */
internal class GenreData(private val api: ApiClient, private val cache: CinemaCache?) {
	private val libraries = ConcurrentHashMap<Pair<UUID?, CinemaMediaType>, List<GenreTitle>>()
	private val boxLock = Mutex()
	private var boxes: List<BaseItemDto>? = null
	private val members = ConcurrentHashMap<Pair<UUID, CinemaMediaType>, GenreCollection>()
	private val matches = ConcurrentHashMap<Pair<UUID, CinemaMediaType>, Boolean>()
	private val restored = mutableSetOf<CinemaMediaType>()

	suspend fun library(parent: UUID?, type: CinemaMediaType): List<GenreTitle> {
		val key = "genres-$parent-$type"
		libraries[parent to type]?.let { return it }
		val titles = cache?.read<List<GenreTitle>>(key)
			?: api.genrePages(setOf(type.itemKind), parent, true, setOf(ItemFields.GENRES), ::GenreTitle)
				.also { cache?.write(key, it) }
		libraries[parent to type] = titles
		return titles
	}

	suspend fun boxSets(type: CinemaMediaType): List<BaseItemDto> = boxLock.withLock {
		if (restored.add(type)) {
			cache?.read<List<GenreCollection>>("members-$type")?.forEach { box ->
				members[box.id to type] = box
				matches[box.id to type] = box.members.isNotEmpty()
			}
		}
		boxes ?: api.genreBoxSets(artwork = true).also { boxes = it }
	}

	suspend fun contains(id: UUID, type: CinemaMediaType): Boolean {
		val key = id to type
		matches[key]?.let { return it }
		val result by api.itemsApi.getItems(
			parentId = id,
			includeItemTypes = setOf(type.itemKind),
			collapseBoxSetItems = false,
			recursive = true,
			limit = 1,
			enableImages = false,
			enableUserData = false,
			enableTotalRecordCount = false,
		)
		currentCoroutineContext().ensureActive()
		return result.items.any { it.type == type.itemKind }.also { matches[key] = it }
	}

	suspend fun collections(type: CinemaMediaType, options: GenreOptions): List<GenreCollection> = try {
		loadCollections(type, options)
	} catch (error: ApiClientException) {
		currentCoroutineContext().ensureActive()
		Timber.w(error, "Could not load collection index; showing ungrouped genre titles")
		emptyList()
	} catch (error: IOException) {
		currentCoroutineContext().ensureActive()
		Timber.w(error, "Incomplete collection index; showing ungrouped genre titles")
		emptyList()
	}

	private suspend fun loadCollections(type: CinemaMediaType, options: GenreOptions): List<GenreCollection> = coroutineScope {
		val sets = boxSets(type).filter { box ->
			val id = box.id.toString()
			matches[box.id to type] != false &&
				(id in options.categories || (type == CinemaMediaType.Movies && id !in options.ungrouped))
		}
		val missing = sets.any { (it.id to type) !in members.keys }
		val result = sets.chunked(4).flatMap { batch ->
			batch.map { box ->
				async {
					val key = box.id to type
					val membership = members[key] ?: run {
						val ids = api.genrePages(setOf(type.itemKind), box.id) { it.id }.toSet()
						matches[key] = ids.isNotEmpty()
						GenreCollection(box.id, box.cinemaTitle, ids).also { members[key] = it }
					}
					membership.copy(name = box.cinemaTitle, posterTag = box.imageTags?.get(ImageType.PRIMARY))
				}
			}.awaitAll()
		}
		if (missing) cache?.write("members-$type", result)
		result.filter { it.members.isNotEmpty() }
	}
}
