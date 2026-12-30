package org.jellyfin.androidtv.ui.cinema

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.genresApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.koin.compose.koinInject
import timber.log.Timber
import java.io.IOException

internal class GenreAccount(context: Context, val name: String) {
	private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

	fun read() = GenreOptions(
		showCollections = prefs.getBoolean("showCollections", true),
		decades = prefs.getBoolean("decades", true),
		hidden = prefs.getStringSet("hidden", null).orEmpty(),
		categories = prefs.getStringSet("categories", null).orEmpty(),
		ungrouped = prefs.getStringSet("ungrouped", null).orEmpty(),
	)

	fun write(options: GenreOptions) = prefs.edit {
		putBoolean("showCollections", options.showCollections)
		putBoolean("decades", options.decades)
		putStringSet("hidden", options.hidden)
		putStringSet("categories", options.categories)
		putStringSet("ungrouped", options.ungrouped)
	}
}

@Composable
internal fun rememberGenreAccount(): GenreAccount? {
	val session by koinInject<SessionRepository>().currentSession.collectAsState()
	val context = LocalContext.current
	return remember(session, context) {
		session?.let { GenreAccount(context, "genres-${it.serverId}-${it.userId}") }
	}
}

private enum class Checklist(val title: Int) {
	Visible(R.string.genre_visible), Categories(R.string.genre_categories), Grouping(R.string.genre_grouping)
}

private suspend fun ApiClient.genreChoices(): Map<String, String> {
	val names = sortedSetOf<String>()
	var start = 0
	do {
		val page by genresApi.getGenres(
			includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
			sortBy = setOf(ItemSortBy.SORT_NAME),
			enableImages = false,
			enableTotalRecordCount = true,
			startIndex = start,
			limit = 300,
		)
		names += page.items.mapNotNull { it.name?.takeIf(String::isNotBlank) }
		start += page.items.size
		if (page.items.isEmpty() && start < page.totalRecordCount) throw IOException("Incomplete genre list")
	} while (start < page.totalRecordCount)
	return names.associateWith { it }
}

@Composable
internal fun GenreSettings() {
	val account = rememberGenreAccount() ?: return
	val api = koinInject<ApiClient>()
	var options by remember(account) { mutableStateOf(account.read()) }
	var section by rememberSaveable(account.name) { mutableStateOf<Checklist?>(null) }
	var lastSection by remember(account) { mutableStateOf<Checklist?>(null) }
	var genres by remember(account) { mutableStateOf<Map<String, String>?>(null) }
	var boxes by remember(account) { mutableStateOf<Map<String, String>?>(null) }
	var failed by remember { mutableStateOf(false) }
	var retry by remember { mutableStateOf(0) }
	val page = section
	val choices = if (page == Checklist.Visible) genres else boxes
	fun save(value: GenreOptions) {
		account.write(value)
		options = value
	}
	BackHandler(page != null) { lastSection = page; section = null }
	LaunchedEffect(account, page, retry) {
		failed = false
		if (page == null || choices != null) return@LaunchedEffect
		try {
			if (page == Checklist.Visible) genres = withContext(Dispatchers.IO) { api.genreChoices() }
			else boxes = withContext(Dispatchers.IO) {
				api.genreBoxSets().associate { it.id.toString() to it.cinemaTitle }
			}
		} catch (error: ApiClientException) {
			Timber.w(error, "Loading genre choices failed")
			failed = true
		} catch (error: IOException) {
			Timber.w(error, "Reading genre choices failed")
			failed = true
		}
	}
	key(page) {
		val first = remember { FocusRequester() }
		if (page == null || failed || choices != null) CinemaInitialFocus(first, failed)
		SettingsColumn {
			item { ListSection(headingContent = { Text(stringResource(page?.title ?: R.string.cinema_tab_genres)) }) }
			if (page == null) {
				item {
					ListButton(
						onClick = { save(options.copy(decades = !options.decades)) },
						headingContent = { Text(stringResource(R.string.genre_decades)) },
						trailingContent = { Checkbox(checked = options.decades) },
						modifier = if (lastSection == null) Modifier.focusKey("decades", first) else Modifier.focusKey("decades"),
					)
				}
				item {
					ListButton(
						onClick = { save(options.copy(showCollections = !options.showCollections)) },
						headingContent = { Text(stringResource(R.string.genre_show_collections)) },
						trailingContent = { Checkbox(checked = options.showCollections) },
						modifier = Modifier.focusKey("showCollections"),
					)
				}
				items(Checklist.entries) { entry ->
					ListButton(
						onClick = { section = entry },
						headingContent = { Text(stringResource(entry.title)) },
						modifier = if (lastSection == entry) Modifier.focusKey(entry.name, first) else Modifier.focusKey(entry.name),
					)
				}
			} else if (failed || choices.isNullOrEmpty()) {
				item {
					if (!failed && choices == null) Text(stringResource(R.string.loading))
					else ListButton(
						onClick = { genres = null; boxes = null; retry++ },
						headingContent = { Text(stringResource(R.string.genre_retry)) },
						captionContent = { Text(stringResource(if (failed) R.string.genre_error else R.string.genre_empty)) },
						modifier = Modifier.focusKey("retry", first),
					)
				}
			} else {
				fun change(ids: Set<String>, checked: Boolean) {
					fun Set<String>.changeTo(add: Boolean) = if (add) this + ids else this - ids
					save(when (page) {
						Checklist.Visible -> options.copy(hidden = options.hidden.changeTo(!checked))
						Checklist.Categories -> options.copy(categories = options.categories.changeTo(checked))
						Checklist.Grouping -> options.copy(ungrouped = options.ungrouped.changeTo(!checked))
					})
				}
				items(listOf(true, false)) { all ->
					ListButton(
						onClick = {
							val ids = if (page == Checklist.Grouping) choices.keys - options.categories else choices.keys
							change(ids, all)
						},
						headingContent = { Text(stringResource(if (all) R.string.genre_all else R.string.genre_none)) },
						modifier = if (all) Modifier.focusKey("bulk-all", first) else Modifier.focusKey("bulk-none"),
					)
				}
				items(choices.keys.toList(), key = { it }) { id ->
					val disabled = page == Checklist.Grouping && id in options.categories
					val checked = when (page) {
						Checklist.Visible -> id !in options.hidden
						Checklist.Categories -> id in options.categories
						Checklist.Grouping -> !disabled && id !in options.ungrouped
					}
					ListButton(
						enabled = !disabled,
						onClick = { change(setOf(id), !checked) },
						headingContent = { Text(choices.getValue(id)) },
						captionContent = if (disabled) ({ Text(stringResource(R.string.genre_used)) }) else null,
						trailingContent = { Checkbox(checked = checked) },
						modifier = Modifier.focusKey("choice-$id"),
					)
				}
			}
		}
	}
}
