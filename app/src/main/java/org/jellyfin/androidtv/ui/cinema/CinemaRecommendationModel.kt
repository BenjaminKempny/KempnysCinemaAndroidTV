package org.jellyfin.androidtv.ui.cinema

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.time.Year
import java.util.UUID
import kotlin.math.abs
import kotlin.random.Random

/**
 * The four quiz questions (mood, company, duration, era) followed by the shuffle animation and
 * the result. [Genres] is the optional "pick genres yourself" detour of the mood question.
 */
enum class RecommendationStep { Mood, Genres, Company, Duration, Era, Loading, Result, Empty, Error }

/** `true` when the (server language specific) genre name contains one of the [keywords]. */
private fun genreMatches(genre: String, keywords: List<String>): Boolean {
	val name = genre.lowercase()
	return keywords.any { it in name }
}

private fun BaseItemDto.hasGenreLike(keywords: List<String>): Boolean =
	keywords.isNotEmpty() && genres.orEmpty().any { genreMatches(it, keywords) }

/**
 * Question 1: a mood instead of a raw genre list. Every mood maps to the genres of the library
 * via keywords, so it works with English and German genre names alike.
 */
enum class RecommendationMood(
	@StringRes val label: Int,
	@StringRes val hint: Int,
	val emoji: String,
	private val keywords: List<String>,
) {
	Laugh(R.string.reco_mood_laugh, R.string.reco_mood_laugh_hint, "😂", listOf("kom", "comed")),
	Thrill(R.string.reco_mood_thrill, R.string.reco_mood_thrill_hint, "😱", listOf("thrill", "krimi", "crime", "myster")),
	Scare(R.string.reco_mood_scare, R.string.reco_mood_scare_hint, "👻", listOf("horror")),
	Action(R.string.reco_mood_action, R.string.reco_mood_action_hint, "💥", listOf("action", "abenteuer", "advent")),
	Wonder(R.string.reco_mood_wonder, R.string.reco_mood_wonder_hint, "🌌", listOf("science", "sci-fi", "fantasy")),
	Feel(R.string.reco_mood_feel, R.string.reco_mood_feel_hint, "🥹", listOf("drama", "roman", "liebe")),
	Learn(R.string.reco_mood_learn, R.string.reco_mood_learn_hint, "📚", listOf("dokument", "documentary", "histor", "biogra"));

	/** The library genres that belong to this mood. */
	fun genresIn(available: List<String>): Set<String> =
		available.filter { genreMatches(it, keywords) }.toSet()
}

/**
 * Question 2: who is watching. Steers the weighting towards fitting genres; [Kids] additionally
 * applies a hard age limit that is never relaxed.
 */
enum class RecommendationCompany(
	@StringRes val label: Int,
	@StringRes val hint: Int,
	val emoji: String,
	private val boost: List<String>,
	private val avoid: List<String> = emptyList(),
	val maxOfficialRating: String? = null,
) {
	Alone(R.string.reco_company_alone, R.string.reco_company_alone_hint, "🧑", emptyList()),
	Couple(R.string.reco_company_couple, R.string.reco_company_couple_hint, "💑", listOf("roman", "liebe", "kom", "comed", "drama")),
	Friends(R.string.reco_company_friends, R.string.reco_company_friends_hint, "🍻", listOf("kom", "comed", "action", "horror", "abenteuer", "advent")),
	Kids(
		R.string.reco_company_kids,
		R.string.reco_company_kids_hint,
		"🧒",
		boost = listOf("famil", "anim", "kinder", "kids", "zeichentrick"),
		avoid = listOf("horror", "thrill", "erot", "krimi", "crime", "krieg", "war"),
		maxOfficialRating = "PG",
	);

	fun allows(item: BaseItemDto): Boolean = !item.hasGenreLike(avoid)

	/** 0..1: how well the movie fits the audience; neutral when there is no preference. */
	fun fit(item: BaseItemDto): Double = when {
		boost.isEmpty() -> 0.5
		item.hasGenreLike(boost) -> 1.0
		else -> 0.3
	}
}

/** Question 3. Movies without a known runtime are kept but ranked lower. */
enum class RecommendationDuration(
	@StringRes val label: Int,
	@StringRes val hint: Int,
	val emoji: String,
	private val minMinutes: Int?,
	private val maxMinutes: Int?,
) {
	Quick(R.string.reco_duration_short, R.string.reco_duration_short_hint, "⚡", null, 89),
	Normal(R.string.reco_duration_normal, R.string.reco_duration_normal_hint, "🍿", 90, 120),
	Epic(R.string.reco_duration_long, R.string.reco_duration_long_hint, "🛋️", 121, null),
	Whatever(R.string.reco_any, R.string.reco_any_hint, "🤷", null, null);

	fun matches(minutes: Int?): Boolean {
		if (this == Whatever || minutes == null) return true
		if (minMinutes != null && minutes < minMinutes) return false
		if (maxMinutes != null && minutes > maxMinutes) return false
		return true
	}
}

/** Question 4: a rough era instead of single decades. */
enum class RecommendationEra(
	@StringRes val label: Int,
	val emoji: String,
	val years: IntRange?,
) {
	New(R.string.reco_era_new, "🚀", (Year.now().value - 2)..(Year.now().value + 1)),
	Modern(R.string.reco_era_modern, "📱", 2000..(Year.now().value + 1)),
	Classic(R.string.reco_era_classic, "📼", 1900..1999),
	Whatever(R.string.reco_any, "🎲", null),
}

/** Filters that had to be dropped because the strict selection found too few movies. */
enum class RelaxedFilter(@StringRes val label: Int) {
	Era(R.string.reco_relaxed_era),
	Duration(R.string.reco_relaxed_duration),
	Genre(R.string.reco_relaxed_genre),
}

data class Recommendation(
	val item: BaseItemDto,
	/** Selected genres the movie actually has — shown as "passt zu" chips. */
	val matchedGenres: List<String>,
)

data class RecommendationState(
	val step: RecommendationStep = RecommendationStep.Mood,
	val backwards: Boolean = false,
	val manualGenres: Boolean = false,
	val surprise: Boolean = false,
	val genresLoading: Boolean = true,
	val availableGenres: List<String> = emptyList(),
	/** `null` for "surprise me" or when the genres were picked manually. */
	val mood: RecommendationMood? = null,
	/** The effective genre filter, derived from [mood] or picked manually. */
	val selectedGenres: Set<String> = emptySet(),
	val company: RecommendationCompany? = null,
	val duration: RecommendationDuration? = null,
	val era: RecommendationEra? = null,
	val results: List<Recommendation> = emptyList(),
	val relaxed: List<RelaxedFilter> = emptyList(),
) {
	fun advance(to: RecommendationStep) = copy(step = to, backwards = false)

	val previousStep: RecommendationStep?
		get() = when (step) {
			RecommendationStep.Mood -> null
			RecommendationStep.Genres -> RecommendationStep.Mood
			RecommendationStep.Company -> if (manualGenres) RecommendationStep.Genres else RecommendationStep.Mood
			RecommendationStep.Duration -> RecommendationStep.Company
			RecommendationStep.Era -> RecommendationStep.Duration
			RecommendationStep.Error -> if (era == null) null else RecommendationStep.Era
			else -> RecommendationStep.Era
		}

	/** Only moods that exist in the library are offered. */
	val availableMoods: List<RecommendationMood>
		get() = RecommendationMood.entries.filter { it.genresIn(availableGenres).isNotEmpty() }

	/** 1-based question number for the progress indicator, `null` outside the quiz. */
	val questionNumber: Int?
		get() = when (step) {
			RecommendationStep.Mood, RecommendationStep.Genres -> 1
			RecommendationStep.Company -> 2
			RecommendationStep.Duration -> 3
			RecommendationStep.Era -> 4
			else -> null
		}
}

/**
 * Movie recommendation quiz. The answers narrow the library down, then three movies are
 * picked that fit the answers but differ from each other as much as possible
 * (genres, year, runtime, rating) — a greedy maximal marginal relevance selection.
 */
class CinemaRecommendationViewModel(
	private val api: ApiClient,
	userViewsRepository: UserViewsRepository,
) : ViewModel() {
	private val _state = MutableStateFlow(RecommendationState())
	val state: StateFlow<RecommendationState> = _state.asStateFlow()

	private val data = RecommendationData(api, userViewsRepository)
	private var account: String? = null
	private var candidates: List<BaseItemDto> = emptyList()
	private val shownIds = mutableSetOf<UUID>()
	private var searchJob: Job? = null

	fun enter(name: String?) {
		if (account != name) {
			account = name
			_state.value = RecommendationState()
			candidates = emptyList()
			shownIds.clear()
		}
		if (state.value.genresLoading) loadGenres()
	}

	fun leave() {
		searchJob?.cancel()
		if (state.value.step == RecommendationStep.Loading) previous()
	}

	// region quiz input

	/** `null` means "surprise me". */
	fun selectMood(mood: RecommendationMood?) = _state.update {
		it.advance(RecommendationStep.Company).copy(
			mood = mood,
			surprise = mood == null,
			manualGenres = false,
			selectedGenres = mood?.genresIn(it.availableGenres).orEmpty(),
		)
	}

	/** Opens the manual genre picker, pre-filled with the genres of the current mood. */
	fun openGenres() = _state.update {
		it.advance(RecommendationStep.Genres).copy(mood = null, manualGenres = true, surprise = false)
	}

	fun toggleGenre(genre: String) = _state.update {
		it.copy(selectedGenres = if (genre in it.selectedGenres) it.selectedGenres - genre else it.selectedGenres + genre)
	}

	fun clearGenres() = _state.update { it.copy(selectedGenres = emptySet()) }

	fun selectCompany(company: RecommendationCompany) =
		_state.update { it.advance(RecommendationStep.Duration).copy(company = company) }

	fun selectDuration(duration: RecommendationDuration) =
		_state.update { it.advance(RecommendationStep.Era).copy(duration = duration) }

	fun selectEra(era: RecommendationEra) {
		_state.update { it.copy(era = era) }
		search()
	}

	/** Only the multi-select genre picker needs an explicit "next". */
	fun next() {
		if (_state.value.step == RecommendationStep.Genres) {
			_state.update { it.advance(RecommendationStep.Company) }
		}
	}

	fun previous() {
		val previous = state.value.previousStep ?: return
		searchJob?.cancel()
		_state.update { it.copy(step = previous, backwards = true) }
	}

	fun restart() {
		searchJob?.cancel()
		candidates = emptyList()
		shownIds.clear()
		_state.update {
			RecommendationState(backwards = true, genresLoading = false, availableGenres = it.availableGenres)
		}
	}

	// endregion

	// region search

	/** Picks three new movies from the same candidate pool, excluding everything shown so far. */
	fun reshuffle() {
		if (candidates.isEmpty()) return
		searchJob?.cancel()
		searchJob = viewModelScope.launch {
			_state.update { it.advance(RecommendationStep.Loading) }
			delay(SHUFFLE_ANIMATION_MS)
			var pool = candidates.filter { it.id !in shownIds }
			// Everything was shown once: start over instead of showing fewer cards.
			if (pool.size < RESULT_COUNT) {
				shownIds.clear()
				pool = candidates
			}
			publish(pool)
		}
	}

	fun retry() {
		if (state.value.era == null) loadGenres() else search()
	}

	private fun search() {
		searchJob?.cancel()
		shownIds.clear()
		_state.update { it.advance(RecommendationStep.Loading).copy(results = emptyList(), relaxed = emptyList()) }

		val snapshot = state.value
		request(minimumMs = SHUFFLE_ANIMATION_MS, fetch = { RecommendationRanking.findCandidates(snapshot, data::query) }) { (pool, relaxed) ->
			candidates = pool
			_state.update { it.copy(relaxed = relaxed) }
			publish(pool)
		}
	}

	private fun publish(pool: List<BaseItemDto>) {
		val snapshot = _state.value
		val picked = RecommendationRanking.pickDiverse(pool, snapshot)
		shownIds += picked.map { it.id }
		_state.update {
			it.advance(if (picked.isEmpty()) RecommendationStep.Empty else RecommendationStep.Result).copy(
				results = picked.map { item ->
					Recommendation(
						item = item,
						matchedGenres = item.genres.orEmpty().filter { genre -> genre in snapshot.selectedGenres },
					)
				},
			)
		}
	}

	private fun loadGenres() {
		_state.value = RecommendationState()
		request(fetch = data::genres) { genres ->
			_state.update { it.copy(genresLoading = false, availableGenres = genres) }
		}
	}

	private fun <T> request(minimumMs: Long = 0, fetch: suspend () -> T, publish: (T) -> Unit) {
		searchJob?.cancel()
		searchJob = viewModelScope.launch {
			val timer = launch { delay(minimumMs) }
			val result = try {
				withContext(Dispatchers.IO) { fetch() }
			} catch (error: ApiClientException) {
				ensureActive()
				timer.join()
				return@launch fail(error)
			} catch (error: java.io.IOException) {
				ensureActive()
				timer.join()
				return@launch fail(error)
			}
			timer.join()
			publish(result)
		}
	}

	private fun fail(error: Exception) {
		Timber.w(error, "Movie quiz request failed")
		_state.update { it.advance(RecommendationStep.Error).copy(genresLoading = false) }
	}

	fun backdropUrl(item: BaseItemDto): String? = item.cinemaBackdropUrl(api, 800)
}

private const val RESULT_COUNT = 3
private const val SHUFFLE_ANIMATION_MS = 1400L

internal object RecommendationRanking {
	private const val FIRST_PICK_POOL = 8
	private const val RANDOM_JITTER = 0.15
	private const val RELEVANCE_WEIGHT = 0.45

	suspend fun findCandidates(
		state: RecommendationState,
		query: suspend (RecommendationState, List<RelaxedFilter>) -> List<BaseItemDto>,
	): Pair<List<BaseItemDto>, List<RelaxedFilter>> {
		val relaxed = mutableListOf<RelaxedFilter>()
		val relaxOrder = buildList {
			if (state.era?.years != null) add(RelaxedFilter.Era)
			if (state.duration != null && state.duration != RecommendationDuration.Whatever) add(RelaxedFilter.Duration)
			if (state.selectedGenres.isNotEmpty()) add(RelaxedFilter.Genre)
		}

		var result = query(state, relaxed)
		for (filter in relaxOrder) {
			if (result.size >= RESULT_COUNT) break
			relaxed += filter
			// Keep what was already found; it matches more of the answers.
			result = (result + query(state, relaxed)).distinctBy { it.id }
		}
		return result to relaxed
	}

	/**
	 * Greedy maximal marginal relevance: the first pick is a well-fitting movie (with a bit
	 * of randomness so every round feels fresh), every further pick balances its own fit
	 * against the distance to the movies already chosen.
	 */
	fun pickDiverse(pool: List<BaseItemDto>, state: RecommendationState): List<BaseItemDto> {
		if (pool.size <= RESULT_COUNT) return pool.shuffled()

		val scored = pool.associateWith { relevance(it, state) + Random.nextDouble(0.0, RANDOM_JITTER) }
		val first = scored.entries.sortedByDescending { it.value }.take(FIRST_PICK_POOL).random().key
		val picked = mutableListOf(first)

		while (picked.size < RESULT_COUNT) {
			val next = scored
				.filterKeys { it !in picked }
				.maxByOrNull { (item, score) ->
					val distance = picked.minOf { distance(item, it) }
					RELEVANCE_WEIGHT * score + (1 - RELEVANCE_WEIGHT) * distance
				}
				?.key ?: break
			picked += next
		}
		return picked
	}

	/** 0..1: how well a movie fits the answers. The rating is only a soft preference. */
	private fun relevance(item: BaseItemDto, state: RecommendationState): Double {
		val selectedGenres = state.selectedGenres
		val genreFit = if (selectedGenres.isEmpty()) 0.5 else {
			val genres = item.genres.orEmpty()
			val matched = genres.count { it in selectedGenres }
			// Hitting the mood at all matters most, being mostly about it is a bonus.
			(if (matched > 0) 0.6 else 0.0) + 0.4 * (if (genres.isEmpty()) 0.0 else matched.toDouble() / genres.size)
		}
		val companyFit = (state.company ?: RecommendationCompany.Alone).fit(item)
		val ratingFit = (item.communityRating?.toDouble() ?: 6.0) / 10.0
		val durationFit = when {
			state.duration == null || state.duration == RecommendationDuration.Whatever -> 1.0
			item.runtimeMinutes == null -> 0.3
			else -> 1.0
		}
		return 0.45 * genreFit + 0.2 * companyFit + 0.25 * ratingFit + 0.1 * durationFit
	}

	/** 0..1: how different two movies are. */
	private fun distance(a: BaseItemDto, b: BaseItemDto): Double {
		val genresA = a.genres.orEmpty().toSet()
		val genresB = b.genres.orEmpty().toSet()
		val union = (genresA + genresB).size
		val genreDistance = if (union == 0) 0.5 else 1.0 - (genresA intersect genresB).size.toDouble() / union

		val yearDistance = if (a.productionYear == null || b.productionYear == null) 0.5
		else (abs(a.productionYear!! - b.productionYear!!) / 30.0).coerceAtMost(1.0)

		val runtimeA = a.runtimeMinutes
		val runtimeB = b.runtimeMinutes
		val runtimeDistance = if (runtimeA == null || runtimeB == null) 0.5
		else (abs(runtimeA - runtimeB) / 60.0).coerceAtMost(1.0)

		val ratingDistance = (abs((a.communityRating ?: 6f) - (b.communityRating ?: 6f)) / 3.0).coerceAtMost(1.0)

		return 0.5 * genreDistance + 0.25 * yearDistance + 0.15 * runtimeDistance + 0.1 * ratingDistance
	}

}

private const val TICKS_PER_MINUTE = 600_000_000L

/** Runtime in whole minutes, `null` when unknown. */
val BaseItemDto.runtimeMinutes: Int?
	get() = runTimeTicks?.takeIf { it > 0L }?.let { (it / TICKS_PER_MINUTE).toInt() }

