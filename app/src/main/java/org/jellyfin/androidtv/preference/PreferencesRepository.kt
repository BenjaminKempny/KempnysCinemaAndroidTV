package org.jellyfin.androidtv.preference

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.client.ApiClient
import java.util.function.Consumer

/**
 * Repository to access special preference stores.
 */
class PreferencesRepository(
	private val api: ApiClient,
	private val liveTvPreferences: LiveTvPreferences,
	private val userSettingPreferences: UserSettingPreferences,
) {
	private val libraryPreferences = mutableMapOf<String, LibraryPreferences>()

	fun loadLibraryPreferences(owner: LifecycleOwner, preferencesId: String, onLoaded: Consumer<LibraryPreferences>) {
		owner.lifecycleScope.launch { onLoaded.accept(loadLibraryPreferences(preferencesId)) }
	}

	suspend fun loadLibraryPreferences(preferencesId: String): LibraryPreferences {
		val store = libraryPreferences.getOrPut(preferencesId) { LibraryPreferences(preferencesId, api) }
		if (store.shouldUpdate) store.update()
		return store
	}

	suspend fun onSessionChanged() {
		// Note: Do not run parallel as the server can't deal with that
		// Relevant server issue: https://github.com/jellyfin/jellyfin/issues/5261
		liveTvPreferences.update()
		userSettingPreferences.update()

		libraryPreferences.clear()
	}
}
