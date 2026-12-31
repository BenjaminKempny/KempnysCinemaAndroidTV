package org.jellyfin.androidtv

import android.app.Application
import android.content.Context
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.telemetry.TelemetryService
import org.jellyfin.androidtv.ui.cinema.setCinemaLightTheme
import org.koin.android.ext.android.get

class JellyfinApplication : Application() {
	override fun onCreate() {
		super.onCreate()
		setCinemaLightTheme(get<UserPreferences>()[UserPreferences.cinemaLightThemeEnabled])
	}

	override fun attachBaseContext(base: Context?) {
		super.attachBaseContext(base)
		TelemetryService.init(this)
	}
}
