package app.rch.importer

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import app.rch.domain.Sport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Single files waiting to be imported (SPEC §10.2), from the file picker, "Open with" or "Share".
 * Each is copied at once, while the app still may read it, and read once to learn its sport:
 * the import screen asks only when a file does not say.
 */
class ImportInbox(private val app: Application, private val scope: CoroutineScope) {

    /** A received file; [readable] false when it is no GPX, TCX or FIT. */
    data class Entry(val name: String, val sport: Sport?, val startTime: Long?, val readable: Boolean)

    private val root = File(app.cacheDir, "import")
    private val folder = File(root, "inbox")
    private val lock = Mutex()

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    private val _copying = MutableStateFlow(false)
    val copying: StateFlow<Boolean> = _copying.asStateFlow()

    private val _openRequested = MutableStateFlow(false)

    /** True after files came from another app, until the import screen is open. */
    val openRequested: StateFlow<Boolean> = _openRequested.asStateFlow()

    init {
        // Left by a process that ended before they were imported.
        scope.launch(Dispatchers.IO) { lock.withLock { folder.deleteRecursively() } }
    }

    /** From "Open with" or "Share": the files, and the import screen. */
    fun receive(uris: List<Uri>) {
        add(uris)
        _openRequested.value = true
    }

    fun opened() {
        _openRequested.value = false
    }

    fun add(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _copying.value = true
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                try {
                    folder.mkdirs()
                    for (uri in uris.take(MAX_FILES)) {
                        val entry = copy(uri)
                        _entries.update { it + entry }
                    }
                } finally {
                    _copying.value = false
                }
            }
        }
    }

    fun clear() {
        _entries.value = emptyList()
        scope.launch(Dispatchers.IO) { lock.withLock { folder.deleteRecursively() } }
    }

    /** Hands the readable files over to an import job, in a folder of their own; null if none. */
    suspend fun take(): File? = lock.withLock {
        _entries.value = emptyList()
        val job = File(root, UUID.randomUUID().toString())
        if (folder.listFiles().isNullOrEmpty() || !folder.renameTo(job)) {
            folder.deleteRecursively()
            null
        } else {
            job
        }
    }

    private fun copy(uri: Uri): Entry {
        val (shownName, size) = describe(uri)
        val name = shownName.ifBlank { "file" }
        val target = freeName(safeName(name))
        try {
            if (size != null && size > MAX_BYTES) throw IOException("Too large")
            val input = app.contentResolver.openInputStream(uri) ?: throw IOException("No stream")
            input.use { from ->
                target.outputStream().use { to ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = from.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) throw IOException("Too large")
                        to.write(buffer, 0, n)
                    }
                }
            }
            val file = target.inputStream().use { TrackFiles.read(it) }
            val readable = file.segments.any { it.isNotEmpty() }
            if (!readable) target.delete()
            return Entry(name, file.sport, file.startTime, readable)
        } catch (_: Exception) {
            // Unreadable, too large or not a track: listed, but not imported.
            target.delete()
            return Entry(name, null, null, false)
        }
    }

    private fun describe(uri: Uri): Pair<String, Long?> = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val name = c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(c::getString).orEmpty()
            val size = c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let(c::getLong)
            name to size
        }
    }.getOrNull() ?: ((uri.lastPathSegment?.substringAfterLast('/').orEmpty()) to null)

    private fun safeName(name: String): String =
        name.map { if (it.isLetterOrDigit() || it in "._- ()") it else '_' }.joinToString("").take(NAME_MAX).ifBlank { "file" }

    private fun freeName(name: String): File {
        var file = File(folder, name)
        var n = 2
        while (file.exists()) {
            val dot = name.indexOf('.').takeIf { it > 0 } ?: name.length
            file = File(folder, name.substring(0, dot) + " ($n)" + name.substring(dot))
            n++
        }
        return file
    }

    private companion object {
        const val MAX_FILES = 200
        const val MAX_BYTES = 200L * 1024 * 1024
        const val NAME_MAX = 100
    }
}
