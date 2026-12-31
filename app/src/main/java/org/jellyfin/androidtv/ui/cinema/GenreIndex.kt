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
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class GenreOptions(
	val showCollections: Boolean = true,
	val sections: Set<GenreSection> = GenreSection.entries.toSet(),
	val automatic: Set<GenreKind> = automaticGenres.toSet(),
	val hidden: Set<String> = emptySet(),
	val categories: Set<String> = emptySet(),
	val ungrouped: Set<String> = emptySet(),
	val excludedCollections: Set<String> = emptySet(),
) {
	fun needsBox(id: String): Boolean =
		(GenreSection.Collections in sections && id !in excludedCollections) ||
			(GenreSection.Discover in sections && id in categories) ||
			((GenreSection.Genres in sections || GenreSection.Decades in sections) && id !in ungrouped)
}

@Serializable
internal data class GenreCollection(val id: UUID, val name: String, val members: Set<UUID>, val posterTag: String? = null)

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
	val premiereDay: Long? = null,
	val added: String? = null,
) {
	constructor(item: BaseItemDto) : this(
		item.id, item.type, item.cinemaTitle, item.productionYear ?: item.premiereDate?.year, item.runTimeTicks, item.communityRating,
		item.genres, item.userData, item.imageTags, item.backdropImageTags, item.parentPrimaryImageItemId,
		item.parentPrimaryImageTag, item.parentThumbItemId, item.parentThumbImageTag, item.parentBackdropItemId,
		item.parentBackdropImageTags, item.seriesId, item.seriesPrimaryImageTag, item.seriesThumbImageTag,
		item.premiereDate?.toLocalDate()?.toEpochDay(),
		item.dateCreated?.toString(),
	)

	val releaseDay: Long
		get() = premiereDay ?: productionYear?.takeIf { it in 1..9999 }?.let { LocalDate.of(it, 1, 1).toEpochDay() } ?: Long.MAX_VALUE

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
internal enum class GenreSection { Genres, Decades, Collections, Discover }
internal enum class GenreKind(val section: GenreSection) {
	Genre(GenreSection.Genres), Decade(GenreSection.Decades), Collection(GenreSection.Collections),
	Short(GenreSection.Discover), Long(GenreSection.Discover), Rated(GenreSection.Discover),
	Added(GenreSection.Discover), Curated(GenreSection.Discover),
}
internal val automaticGenres = listOf(GenreKind.Short, GenreKind.Long, GenreKind.Rated, GenreKind.Added)
internal data class GenreKey(val kind: GenreKind, val value: String = "") {
	val id = "${kind.name}:$value"
}
internal data class GenreBackdrop(val item: GenreTitle, val index: Int)
internal enum class HighlightKind { Recent, Top, Random }
internal data class GenreHighlight(val kind: HighlightKind, val item: GenreTitle)
internal data class GenreCategory(
	val key: GenreKey,
	val name: String,
	val titles: List<GenreTitle>,
	val backdrop: GenreBackdrop?,
) {
	val highlights by lazy { buildHighlights() }

	private fun buildHighlights() = buildList {
		val recent = if (titles.size == 1) null else titles.asSequence()
			.filter { it.userData?.lastPlayedDate != null || it.startedProgress != null || it.userData?.played == true }
			.maxByOrNull { it.userData?.lastPlayedDate ?: LocalDateTime.MIN }
		if (recent != null) add(GenreHighlight(HighlightKind.Recent, recent))
		val top = titles.asSequence().filter { it.id != recent?.id }.maxByOrNull { it.communityRating ?: 0f }
		if (top != null) add(GenreHighlight(HighlightKind.Top, top))
		val random = titles.filter { it.id != recent?.id && it.id != top?.id }.randomOrNull()
		if (random != null) add(GenreHighlight(HighlightKind.Random, random))
	}
}

internal val GenreTitle.startedProgress: Float?
	get() {
		val position = userData?.playbackPositionTicks ?: return null
		val duration = runTimeTicks ?: return null
		if (position <= 0 || position >= duration || userData.played == true) return null
		return (position.toDouble() / duration).toFloat()
	}

internal data class GenreCard(val id: UUID, val title: String, val parts: List<GenreTitle>, val posterTag: String? = null) {
	val isStack get() = parts.size > 1

	fun boxSet() = BaseItemDto(
		id = id, type = BaseItemKind.BOX_SET, name = title,
		imageTags = posterTag?.let { mapOf(ImageType.PRIMARY to it) },
	)

	val years: String?
		get() {
			val years = parts.mapNotNull { it.productionYear?.takeIf { year -> year > 0 } }
			val first = years.minOrNull() ?: return null
			val last = years.max()
			return if (first == last) "$first" else "$first–$last"
		}
}

class GenreIndex internal constructor(
	titles: List<GenreTitle>,
	media: CinemaMediaType,
	collections: List<GenreCollection>,
	options: GenreOptions,
) {
	internal val categories: List<GenreCategory>
	internal val sections: Map<GenreSection, List<GenreCategory>>
	internal val covers: Map<GenreSection, GenreBackdrop?>
	private val owners = mutableMapOf<UUID, GenreCard>()
	private val cards = ConcurrentHashMap<GenreKey, List<GenreCard>>()

	init {
		val buckets = linkedMapOf<GenreKey, MutableList<GenreTitle>>()
		val names = mutableMapOf<GenreKey, String>()
		val byId = titles.associateBy { it.id }
		val shortLimit = (if (media == CinemaMediaType.Movies) 90L else 30L) * 600_000_000L
		val longLimit = (if (media == CinemaMediaType.Movies) 120L else 60L) * 600_000_000L
		for (item in byId.values) {
			fun add(key: GenreKey) {
				if (key.kind.section !in options.sections) return
				if (key.kind.section == GenreSection.Discover && key.kind !in options.automatic) return
				buckets.getOrPut(key) { mutableListOf() }.add(item)
			}
			for (genre in item.genres.orEmpty().distinct()) {
				if (genre.isNotBlank() && genre !in options.hidden) add(GenreKey(GenreKind.Genre, genre))
			}
			val year = item.productionYear
			if (year != null && year > 0) add(GenreKey(GenreKind.Decade, (year / 10 * 10).toString()))
			if ((item.runTimeTicks ?: 0L) in 1L..shortLimit) add(GenreKey(GenreKind.Short))
			if ((item.runTimeTicks ?: 0L) > longLimit) add(GenreKey(GenreKind.Long))
			if ((item.communityRating ?: 0f) >= 7.5f) add(GenreKey(GenreKind.Rated))
		}
		if (GenreSection.Discover in options.sections && GenreKind.Added in options.automatic) {
			val recent = byId.values.filter { it.added != null }.sortedByDescending { it.added }.take(30)
			if (recent.isNotEmpty()) buckets[GenreKey(GenreKind.Added)] = recent.toMutableList()
		}
		val stacks = mutableListOf<GenreCard>()
		for (box in collections) {
			val id = box.id.toString()
			val members = box.members.mapNotNullTo(mutableListOf()) { byId[it] }
			if (members.isEmpty()) continue
			fun addBox(kind: GenreKind) {
				if (kind.section !in options.sections) return
				val key = GenreKey(kind, id)
				names[key] = box.name
				buckets[key] = members
			}
			if (id !in options.excludedCollections) addBox(GenreKind.Collection)
			if (id in options.categories) addBox(GenreKind.Curated)
			if (id !in options.ungrouped && members.size >= 2) {
				members.sortWith(compareBy({ it.releaseDay }, { it.cinemaTitle }, { it.id }))
				stacks += GenreCard(box.id, box.name, members, box.posterTag)
			}
		}
		stacks.sortWith(compareBy<GenreCard> { it.parts.size }.thenBy(Collator.getInstance()) { it.title }.thenBy { it.id })
		for (stack in stacks) for (part in stack.parts) owners.putIfAbsent(part.id, stack)

		// Give categories with few alternatives first pick, independently of display rank.
		val used = mutableSetOf<String>()
		val result = buckets.entries.sortedBy { it.value.size }.map { (key, items) ->
			val art = items.firstNotNullOfOrNull { item ->
				val index = item.backdropImageTags.orEmpty().indexOfFirst { it.isNotBlank() && used.add(it) }
				if (index >= 0) GenreBackdrop(item, index) else null
			}
			val fallback = items.firstOrNull { !it.backdropImageTags.isNullOrEmpty() }
			GenreCategory(key, names[key] ?: key.value, items, art ?: fallback?.let { GenreBackdrop(it, 0) })
		}
		val collator = Collator.getInstance()
		val grouped = result.groupBy { it.key.kind.section }
		sections = GenreSection.entries.filter { it in grouped }.associateWith { section ->
			val items = grouped.getValue(section)
			when (section) {
				GenreSection.Decades -> items.sortedByDescending { it.key.value.toInt() }
				GenreSection.Genres -> items.sortedWith(compareByDescending<GenreCategory> { it.titles.size }.thenBy(collator) { it.name })
				else -> items.sortedWith(compareBy<GenreCategory> { it.key.kind }.thenBy(collator) { it.name })
			}
		}
		categories = sections.values.flatten()
		val featured = mutableSetOf<UUID>()
		covers = sections.mapValues { (_, items) ->
			val candidates = items.asSequence().flatMap { it.titles.asSequence() }
			val item = candidates.firstOrNull { !it.backdropImageTags.isNullOrEmpty() && featured.add(it.id) }
				?: candidates.firstOrNull { !it.backdropImageTags.isNullOrEmpty() }
			item?.let { GenreBackdrop(it, 0) }
		}
	}

	internal fun cachedCards(category: GenreCategory) = cards[category.key]

	internal fun cardsFor(category: GenreCategory): List<GenreCard> = cards.getOrPut(category.key) {
		val collator = Collator.getInstance()
		val seen = mutableSetOf<UUID>()
		buildList {
			val sorted = if (category.key.kind == GenreKind.Added) category.titles
			else category.titles.sortedWith(compareBy(collator) { it.cinemaTitle })
			val group = category.key.kind == GenreKind.Genre || category.key.kind == GenreKind.Decade
			for (item in sorted) {
				val stack = if (group) owners[item.id] else null
				if (stack == null) add(GenreCard(item.id, item.cinemaTitle, listOf(item)))
				else if (seen.add(stack.id)) add(stack)
			}
		}
	}
}
