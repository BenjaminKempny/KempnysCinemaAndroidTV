package org.jellyfin.androidtv.ui.cinema

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.sdk.model.api.BaseItemDto
import kotlin.math.sin

private val cardShape = RoundedCornerShape(15.dp)
private val easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val brand = Brush.linearGradient(listOf(CinemaPastel.LavenderDeep, CinemaPastel.PeachDeep))
private const val STEP_MS = 340

@Composable
internal fun CinemaRecommendationScreen(
	state: RecommendationState,
	quiz: CinemaRecommendationViewModel,
	actions: CinemaHomeActions,
	rail: FocusRequester,
	posterUrl: (BaseItemDto) -> String?,
) {
	val target = remember { FocusRequester() }
	var keyboard by remember { mutableStateOf(false) }
	val step = state.step
	// Selection follows focus in the tab strip. Only take focus after entering the quiz.
	LaunchedEffect(step, state.genresLoading) {
		if (keyboard && !state.genresLoading) target.requestFocus()
	}
	Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
		BoxWithConstraints(
			Modifier.widthIn(max = 852.dp).fillMaxWidth().clipToBounds().padding(top = 8.dp)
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
						}.padding(horizontal = 8.dp, vertical = 6.dp),
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.spacedBy(10.dp),
					) {
						when {
							state.genresLoading -> Hint(stringResource(R.string.reco_loading_genres))
							step == RecommendationStep.Loading -> Shuffle(target)
							step == RecommendationStep.Result -> Results(state, actions, target, width, posterUrl, quiz::backdropUrl)
							step == RecommendationStep.Empty -> {
								Hint(stringResource(R.string.reco_result_empty))
								QuizButton(R.string.reco_restart, quiz::restart, Modifier.focusRequester(target), primary = true)
							}
							step == RecommendationStep.Error -> {
								Hint(stringResource(if (state.era == null) R.string.genre_error else R.string.reco_error))
								QuizButton(R.string.genre_retry, quiz::retry, Modifier.focusRequester(target), primary = true)
							}
							step == RecommendationStep.Genres -> GenrePicker(state, quiz, target, width)
							else -> Questions(state, quiz, target, width)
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
				}.background(brand, CinemaDimens.PillShape))
			}
			Hint(stringResource(R.string.reco_question_of, question, 4))
		}
	} else if (state.step == RecommendationStep.Result) {
		Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
			Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
				QuizButton(R.string.reco_reshuffle, quiz::reshuffle, primary = true, icon = R.drawable.ic_shuffle)
			}
			Box(Modifier.weight(1.7f)) { ResultTitle(state.results.size) }
			Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
				QuizButton(R.string.reco_restart, quiz::restart)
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
private fun Questions(state: RecommendationState, quiz: CinemaRecommendationViewModel, target: FocusRequester, width: Dp) {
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
	val gap = 12.dp
	val columns = ((width + gap) / (116.dp + gap)).toInt().coerceIn(1, 5)
	val size = minOf(132.dp, (width + gap) / columns - gap)
	val focusIndex = answers.indexOfFirst { it.chosen }.coerceAtLeast(0)
	answers.chunked(columns).forEachIndexed { row, items ->
		Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
			items.forEachIndexed { index, answer ->
				val focus = if (row * columns + index == focusIndex) Modifier.focusRequester(target) else Modifier
				Column(
					Modifier.size(size).then(focus).quizClick(answer.select, tile = true)
						.border(1.dp, CinemaColors.Border, cardShape).padding(7.dp),
					horizontalAlignment = Alignment.CenterHorizontally,
					verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
				) {
					Text(answer.emoji, fontSize = 24.sp)
					Text(stringResource(answer.label), color = CinemaColors.Text, fontSize = 14.sp,
						lineHeight = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
					Text(answer.hint, color = CinemaColors.Muted, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center)
				}
			}
		}
	}
}

@Composable
private fun GenrePicker(state: RecommendationState, quiz: CinemaRecommendationViewModel, target: FocusRequester, width: Dp) {
	Hint(stringResource(R.string.reco_genre_subtitle))
	val preferred = state.availableGenres.indexOfFirst { it in state.selectedGenres }.coerceAtLeast(0)
	val gap = 8.dp
	val columns = ((width + gap) / (126.dp + gap)).toInt().coerceIn(1, 5)
	val cellWidth = minOf(142.dp, (width + gap) / columns - gap)
	Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
		state.availableGenres.chunked(columns).forEachIndexed { row, genres ->
			Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
				genres.forEachIndexed { col, genre ->
					val chosen = genre in state.selectedGenres
					val focus = if (row * columns + col == preferred) Modifier.focusRequester(target) else Modifier
					Box(
						focus.width(cellWidth).height(44.dp).semantics { selected = chosen }
							.quizClick({ quiz.toggleGenre(genre) })
							.background(if (chosen) CinemaPastel.LavenderDeep else CinemaColors.Surface, CinemaDimens.PillShape)
							.border(1.dp, if (chosen) Color.Transparent else CinemaColors.BorderStrong, CinemaDimens.PillShape)
							.padding(horizontal = 9.dp),
						contentAlignment = Alignment.Center,
					) {
						Text(genre, color = if (chosen) Color.White else CinemaColors.Text,
							fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
							textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
					}
				}
			}
		}
	}
	Row(Modifier.widthIn(max = 340.dp).fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
		QuizButton(R.string.reco_clear_genres, quiz::clearGenres, Modifier.weight(1f), flat = true)
		QuizButton(R.string.cinema_next, quiz::next, Modifier.weight(1f), primary = true, flat = true)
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
					.background(if (CinemaThemeState.isLight) CinemaPastel.LavenderSoft else CinemaColors.Surface)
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
		Column(Modifier.padding(10.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
			Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
				movie.genres.orEmpty().sortedByDescending { it in result.matchedGenres }.take(3).forEach {
					Chip(it, it in result.matchedGenres, Modifier.weight(1f, fill = false))
				}
			}
			Spacer(Modifier.weight(1f))
			Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
				QuizButton(R.string.lbl_play, { actions.onPlayItem(movie) }, Modifier.weight(1f).then(playFocus), true, R.drawable.ic_play)
				QuizButton(R.string.cinema_details, { actions.onOpenItem(movie) }, Modifier.weight(1f), icon = R.drawable.ic_info)
			}
		}
	}
}

@Composable
private fun Chip(label: String, match: Boolean, modifier: Modifier = Modifier) {
	val fill = if (match) CinemaPastel.LavenderDeep else Color.Transparent
	Text(
		label, modifier.background(fill, CinemaDimens.PillShape).border(1.dp, CinemaColors.Border, CinemaDimens.PillShape)
			.padding(horizontal = 6.dp, vertical = 3.dp),
		color = if (match) Color.White else CinemaColors.TextSoft, fontSize = 11.sp,
		maxLines = 1, overflow = TextOverflow.Ellipsis,
		fontWeight = if (match) FontWeight.Bold else FontWeight.Normal,
	)
}

@Composable
private fun QuizButton(
	label: Int,
	click: () -> Unit,
	modifier: Modifier = Modifier,
	primary: Boolean = false,
	icon: Int? = null,
	flat: Boolean = false,
) {
	val shape = CinemaDimens.PillShape
	val color = if (primary) Color.White else CinemaColors.Text
	val shadow = if (primary) CinemaPastel.LavenderDeep else Color.Black
	Row(
		modifier.quizClick(click)
			.then(if (flat) Modifier else Modifier.shadow(if (primary) 9.dp else 2.dp, shape, ambientColor = shadow, spotColor = shadow))
			.background(if (primary) brand else SolidColor(CinemaColors.Button), shape)
			.border(1.dp, if (primary) Color.Transparent else CinemaColors.Border, shape)
			.heightIn(min = if (flat) 44.dp else 34.dp).padding(horizontal = 8.dp, vertical = 5.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
	) {
		if (icon != null) Icon(painterResource(icon), null, Modifier.size(14.dp), tint = color)
		Text(stringResource(label), color = color, fontSize = if (flat) 14.sp else 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
	}
}

@Composable
private fun Modifier.quizClick(click: () -> Unit, tile: Boolean = false): Modifier {
	val source = remember { MutableInteractionSource() }
	val focused by source.collectIsFocusedAsState()
	val hovered by source.collectIsHoveredAsState()
	val pressed by source.collectIsPressedAsState()
	val scale = animateFloatAsState(
		when {
			pressed -> .98f
			focused || hovered -> 1.05f
			else -> 1f
		},
		tween(if (rememberReducedMotion()) 0 else 150, easing = easing),
	)
	val shape = if (tile) cardShape else CinemaDimens.PillShape
	return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
		.then(if (focused) Modifier.border(2.dp, CinemaColors.Focus, shape) else Modifier)
		.then(if (tile) Modifier.background(if (focused || hovered) CinemaColors.NavActive else CinemaColors.Surface, shape) else Modifier)
		.hoverable(source)
		.clickable(interactionSource = source, indication = null, role = Role.Button, onClick = click)
}
