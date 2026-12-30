package org.jellyfin.androidtv.ui.cinema

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal suspend fun ApiClient.genrePages(
	types: Set<BaseItemKind>,
	parent: UUID? = null,
	artwork: Boolean = false,
	fields: Set<ItemFields> = emptySet(),
): List<BaseItemDto> {
	val items = linkedMapOf<UUID, BaseItemDto>()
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
		for (item in page.items) items[item.id] = item
		start += page.items.size
		if (items.size == previous && start < page.totalRecordCount) throw IOException("Incomplete Jellyfin genre page at $start")
	} while (start < page.totalRecordCount)
	return items.values.filter { it.type in types }
}

/** Owned by the home ViewModel; replaced, not reused, when the signed-in account changes. */
internal class GenreData(private val api: ApiClient) {
	private val libraries = ConcurrentHashMap<Pair<UUID?, CinemaMediaType>, List<BaseItemDto>>()
	private val boxes = ConcurrentHashMap<CinemaMediaType, List<GenreCollection>>()

	suspend fun library(parent: UUID?, type: CinemaMediaType): List<BaseItemDto> =
		libraries[parent to type] ?: api.genrePages(setOf(type.itemKind), parent, true, setOf(ItemFields.GENRES))
			.also { libraries[parent to type] = it }

	suspend fun collections(type: CinemaMediaType): List<GenreCollection> = boxes[type] ?: coroutineScope {
		val sets = api.genrePages(setOf(BaseItemKind.BOX_SET))
		sets.chunked(4).flatMap { batch ->
			batch.map { box ->
				async {
					val members = api.genrePages(setOf(type.itemKind), box.id)
					GenreCollection(box.id, box.cinemaTitle, members.mapTo(mutableSetOf()) { it.id })
				}
			}.awaitAll()
		}.filter { it.members.isNotEmpty() }.also { boxes[type] = it }
	}
}
