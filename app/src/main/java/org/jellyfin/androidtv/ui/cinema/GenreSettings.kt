package org.jellyfin.androidtv.ui.cinema

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.triStateToggleable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.genresApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.koin.compose.koinInject
import timber.log.Timber
import java.io.IOException

internal class GenreAccount(context: Context, val name: String) {
	private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

	fun read(): GenreOptions {
		val curated = prefs.getStringSet("categories", null).orEmpty()
		val legacy = if (prefs.contains("excludedCollections")) emptySet() else curated
		val sections = prefs.getStringSet("sections", null)
		val automatic = prefs.getStringSet("automatic", null)
		return GenreOptions(
			showCollections = prefs.getBoolean("showCollections", true),
			sections = GenreSection.entries.filterTo(mutableSetOf()) {
				sections?.contains(it.name) ?: (it != GenreSection.Decades || prefs.getBoolean("decades", true))
			},
			automatic = automaticGenres.filterTo(mutableSetOf()) { automatic == null || it.name in automatic },
			hidden = prefs.getStringSet("hidden", null).orEmpty(),
			categories = curated,
			ungrouped = prefs.getStringSet("ungrouped", null).orEmpty() + legacy,
			excludedCollections = prefs.getStringSet("excludedCollections", null) ?: legacy,
		)
	}

	fun write(options: GenreOptions) = prefs.edit {
		putBoolean("showCollections", options.showCollections)
		putStringSet("sections", options.sections.map { it.name }.toSet())
		putStringSet("automatic", options.automatic.map { it.name }.toSet())
		putStringSet("excludedCollections", options.excludedCollections)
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
	Sections(R.string.genre_sections), Automatic(R.string.genre_auto), Assign(R.string.genre_assign), Visible(R.string.genre_visible)
}

internal val GenreSection.labelId get() = when (this) {
	GenreSection.Genres -> R.string.cinema_tab_genres
	GenreSection.Decades -> R.string.genre_decades
	GenreSection.Collections -> R.string.cinema_tab_collections
	GenreSection.Discover -> R.string.genre_discover
}

private enum class Assignment(val title: Int) {
	Stack(R.string.genre_stacks), Collections(R.string.cinema_tab_collections), Discover(R.string.genre_discover);

	fun checked(options: GenreOptions, id: String) = when (this) {
		Stack -> id !in options.ungrouped
		Collections -> id !in options.excludedCollections
		Discover -> id in options.categories
	}

	fun update(options: GenreOptions, ids: Set<String>, enabled: Boolean) = when (this) {
		Stack -> options.copy(ungrouped = if (enabled) options.ungrouped - ids else options.ungrouped + ids)
		Collections -> options.copy(excludedCollections = if (enabled) options.excludedCollections - ids else options.excludedCollections + ids)
		Discover -> options.copy(categories = if (enabled) options.categories + ids else options.categories - ids)
	}
}

@Composable
private fun AssignmentRow(name: String, ids: Set<String>, options: GenreOptions, first: FocusRequester?, save: (GenreOptions) -> Unit) {
	val colors = JellyfinTheme.colorScheme
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
		Text(name, Modifier.weight(1.5f), fontSize = 13.sp)
		for (column in Assignment.entries) {
			val count = ids.count { column.checked(options, it) }
			val state = when (count) {
				0 -> ToggleableState.Off
				ids.size -> ToggleableState.On
				else -> ToggleableState.Indeterminate
			}
			val title = stringResource(column.title)
			var focused by remember { mutableStateOf(false) }
			val id = "${column.name}-${if (first != null) "all" else ids.single()}"
			val focus = if (first != null && column == Assignment.Stack) Modifier.focusKey(id, first) else Modifier.focusKey(id)
			Column(
				Modifier.weight(1f).then(focus).onFocusChanged { focused = it.isFocused }
					.background(if (focused) colors.buttonFocused else Color.Transparent, JellyfinTheme.shapes.small)
					.semantics { contentDescription = "$name, $title" }
					.triStateToggleable(state, role = Role.Checkbox) { save(column.update(options, ids, state != ToggleableState.On)) }
					.padding(vertical = 10.dp),
				horizontalAlignment = Alignment.CenterHorizontally,
			) {
				val color = if (focused) colors.onButtonFocused else colors.onButton
				if (first != null) Text(title, fontSize = 12.sp, color = color)
				Box(contentAlignment = Alignment.Center) {
					Checkbox(state == ToggleableState.On, containerColor = color,
						contentColor = if (focused) colors.buttonFocused else colors.background)
					if (state == ToggleableState.Indeterminate) Box(Modifier.size(10.dp, 2.dp).background(color))
				}
			}
		}
	}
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
	val choices = when (page) {
		Checklist.Visible -> genres
		Checklist.Assign -> boxes
		else -> emptyMap()
	}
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
				api.genreBoxSets().associate { box ->
					val count = box.childCount ?: run {
						val page by api.itemsApi.getItems(
							parentId = box.id, limit = 1, enableTotalRecordCount = true,
							enableImages = false, enableUserData = false, collapseBoxSetItems = false,
						)
						page.totalRecordCount
					}
					box.id.toString() to "${box.cinemaTitle} ($count)"
				}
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
				items(Checklist.entries) { entry ->
					ListButton(
						onClick = { section = entry },
						headingContent = { Text(stringResource(entry.title)) },
						modifier = if ((lastSection ?: Checklist.Sections) == entry) Modifier.focusKey(entry.name, first) else Modifier.focusKey(entry.name),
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
			} else if (page == Checklist.Sections || page == Checklist.Automatic) {
				val labels = if (page == Checklist.Sections) GenreSection.entries.associate { it.name to it.labelId }
				else linkedMapOf(
					GenreKind.Short.name to R.string.genre_short_setting, GenreKind.Long.name to R.string.genre_long_setting,
					GenreKind.Rated.name to R.string.genre_rated_setting, GenreKind.Added.name to R.string.genre_added_setting,
				)
				items(labels.keys.toList()) { id ->
					val checked = if (page == Checklist.Sections) GenreSection.valueOf(id) in options.sections
					else GenreKind.valueOf(id) in options.automatic
					ListButton(
						onClick = {
							fun <T> Set<T>.toggle(value: T) = if (checked) this - value else this + value
							save(if (page == Checklist.Sections) options.copy(sections = options.sections.toggle(GenreSection.valueOf(id)))
							else options.copy(automatic = options.automatic.toggle(GenreKind.valueOf(id))))
						},
						headingContent = { Text(stringResource(labels.getValue(id))) },
						trailingContent = { Checkbox(checked) },
						modifier = if (id == labels.keys.first()) Modifier.focusKey(id, first) else Modifier.focusKey(id),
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
			} else if (page == Checklist.Assign) {
				item { AssignmentRow(stringResource(R.string.genre_collection), choices.keys, options, first, ::save) }
				items(choices.keys.toList(), key = { it }) { id ->
					AssignmentRow(choices.getValue(id), setOf(id), options, null, ::save)
				}
			} else {
				items(listOf(true, false)) { all ->
					ListButton(
						onClick = { save(options.copy(hidden = if (all) options.hidden - choices.keys else options.hidden + choices.keys)) },
						headingContent = { Text(stringResource(if (all) R.string.genre_all else R.string.genre_none)) },
						modifier = if (all) Modifier.focusKey("bulk-all", first) else Modifier.focusKey("bulk-none"),
					)
				}
				items(choices.keys.toList(), key = { it }) { id ->
					val checked = id !in options.hidden
					ListButton(
						onClick = { save(options.copy(hidden = if (checked) options.hidden + id else options.hidden - id)) },
						headingContent = { Text(choices.getValue(id)) },
						trailingContent = { Checkbox(checked = checked) },
						modifier = Modifier.focusKey("choice-$id"),
					)
				}
			}
		}
	}
}
