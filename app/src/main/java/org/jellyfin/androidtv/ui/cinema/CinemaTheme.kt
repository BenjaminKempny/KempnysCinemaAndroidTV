package org.jellyfin.androidtv.ui.cinema

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.koin.compose.koinInject

/** Each fragment owns a composition, including screens opened outside the home shell. */
@Composable
fun CinemaTheme(content: @Composable () -> Unit) {
	val preferences = koinInject<UserPreferences>()
	val performanceMode by rememberPreference(preferences, UserPreferences.cinemaPerformanceModeEnabled)
	CompositionLocalProvider(LocalCinemaPerformanceMode provides performanceMode) {
		JellyfinTheme(content = content)
	}
}
