package org.jellyfin.androidtv.ui.cinema

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import org.koin.compose.koinInject
import timber.log.Timber

private val imageWidth = Regex("""([?&](?:fillWidth|maxWidth)=)(360|420|480|520|960|1440|1600)(?=&|$)""", RegexOption.IGNORE_CASE)

internal fun performanceImageUrl(url: String): String {
	if (!url.contains("/Images/", ignoreCase = true)) return url
	return imageWidth.replace(url) { match ->
		val width = when (match.groupValues[2]) {
			"360", "420" -> 240
			"480", "520" -> 360
			"960" -> 720
			else -> 1280
		}
		match.groupValues[1] + width
	}
}

/**
 * Every cinema screen loads its artwork through this composable.
 *
 * `coil3.compose.AsyncImage` falls back to Coil's *singleton* image loader when no loader
 * is passed explicitly. The app never installs one (`SingletonImageLoader.Factory` is not
 * implemented), so that fallback is a stock loader with a stock OkHttp client — it knows
 * nothing about the server's certificate trust settings, the custom timeouts or the
 * user agent configured in the app's Koin module, and it opens a *second*
 * memory and disk cache next to the app's one.
 *
 * The visible symptom was artwork that silently stayed blank for a large part of the
 * library. Routing every request through the injected [ImageLoader] fixes that and lets
 * the cinema UI share the cache with the rest of the app.
 */
@Composable
fun CinemaAsyncImage(
	model: String?,
	contentDescription: String?,
	modifier: Modifier = Modifier,
	contentScale: ContentScale = ContentScale.Crop,
	alignment: Alignment = Alignment.Center,
	colorFilter: ColorFilter? = null,
	crossfade: Boolean = true,
) {
	val imageLoader = koinInject<ImageLoader>()
	val context = LocalContext.current
	val reducedMotion = rememberReducedMotion()
	val performanceMode = LocalCinemaPerformanceMode.current
	val request = remember(context, model, reducedMotion, performanceMode, crossfade) {
		ImageRequest.Builder(context)
			.data(if (performanceMode) model?.let(::performanceImageUrl) else model)
			.crossfade(if (reducedMotion || !crossfade) 0 else CinemaMotion.ImageCrossfadeDuration)
			.build()
	}

	AsyncImage(
		model = request,
		imageLoader = imageLoader,
		contentDescription = contentDescription,
		contentScale = contentScale,
		alignment = alignment,
		colorFilter = colorFilter,
		modifier = modifier,
		onError = { Timber.w(it.result.throwable, "Failed to load cinema image %s", model) },
	)
}


