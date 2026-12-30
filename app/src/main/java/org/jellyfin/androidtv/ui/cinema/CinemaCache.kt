package org.jellyfin.androidtv.ui.cinema

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.io.File
import java.io.IOException

@Serializable
internal data class HomePreview(
	val hero: List<BaseItemDto>,
	val resume: List<BaseItemDto>,
	val catalog: List<BaseItemDto>,
)

/** Private, disposable server/user directory. Never persist resolved URLs or credentials. */
@OptIn(ExperimentalSerializationApi::class)
internal class CinemaCache(private val directory: File) {
	private val json = Json { ignoreUnknownKeys = true }

	inline fun <reified T> read(key: String): T? {
		val file = File(directory, key)
		if (!file.isFile || System.currentTimeMillis() - file.lastModified() !in 0L..MAX_AGE_MS) return null
		return try {
			file.inputStream().buffered().use { json.decodeFromStream<T>(it) }
		} catch (error: IOException) {
			Timber.w(error, "Cannot read cinema cache")
			null
		} catch (error: IllegalArgumentException) {
			Timber.w(error, "Invalid cinema cache")
			null
		}
	}

	inline fun <reified T> write(key: String, value: T) {
		try {
			directory.mkdirs()
			val temp = File.createTempFile("cinema", ".tmp", directory)
			try {
				temp.outputStream().buffered().use { json.encodeToStream(value, it) }
				if (!temp.renameTo(File(directory, key))) Timber.w("Cannot replace cinema cache")
			} finally {
				if (temp.exists() && !temp.delete()) Timber.w("Cannot remove temporary cinema cache")
			}
		} catch (error: IOException) {
			Timber.w(error, "Cannot write cinema cache")
		} catch (error: SerializationException) {
			Timber.w(error, "Cannot encode cinema cache")
		}
	}

	fun invalidate() {
		directory.listFiles()?.forEach { if (!it.delete()) Timber.w("Cannot invalidate cinema cache entry") }
	}

	companion object {
		const val MAX_AGE_MS = 5 * 60_000L
	}
}
