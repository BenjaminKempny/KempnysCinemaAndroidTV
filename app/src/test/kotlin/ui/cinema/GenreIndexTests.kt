package org.jellyfin.androidtv.ui.cinema

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID

class GenreIndexTests : FunSpec({
	fun movie(id: Long, year: Int?, vararg genres: String) = GenreTitle(BaseItemDto(
		id = UUID(0, id), type = BaseItemKind.MOVIE, name = "Film $id", productionYear = year,
		genres = genres.toList(), backdropImageTags = listOf("image$id"),
	))
	val a = movie(1, 2009, "Hidden", "Drama", "Drama").copy(runTimeTicks = 90L * 600_000_000, communityRating = 8f)
	val b = movie(2, 2000, "Drama").copy(runTimeTicks = a.runTimeTicks!! + 1, communityRating = 7.9f)
	val c = movie(3, 2010, "Comedy")
	val d = movie(4, null, "Comedy")
	val small = GenreCollection(UUID(1, 1), "Saga", setOf(a.id, b.id))
	val large = GenreCollection(UUID(1, 2), "Library", setOf(b.id, c.id, a.id))

	test("recently finished, top rated and random picks have separate roles and unique titles") {
		val recent = c.copy(userData = mockk {
			every { lastPlayedDate } returns java.time.LocalDateTime.of(2026, 1, 1, 0, 0)
			every { played } returns true
		})
		val category = GenreCategory(GenreKey(GenreKind.Genre), "Picks", listOf(b, recent, a), null)
		category.highlights.map { it.kind } shouldBe listOf(HighlightKind.Recent, HighlightKind.Top, HighlightKind.Random)
		category.highlights.map { it.item.id } shouldBe listOf(c.id, a.id, b.id)
		category.copy(titles = listOf(a, b)).highlights.map { it.kind } shouldBe listOf(HighlightKind.Top, HighlightKind.Random)
	}

	test("decades use the production year and visible categories alone reserve unique artwork") {
		val index = GenreIndex(listOf(a, b, c, d), CinemaMediaType.Movies, emptyList(), GenreOptions(hidden = setOf("Hidden")))
		val categories = index.categories
		val decades = index.sections.getValue(GenreSection.Decades)
		decades.map { it.name } shouldBe listOf("2010", "2000")
		decades[1].titles shouldBe listOf(a, b)
		index.sections.getValue(GenreSection.Genres).map { it.titles.size } shouldBe listOf(2, 2)
		categories.single { it.key.kind == GenreKind.Short }.titles shouldBe listOf(a)
		categories.single { it.key.kind == GenreKind.Rated }.titles shouldBe listOf(a, b)
		categories.map { requireNotNull(it.backdrop).item.id }.distinct().sorted() shouldBe listOf(a.id, b.id, c.id, d.id)
		val visible = GenreIndex(listOf(a.copy(communityRating = null, runTimeTicks = null)), CinemaMediaType.Movies,
			emptyList(), GenreOptions(sections = setOf(GenreSection.Genres), hidden = setOf("Hidden"))).categories.single()
		visible.name shouldBe "Drama"
		visible.backdrop?.item?.id shouldBe a.id
	}

	test("smallest set wins and one matching title brings all parts into the category in release order") {
		val index = GenreIndex(listOf(a, b, c, d), CinemaMediaType.Movies, listOf(large, small), GenreOptions())
		val drama = index.cardsFor(index.categories.single { it.name == "Drama" })
		drama.single() shouldBe GenreCard(small.id, "Saga", listOf(b, a))
		val comedy = index.cardsFor(index.categories.single { it.name == "Comedy" })
		comedy.map { it.id } shouldBe listOf(large.id, d.id)
		comedy.first().parts shouldBe listOf(b, a, c)
		comedy.first().years shouldBe "2000–2010"
		val solo = index.categories.single { it.key.kind == GenreKind.Rated }
		index.cardsFor(solo).map { it.id } shouldBe listOf(a.id, b.id)
	}

	test("ties use the collection name, stacks occupy the first matching title and singletons are ignored") {
		val zulu = small.copy(name = "Zulu")
		val alpha = large.copy(name = "Alpha", members = setOf(a.id, c.id), posterTag = "cover")
		val singleton = GenreCollection(UUID(1, 3), "Alone", setOf(a.id, UUID(0, 99)))
		val index = GenreIndex(listOf(d, c, b, a), CinemaMediaType.Movies, listOf(zulu, alpha, singleton), GenreOptions())
		val drama = index.cardsFor(index.categories.single { it.name == "Drama" })
		drama.map { it.id } shouldBe listOf(alpha.id, zulu.id)
		drama.first().boxSet().imageTags?.get(ImageType.PRIMARY) shouldBe "cover"
		val comedy = index.cardsFor(index.categories.single { it.name == "Comedy" })
		comedy.map { it.id } shouldBe listOf(alpha.id, d.id)
	}

	test("premiere date orders same-year releases even when the names sort in reverse") {
		val first = b.copy(productionYear = 2009, premiereDay = 14246)
		val second = a.copy(premiereDay = 14247)
		val index = GenreIndex(listOf(second, first), CinemaMediaType.Movies, listOf(small), GenreOptions())
		val stack = index.cardsFor(index.categories.single { it.name == "Drama" }).single()
		stack.parts shouldBe listOf(first, second)
		stack.years shouldBe "2009"
	}

	test("category sets never group, outside-library members disappear and disabled groups stay split") {
		val options = GenreOptions(categories = setOf(large.id.toString()), ungrouped = setOf(small.id.toString()))
		val index = GenreIndex(listOf(a, b), CinemaMediaType.Movies, listOf(large, small), options)
		val category = index.categories.single { it.key.kind == GenreKind.Curated }
		index.cardsFor(category).map { it.id } shouldBe listOf(a.id, b.id)
		index.sections.getValue(GenreSection.Collections).size shouldBe 2
		index.cardsFor(index.categories.single { it.name == "Drama" }).single().id shouldBe large.id
	}

	test("shows use the 30 minute boundary and curated lists never form stacks") {
		val shows = listOf(a, b, c).mapIndexed { i, item ->
			item.copy(type = BaseItemKind.SERIES, runTimeTicks = if (i == 2) null else 30L * 600_000_000 + i)
		}
		val index = GenreIndex(shows, CinemaMediaType.Shows, listOf(small, large), GenreOptions(categories = setOf(large.id.toString())))
		index.categories.single { it.key.kind == GenreKind.Short }.titles shouldBe shows.take(1)
		index.cardsFor(index.categories.single { it.key.kind == GenreKind.Curated }).size shouldBe 3
	}

	test("discover respects exact duration and rating boundaries and enabled categories") {
		for ((media, minutes) in listOf(CinemaMediaType.Movies to 120L, CinemaMediaType.Shows to 60L)) {
			val limit = minutes * 600_000_000L
			val titles = listOf(a.copy(runTimeTicks = limit, communityRating = 7.5f), b.copy(runTimeTicks = limit + 1, communityRating = 7.49f))
			val options = GenreOptions(sections = setOf(GenreSection.Discover), categories = setOf(small.id.toString()))
			val index = GenreIndex(titles, media, listOf(small), options)
			index.categories.map { it.key.kind } shouldBe listOf(GenreKind.Long, GenreKind.Rated, GenreKind.Curated)
			index.categories.take(2).map { it.titles.single().id } shouldBe listOf(b.id, a.id)
			GenreIndex(titles, media, emptyList(), options.copy(automatic = emptySet())).sections.isEmpty() shouldBe true
		}
	}

	test("recent additions keep the newest 30 in date order through card creation") {
		val titles = (1L..32L).map { movie(it, null).copy(added = java.time.LocalDateTime.of(2025, 1, 1, 0, 0).plusDays(it).toString()) }
		val index = GenreIndex(titles, CinemaMediaType.Movies, emptyList(), GenreOptions())
		index.cardsFor(index.categories.single()).map { it.id } shouldBe titles.takeLast(30).reversed().map { it.id }
	}

	test("all bands cover each cell exactly once, with a contiguous leading decade cluster") {
		for (columns in 4..10) for (n in 0..15) for (others in 0..35) {
			val counts = List(n) { if (it == n / 2) 99 else 1 }
			val bands = bentoLayout(columns, counts, others)
			val cells = bands.flatten()
			cells.map { it.index }.sorted() shouldBe (0 until n + others).toList()
			cells.filter { it.index < n }.map { it.index } shouldBe counts.indices.toList()
			if (n > 0) {
				val biggest = cells.single { it.index == n / 2 }
				biggest.height shouldBe 2
				(biggest.width >= 2) shouldBe true
			}
			for (band in bands) {
				val occupancy = IntArray(columns * band.maxOf { it.y + it.height })
				for (cell in band) {
					for (y in cell.y until cell.y + cell.height) for (x in cell.x until cell.x + cell.width) {
						occupancy[y * columns + x]++
					}
					if (cell.index < n && band.any { it.index >= n }) {
						(cell.x + cell.width <= columns / 2) shouldBe true
					}
				}
				occupancy.all { it == 1 } shouldBe true
			}
		}
	}
})
