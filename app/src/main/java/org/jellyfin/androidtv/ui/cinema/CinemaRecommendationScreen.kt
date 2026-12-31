package org.jellyfin.androidtv.ui.cinema

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.sdk.model.api.BaseItemDto
import kotlin.math.sin

private val cardShape = CinemaDimens.CardShape
private val easing = CinemaMotion.EaseOutQuint
private const val STEP_MS = 340

@Composable
internal fun CinemaRecommendationScreen(
	state: RecommendationState,
	quiz: CinemaRecommendationViewModel,
	actions: CinemaHomeActions,
	rail: FocusRequester,
	viewportHeight: Dp,
	posterUrl: (BaseItemDto) -> String?,
) {
	val target = remember { FocusRequester() }
	var keyboard by remember { mutableStateOf(false) }
	val step = state.step
	val isQuestionGrid = state.questionNumber != null && step != RecommendationStep.Genres
	// Selection follows focus in the tab strip. Only take focus after entering the quiz.
	LaunchedEffect(step, state.genresLoading) {
		if (keyboard && !state.genresLoading) target.requestFocus()
	}
	Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
		BoxWithConstraints(
			Modifier.widthIn(max = 852.dp).fillMaxWidth()
				.then(if (isQuestionGrid) Modifier.heightIn(max = viewportHeight) else Modifier)
				.clipToBounds().padding(top = 8.dp)
				.pointerInput(Unit) {
					awaitPointerEventScope {
						while (true) {
							if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) keyboard = false
						}
					}
				}
				.onPreviewKeyEvent { keyboard = true; false }
				.focusProperties {
					onEnter = {
						if (requestedFocusDirection == FocusDirection.Down && !state.genresLoading) {
							keyboard = true
							target.requestFocus()
						}
					}
					onExit = {
						keyboard = false
						if (requestedFocusDirection == FocusDirection.Left) rail.requestFocus()
					}
				}.focusGroup(),
		) {
			val width = maxWidth - 16.dp
			Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
				QuizHeader(state, quiz)
				key(step) {
					val entry = entrance()
					Column(
						Modifier.fillMaxWidth().graphicsLayer {
							alpha = entry.value
							translationX = (1f - alpha) * 18.dp.toPx() * if (state.backwards) -1 else 1
						}.then(if (isQuestionGrid) Modifier else Modifier.padding(horizontal = 8.dp, vertical = 6.dp)),
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.spacedBy(10.dp),
					) {
						when {
							state.genresLoading -> Hint(stringResource(R.string.reco_loading_genres))
							step == RecommendationStep.Loading -> Shuffle(target)
							step == RecommendationStep.Result -> Results(state, actions, target, width, posterUrl, quiz::backdropUrl)
							step == RecommendationStep.Empty -> {
								Hint(stringResource(R.string.reco_result_empty))
								CinemaButton(stringResource(R.string.reco_restart), quiz::restart, Modifier.focusRequester(target), primary = true)
							}
							step == RecommendationStep.Error -> {
								Hint(stringResource(if (state.era == null) R.string.genre_error else R.string.reco_error))
								CinemaButton(stringResource(R.string.genre_retry), quiz::retry, Modifier.focusRequester(target), primary = true)
							}
							step == RecommendationStep.Genres -> GenrePicker(state, quiz, target, width)
							else -> Questions(state, quiz, target)
						}
					}
				}
			}
		}
	}
}

@Composable
private fun entrance(delay: Int = 0): Animatable<Float, *> {
	val reduced = rememberReducedMotion()
	val progress = remember { Animatable(if (reduced) 1f else 0f) }
	LaunchedEffect(Unit) {
		if (!reduced) progress.animateTo(1f, tween(STEP_MS, delay, easing))
	}
	return progress
}

@Composable
private fun QuizHeader(state: RecommendationState, quiz: CinemaRecommendationViewModel) {
	val question = state.questionNumber
	val progress = animateFloatAsState((question ?: 4) / 4f, tween(if (rememberReducedMotion()) 0 else STEP_MS, easing = easing))
	if (question != null) {
		val title = when (state.step) {
			RecommendationStep.Mood -> R.string.reco_mood_title
			RecommendationStep.Genres -> R.string.reco_genre_title
			RecommendationStep.Company -> R.string.reco_company_title
			RecommendationStep.Duration -> R.string.reco_duration_title
			RecommendationStep.Era -> R.string.reco_era_title
			else -> return
		}
		Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
			Heading(stringResource(title))
			Box(Modifier.fillMaxWidth(.8f).height(5.dp).background(CinemaColors.Border, CinemaDimens.PillShape)
				.semantics { progressBarRangeInfo = ProgressBarRangeInfo(question / 4f, 0f..1f) }) {
				Box(Modifier.fillMaxSize().graphicsLayer {
					transformOrigin = TransformOrigin(0f, .5f)
					scaleX = progress.value
				}.background(CinemaColors.Progress, CinemaDimens.PillShape))
			}
			Hint(stringResource(R.string.reco_question_of, question, 4))
		}
	} else if (state.step == RecommendationStep.Result) {
		Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
			Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
				CinemaButton(stringResource(R.string.reco_reshuffle), quiz::reshuffle, primary = true, icon = painterResource(R.drawable.ic_shuffle))
			}
			Box(Modifier.weight(1.35f)) { ResultTitle(state.results.size) }
			Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
				CinemaButton(stringResource(R.string.reco_restart), quiz::restart)
			}
		}
	}
}

@Composable
private fun ResultTitle(count: Int) {
	Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
		Heading("🍿 " + stringResource(R.string.reco_result_title))
		if (count == 3) Hint(stringResource(R.string.reco_result_subtitle))
	}
}

@Composable
private fun Heading(title: String) {
	Text(title, color = CinemaColors.SectionTitle, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
}

@Composable
private fun Hint(text: String) {
	Text(text, color = CinemaColors.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
}

private class Answer(val emoji: String, val label: Int, val hint: String, val chosen: Boolean, val select: () -> Unit)

@Composable
private fun Questions(state: RecommendationState, quiz: CinemaRecommendationViewModel, target: FocusRequester) {
	val answers: List<Answer> = when (state.step) {
		RecommendationStep.Mood -> buildList {
			state.availableMoods.forEach {
				add(Answer(it.emoji, it.label, stringResource(it.hint), it == state.mood) { quiz.selectMood(it) })
			}
			add(Answer("🎲", R.string.reco_genre_all, stringResource(R.string.reco_mood_surprise_hint), state.surprise) { quiz.selectMood(null) })
			if (state.availableGenres.isNotEmpty()) {
				add(Answer("🎬", R.string.reco_mood_custom, stringResource(R.string.reco_mood_custom_hint), state.manualGenres, quiz::openGenres))
			}
		}
		RecommendationStep.Company -> RecommendationCompany.entries.map {
			Answer(it.emoji, it.label, stringResource(it.hint), it == state.company) { quiz.selectCompany(it) }
		}
		RecommendationStep.Duration -> RecommendationDuration.entries.map {
			Answer(it.emoji, it.label, stringResource(it.hint), it == state.duration) { quiz.selectDuration(it) }
		}
		RecommendationStep.Era -> RecommendationEra.entries.map {
			val hint = it.years?.let { years -> "${years.first} – ${years.last}" } ?: stringResource(R.string.reco_any_hint)
			Answer(it.emoji, it.label, hint, it == state.era) { quiz.selectEra(it) }
		}
		else -> return
	}
	val focusIndex = answers.indexOfFirst { it.chosen }.coerceAtLeast(0)
	BoxWithConstraints(Modifier.fillMaxWidth()) {
		// Keep the scaled tile and its outer focus ring inside the animated layer.
		val inset = 12.dp
		val gap = 12.dp
		val width = maxWidth - inset * 2
		val columns = ((width + gap) / (116.dp + gap)).toInt().coerceIn(1, 5)
		val rows = (answers.size + columns - 1) / columns
		val rowHeight = (maxHeight - inset * 2 - gap * (rows - 1)) / rows
		val size = minOf(132.dp, (width + gap) / columns - gap, rowHeight.coerceAtLeast(116.dp))
		Column(
			Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(inset),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(gap),
		) {
			AnswerRows(answers, columns, focusIndex, target, size, gap)
		}
	}
}

@Composable
private fun AnswerRows(answers: List<Answer>, columns: Int, focusIndex: Int, target: FocusRequester, size: Dp, gap: Dp) {
	answers.chunked(columns).forEachIndexed { row, items ->
		Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
			items.forEachIndexed { index, answer ->
				val focus = if (row * columns + index == focusIndex) Modifier.focusRequester(target) else Modifier
				ButtonBase(
					onClick = answer.select,
					modifier = Modifier.size(size).then(focus).semantics { selected = answer.chosen },
					shape = cardShape,
				) {
					Column(
						Modifier.fillMaxSize().padding(7.dp),
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
					) {
						Text(answer.emoji, fontSize = 24.sp)
						Text(stringResource(answer.label), fontSize = 14.sp,
							lineHeight = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
						Text(answer.hint, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center)
					}
				}
			}
		}
	}
}

@Composable
private fun GenrePicker(state: RecommendationState, quiz: CinemaRecommendationViewModel, target: FocusRequester, width: Dp) {
	Hint(stringResource(R.string.reco_genre_subtitle))
	val preferred = state.availableGenres.indexOfFirst { it in state.selectedGenres }.coerceAtLeast(0)
	val gap = 12.dp
	val columns = ((width + gap) / (190.dp + gap)).toInt().coerceIn(1, 4)
	val cellWidth = minOf(240.dp, (width + gap) / columns - gap)
	Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
		state.availableGenres.chunked(columns).forEachIndexed { row, genres ->
			Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
				genres.forEachIndexed { col, genre ->
					val chosen = genre in state.selectedGenres
					val focus = if (row * columns + col == preferred) Modifier.focusRequester(target) else Modifier
					CinemaButton(
						text = genre,
						onClick = { quiz.toggleGenre(genre) },
						modifier = focus.width(cellWidth).semantics { selected = chosen },
						primary = chosen,
						icon = if (chosen) painterResource(R.drawable.ic_check) else null,
					)
				}
			}
		}
	}
	Row(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
		CinemaButton(stringResource(R.string.reco_clear_genres), quiz::clearGenres, Modifier.weight(1f))
		CinemaButton(stringResource(R.string.cinema_next), quiz::next, Modifier.weight(1f), primary = true)
	}
}

@Composable
private fun Shuffle(target: FocusRequester) {
	val phase = if (rememberReducedMotion()) null else rememberInfiniteTransition().animateFloat(
		initialValue = 0f, targetValue = 6.2831855f, animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
	)
	Box(Modifier.fillMaxWidth().height(154.dp).focusRequester(target).focusable(), contentAlignment = Alignment.Center) {
		listOf("🎞️", "🍿", "🎬").forEachIndexed { index, emoji ->
			Box(
				Modifier.graphicsLayer {
					val angle = (phase?.value ?: 0f) + index * 2.094395f
					val spread = sin(angle)
					translationX = spread * 54.dp.toPx()
					translationY = sin(2f * angle) * 10.dp.toPx()
					rotationZ = spread * 12f
				}.size(72.dp, 108.dp).shadow(10.dp, CinemaDimens.CardShape)
					.background(CinemaColors.Surface)
					.border(1.dp, CinemaColors.Border, CinemaDimens.CardShape),
				contentAlignment = Alignment.Center,
			) { Text(emoji, fontSize = 28.sp) }
		}
	}
	Heading(stringResource(R.string.reco_shuffling))
	Hint(stringResource(R.string.reco_shuffling_hint))
}

@Composable
private fun Results(
	state: RecommendationState,
	actions: CinemaHomeActions,
	target: FocusRequester,
	width: Dp,
	posterUrl: (BaseItemDto) -> String?,
	backdropUrl: (BaseItemDto) -> String?,
) {
	val columns = when {
		width < 400.dp -> 1
		width < 600.dp -> 2
		else -> 3
	}
	state.results.chunked(columns).forEachIndexed { row, results ->
		Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
			results.forEachIndexed { index, result ->
				val position = row * columns + index
				val reveal = entrance(80 * position)
				MovieCard(
					result, actions, posterUrl(result.item), backdropUrl(result.item),
					if (position == 0) Modifier.focusRequester(target) else Modifier,
					Modifier.weight(1f).fillMaxHeight().graphicsLayer {
						alpha = reveal.value
						translationY = (1f - alpha) * 20.dp.toPx()
					},
				)
			}
			repeat(columns - results.size) { Spacer(Modifier.weight(1f)) }
		}
	}
	if (state.relaxed.isNotEmpty()) {
		Hint(stringResource(R.string.reco_result_relaxed, state.relaxed.map { stringResource(it.label) }.joinToString(", ")))
	}
}

@Composable
private fun MovieCard(
	result: Recommendation,
	actions: CinemaHomeActions,
	poster: String?,
	backdrop: String?,
	playFocus: Modifier,
	modifier: Modifier,
) {
	val movie = result.item
	val surface = CinemaColors.Surface
	val posterShape = RoundedCornerShape(8.dp)
	val meta = listOfNotNull(
		movie.productionYear?.toString(),
		movie.runTimeTicks?.takeIf { it > 0 }?.let(::formatCinemaRuntime),
		movie.communityRating?.let { "★ %.1f".format(it) },
	).joinToString("   ")
	Column(modifier.cinemaFocusSection().clip(cardShape).background(surface).border(1.dp, CinemaColors.Border, cardShape)) {
		Column(verticalArrangement = Arrangement.spacedBy((-30).dp)) {
			Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(CinemaColors.CardPlaceholder)) {
				if (backdrop != null) CinemaAsyncImage(backdrop, null, Modifier.fillMaxSize())
				Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.4f to Color.Transparent, 1f to surface)))
			}
			Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				Box(
					Modifier.size(54.dp, 81.dp).shadow(5.dp, posterShape).background(CinemaColors.CardPlaceholder)
						.border(2.dp, surface, posterShape),
				) {
					if (poster != null) CinemaAsyncImage(poster, null, Modifier.fillMaxSize())
				}
				Column(Modifier.padding(top = 30.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
					Text(movie.cinemaTitle, color = CinemaColors.SectionTitle, fontSize = 14.sp, lineHeight = 16.sp,
						fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
					Text(meta, color = CinemaColors.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
		}
		Column(Modifier.padding(14.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
			Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
				movie.genres.orEmpty().sortedByDescending { it in result.matchedGenres }.take(3).forEach {
					Chip(it, it in result.matchedGenres, Modifier.weight(1f, fill = false))
				}
			}
			Spacer(Modifier.weight(1f))
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
				CinemaIconButton(
					painterResource(R.drawable.ic_play), stringResource(R.string.lbl_play),
					{ actions.onPlayItem(movie) }, playFocus,
				)
				CinemaIconButton(
					painterResource(R.drawable.ic_info), stringResource(R.string.cinema_details),
					{ actions.onOpenItem(movie) },
				)
			}
		}
	}
}

@Composable
private fun Chip(label: String, match: Boolean, modifier: Modifier = Modifier) {
	val fill = if (match) CinemaColors.Accent else Color.Transparent
	Text(
		label, modifier.background(fill, CinemaDimens.PillShape).border(1.dp, CinemaColors.Border, CinemaDimens.PillShape)
			.padding(horizontal = 6.dp, vertical = 3.dp),
		color = if (match) CinemaColors.AccentText else CinemaColors.TextSoft, fontSize = 11.sp,
		maxLines = 1, overflow = TextOverflow.Ellipsis,
		fontWeight = if (match) FontWeight.Bold else FontWeight.Normal,
	)
}
