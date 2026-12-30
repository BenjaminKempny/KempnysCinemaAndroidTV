@file:UseSerializers(UUIDSerializer::class)

package org.jellyfin.androidtv.ui.cinema

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import java.text.Collator
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class GenreOptions(
	val decades: Boolean = true,
	val hidden: Set<String> = emptySet(),
	val categories: Set<String> = emptySet(),
	val ungrouped: Set<String> = emptySet(),
)

@Serializable
internal data class GenreCollection(val id: UUID, val name: String, val members: Set<UUID>)

/** Only keep browsing fields for the whole library. Rebuild an SDK item for visible cards. */
@Serializable
internal data class GenreTitle(
	val id: UUID,
	val type: BaseItemKind,
	val cinemaTitle: String,
	val productionYear: Int?,
	val runTimeTicks: Long?,
	val communityRating: Float?,
	val genres: List<String>?,
	val userData: UserItemDataDto?,
	val imageTags: Map<ImageType, String>?,
	val backdropImageTags: List<String>?,
	val parentPrimaryImageItemId: UUID?,
	val parentPrimaryImageTag: String?,
	val parentThumbItemId: UUID?,
	val parentThumbImageTag: String?,
	val parentBackdropItemId: UUID?,
	val parentBackdropImageTags: List<String>?,
	val seriesId: UUID?,
	val seriesPrimaryImageTag: String?,
	val seriesThumbImageTag: String?,
) {
	constructor(item: BaseItemDto) : this(
		item.id, item.type, item.cinemaTitle, item.productionYear, item.runTimeTicks, item.communityRating,
		item.genres, item.userData, item.imageTags, item.backdropImageTags, item.parentPrimaryImageItemId,
		item.parentPrimaryImageTag, item.parentThumbItemId, item.parentThumbImageTag, item.parentBackdropItemId,
		item.parentBackdropImageTags, item.seriesId, item.seriesPrimaryImageTag, item.seriesThumbImageTag,
	)

	fun asItem() = BaseItemDto(
		id = id, type = type, name = cinemaTitle, productionYear = productionYear, runTimeTicks = runTimeTicks,
		communityRating = communityRating, genres = genres, userData = userData, imageTags = imageTags,
		backdropImageTags = backdropImageTags, parentPrimaryImageItemId = parentPrimaryImageItemId,
		parentPrimaryImageTag = parentPrimaryImageTag, parentThumbItemId = parentThumbItemId,
		parentThumbImageTag = parentThumbImageTag, parentBackdropItemId = parentBackdropItemId,
		parentBackdropImageTags = parentBackdropImageTags, seriesId = seriesId,
		seriesPrimaryImageTag = seriesPrimaryImageTag, seriesThumbImageTag = seriesThumbImageTag,
	)
}
internal enum class GenreKind { Genre, Decade, Collection, Short, Rated }
internal data class GenreKey(val kind: GenreKind, val value: String = "") {
	val id = "${kind.name}:$value"
}
internal data class GenreBackdrop(val item: GenreTitle, val index: Int)
internal data class GenreCategory(
	val key: GenreKey,
	val name: String,
	val titles: List<GenreTitle>,
	val backdrop: GenreBackdrop?,
) {
	val highlights: List<GenreTitle>

	init {
		val resume = titles.asSequence().filter { it.startedProgress != null }
			.maxWithOrNull(compareBy { it.userData?.lastPlayedDate })
		val tip = titles.asSequence().filter { it.id != resume?.id }.maxByOrNull { it.communityRating ?: 0f }
		highlights = listOfNotNull(resume, tip)
	}
}

internal val GenreTitle.startedProgress: Float?
	get() {
		val position = userData?.playbackPositionTicks ?: return null
		val duration = runTimeTicks ?: return null
		if (position <= 0 || position >= duration || userData.played == true) return null
		return (position.toDouble() / duration).toFloat()
	}

internal data class GenreCard(val id: UUID, val title: String, val parts: List<GenreTitle>)

class GenreIndex internal constructor(
	titles: List<GenreTitle>,
	media: CinemaMediaType,
	collections: List<GenreCollection>,
	options: GenreOptions,
) {
	internal val categories: List<GenreCategory>
	private val owners = mutableMapOf<UUID, GenreCollection>()
	private val cards = ConcurrentHashMap<GenreKey, List<GenreCard>>()

	init {
		val buckets = linkedMapOf<GenreKey, MutableList<GenreTitle>>()
		val names = mutableMapOf<GenreKey, String>()
		val byId = titles.associateBy { it.id }
		val shortLimit = (if (media == CinemaMediaType.Movies) 90L else 30L) * 600_000_000L
		for (item in byId.values) {
			fun add(key: GenreKey) {
				buckets.getOrPut(key) { mutableListOf() }.add(item)
			}
			for (genre in item.genres.orEmpty().distinct()) {
				if (genre.isNotBlank() && genre !in options.hidden) add(GenreKey(GenreKind.Genre, genre))
			}
			val year = item.productionYear
			if (options.decades && year != null && year > 0) add(GenreKey(GenreKind.Decade, (year / 10 * 10).toString()))
			if ((item.runTimeTicks ?: 0L) in 1L..shortLimit) add(GenreKey(GenreKind.Short))
			if ((item.communityRating ?: 0f) >= 8f) add(GenreKey(GenreKind.Rated))
		}
		for (box in collections.sortedWith(compareBy({ it.members.size }, { it.id }))) {
			val id = box.id.toString()
			if (id in options.categories) {
				val members = box.members.mapNotNullTo(mutableListOf()) { byId[it] }
				if (members.isEmpty()) continue
				val key = GenreKey(GenreKind.Collection, id)
				names[key] = box.name
				buckets[key] = members
			} else if (media == CinemaMediaType.Movies && id !in options.ungrouped) {
				for (member in box.members) owners.putIfAbsent(member, box)
			}
		}

		// Give categories with few alternatives first pick, independently of display rank.
		val used = mutableSetOf<String>()
		val result = buckets.entries.sortedBy { it.value.size }.map { (key, items) ->
			val art = items.firstNotNullOfOrNull { item ->
				val index = item.backdropImageTags.orEmpty().indexOfFirst { it.isNotBlank() && used.add(it) }
				if (index >= 0) GenreBackdrop(item, index) else null
			}
			GenreCategory(key, names[key] ?: key.value, items, art)
		}
		val (decades, other) = result.partition { it.key.kind == GenreKind.Decade }
		categories = decades.sortedByDescending { it.key.value.toInt() } +
			other.sortedWith(compareByDescending<GenreCategory> { it.titles.size }.thenBy { it.name })
	}

	internal fun cachedCards(category: GenreCategory) = cards[category.key]

	internal fun cardsFor(category: GenreCategory): List<GenreCard> = cards.getOrPut(category.key) {
		val collator = Collator.getInstance()
		// Hash the ID, not the collection's entire member set, for each title.
		category.titles.groupBy { owners[it.id]?.id }.flatMap { (ownerId, items) ->
			if (ownerId == null || items.size < 2) {
				items.map { GenreCard(it.id, it.cinemaTitle, listOf(it)) }
			} else {
				val owner = owners.getValue(items.first().id)
				val parts = items.sortedWith(compareBy({ it.productionYear ?: Int.MAX_VALUE }, { it.cinemaTitle }))
				listOf(GenreCard(owner.id, owner.name, parts))
			}
		}.sortedWith { a, b -> collator.compare(a.title, b.title) }
	}
}
