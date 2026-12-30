package org.jellyfin.androidtv.ui.cinema

import kotlinx.coroutines.flow.first
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.genresApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy

internal class RecommendationData(
	private val api: ApiClient,
	private val views: UserViewsRepository,
) {
	// With multiple movie libraries, restrict by type rather than choosing one arbitrarily.
	private suspend fun libraryId() = views.views.first()
		.singleOrNull { it.collectionType == CollectionType.MOVIES || it.collectionType == null }?.id

	suspend fun genres(): List<String> {
		val response by api.genresApi.getGenres(
			parentId = libraryId(),
			includeItemTypes = setOf(BaseItemKind.MOVIE),
			sortBy = setOf(ItemSortBy.SORT_NAME),
			enableImages = false,
			enableTotalRecordCount = false,
		)
		return response.items.mapNotNull { it.name?.takeIf(String::isNotBlank) }.distinct()
	}

	suspend fun query(state: RecommendationState, relaxed: List<RelaxedFilter>): List<BaseItemDto> {
		val duration = state.duration.takeUnless { RelaxedFilter.Duration in relaxed } ?: RecommendationDuration.Whatever
		val company = state.company ?: RecommendationCompany.Alone
		val response by api.itemsApi.getItems(
			parentId = libraryId(),
			includeItemTypes = setOf(BaseItemKind.MOVIE),
			collapseBoxSetItems = false,
			recursive = true,
			genres = state.selectedGenres.takeUnless { RelaxedFilter.Genre in relaxed }.orEmpty().toList(),
			years = state.era?.years.takeUnless { RelaxedFilter.Era in relaxed }?.toList().orEmpty(),
			maxOfficialRating = company.maxOfficialRating,
			sortBy = setOf(ItemSortBy.RANDOM),
			fields = setOf(ItemFields.GENRES),
			imageTypeLimit = 1,
			limit = 300,
			enableTotalRecordCount = false,
		)
		return response.items.filter {
			it.type == BaseItemKind.MOVIE && duration.matches(it.runtimeMinutes) && company.allows(it)
		}
	}
}
