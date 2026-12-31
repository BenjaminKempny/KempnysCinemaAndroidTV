package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.cinema.CinemaButton
import org.jellyfin.androidtv.ui.cinema.CinemaColors
import org.jellyfin.androidtv.ui.cinema.setCinemaLightTheme
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
internal fun CinemaThemePicker(preferences: UserPreferences) {
	ListSection(
		headingContent = { Text(stringResource(R.string.pref_app_theme)) },
		trailingContent = {
			Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
				for (light in listOf(false, true)) {
					val chosen = CinemaColors.isLight == light
					CinemaButton(
						text = stringResource(if (light) R.string.pref_theme_light else R.string.pref_theme_dark),
						onClick = {
							preferences[UserPreferences.cinemaLightThemeEnabled] = light
							setCinemaLightTheme(light)
						},
						primary = chosen,
						icon = if (chosen) painterResource(R.drawable.ic_check) else null,
						modifier = Modifier.focusKey(if (light) "theme_light" else "theme_dark")
							.semantics { selected = chosen },
					)
				}
			}
		},
	)
}

@Composable
fun SettingsCustomizationScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_customization)) },
			)
		}

		item { CinemaThemePicker(userPreferences) }

		item {
			var performanceMode by rememberPreference(userPreferences, UserPreferences.cinemaPerformanceModeEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_cinema_performance_mode)) },
				trailingContent = { Checkbox(checked = performanceMode) },
				captionContent = { Text(stringResource(R.string.pref_cinema_performance_mode_description)) },
				onClick = { performanceMode = !performanceMode },
				modifier = Modifier.focusKey("cinema_performance_mode")
			)
		}

		item {
			var imdbParentsGuide by rememberPreference(userPreferences, UserPreferences.contentWarningsImdbEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_content_warnings_imdb)) },
				trailingContent = { Checkbox(checked = imdbParentsGuide) },
				captionContent = { Text(stringResource(R.string.pref_content_warnings_imdb_description)) },
				onClick = { imdbParentsGuide = !imdbParentsGuide },
				modifier = Modifier.focusKey("content_warnings_imdb")
			)
		}

		item {
			var clockBehavior by rememberPreference(userPreferences, UserPreferences.clockBehavior)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_clock_display)) },
				captionContent = { Text(stringResource(clockBehavior.nameRes)) },
				onClick = { router.push(Routes.CUSTOMIZATION_CLOCK) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_CLOCK)
			)
		}

		item {
			var watchedIndicatorBehavior by rememberPreference(userPreferences, UserPreferences.watchedIndicatorBehavior)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_watched_indicator)) },
				captionContent = { Text(stringResource(watchedIndicatorBehavior.nameRes)) },
				onClick = { router.push(Routes.CUSTOMIZATION_WATCHED_INDICATOR) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_WATCHED_INDICATOR)
			)
		}

		item {
			var backdropBehavior by rememberPreference(userPreferences, UserPreferences.backdropBehavior)

			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_show_backdrop)) },
				captionContent = { Text(stringResource(backdropBehavior.nameRes)) },
				onClick = { router.push(Routes.CUSTOMIZATION_BACKDROP) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_BACKDROP)
			)
		}

		item {
			var seriesThumbnailsEnabled by rememberPreference(userPreferences, UserPreferences.seriesThumbnailsEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_use_series_thumbnails)) },
				trailingContent = { Checkbox(checked = seriesThumbnailsEnabled) },
				captionContent = { Text(stringResource(R.string.lbl_use_series_thumbnails_description)) },
				onClick = { seriesThumbnailsEnabled = !seriesThumbnailsEnabled },
				modifier = Modifier.focusKey("series_thumbnails_enabled")
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_browsing)) }) }

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_grid), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_libraries)) },
				onClick = { router.push(Routes.LIBRARIES) },
				modifier = Modifier.focusKey(Routes.LIBRARIES)
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_house), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.home_prefs)) },
				onClick = { router.push(Routes.HOME) },
				modifier = Modifier.focusKey(Routes.HOME)
			)
		}
	}
}
