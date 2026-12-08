package com.futo.music.images

import android.content.ContentResolver
import android.content.Context
import android.graphics.Point
import android.os.Bundle
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.AtomicFile
import com.futo.music.RootApplication
import com.futo.music.logging.Logger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class ArtworkCache internal constructor(
    context: Context,
    private val directory: File = File(context.cacheDir, "artwork"),
    private val maxBytes: Long = 128L * 1024 * 1024
) {
    private val resolver = context.applicationContext.contentResolver;
    private val appContext = context.applicationContext;
    private val lock = Any();
    private val entries = mutableMapOf<Source, Entry>();
    private val generations = mutableMapOf<Source, String>();
    private val pending = mutableMapOf<Request, Work>();
    private val failures = mutableMapOf<Request, Failure>();
    private val sequence = AtomicLong();
    private val workers = ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS, PriorityBlockingQueue());
    private val maintenance = Executors.newSingleThreadScheduledExecutor();
    private val ready = CompletableFuture<Unit>();
    private var saveScheduled = false;
    private var invalidatedBeforeReady = false;

    init {
        maintenance.execute {
            try {
                directory.mkdirs();
                readIndex();
            } catch (ex: Exception) {
                Logger.w("ArtworkCache", "Could not restore artwork cache: ${ex.message}");
            } finally {
                ready.complete(Unit);
            }
        };
    }

    fun request(source: Source): Request = synchronized(lock) {
        if (generations.size >= MAX_ENTRIES * 2) {
            val active = pending.keys.map { it.source }.toSet();
            val unused = generations.keys.filter { it !in entries && it !in active }.take(MAX_ENTRIES).toSet();
            unused.forEach { generations.remove(it); };
            failures.keys.removeAll { it.source in unused; };
        }
        val entry = entries[source];
        if (entry != null) { entry.accessedAt = System.currentTimeMillis(); scheduleSave(); };
        if (entry != null && expired(entry)) {
            entries[source] = entry.copy(checkedAt = 0);
            if (entry.checkedAt != 0L) generations.remove(source);
        }
        Request(source, generations.getOrPut(source) { UUID.randomUUID().toString() });
    };

    fun embeddedSource(uri: String, forPlayback: Boolean = false): Source? {
        val source = Source(uri, true);
        return if (resolve(request(source), forPlayback).fileName != null) source else null;
    }

    fun open(request: Request, forPlayback: Boolean = false): InputStream {
        repeat(2) {
            val entry = resolve(request, forPlayback);
            val name = entry.fileName ?: throw FileNotFoundException("No embedded artwork");
            try {
                return FileInputStream(File(directory, name));
            } catch (ex: FileNotFoundException) {
                synchronized(lock) {
                    if (entries[request.source] === entry) {
                        entries.remove(request.source);
                        scheduleSave();
                    }
                }
            }
        }
        throw FileNotFoundException("Cached artwork is unavailable");
    }

    // Scans invalidate revisions in memory. Unchanged files are reused after revalidation.
    fun invalidate() = synchronized(lock) {
        if (!ready.isDone) invalidatedBeforeReady = true;
        entries.replaceAll { _, entry -> entry.copy(checkedAt = 0) };
        generations.clear();
        failures.clear();
        scheduleSave();
    };

    private fun resolve(request: Request, forPlayback: Boolean): Entry {
        ready.get();
        val work = synchronized(lock) {
            checkCurrent(request);
            val entry = entries[request.source];
            if (entry != null && !expired(entry)) {
                entry.accessedAt = System.currentTimeMillis();
                scheduleSave();
                return entry;
            }
            failures[request]?.let {
                if (System.currentTimeMillis() < it.retryAt) throw IOException("Artwork temporarily unavailable", it.error);
                failures.remove(request);
            };
            pending[request]?.let { existing ->
                if (forPlayback && workers.queue.remove(existing)) {
                    existing.priority = 0;
                    workers.execute(existing);
                }
                return@synchronized existing;
            };
            Work(if (forPlayback) 0 else 1, sequence.incrementAndGet()) {
                try {
                    load(request);
                } catch (ex: Exception) {
                    synchronized(lock) {
                        if (isCurrent(request)) failures[request] = Failure(ex, System.currentTimeMillis() + 30_000);
                    }
                    throw ex;
                } finally {
                    synchronized(lock) { pending.remove(request); };
                }
            }.also { pending[request] = it; workers.execute(it); };
        };
        try {
            return work.get();
        } catch (ex: ExecutionException) {
            throw IOException("Could not load artwork", ex.cause);
        } catch (ex: InterruptedException) {
            Thread.currentThread().interrupt();
            throw IOException("Artwork request interrupted", ex);
        }
    }

    private fun load(request: Request): Entry {
        val previous = synchronized(lock) { checkCurrent(request); entries[request.source]; };
        val revision = revision(request.source);
        if (previous != null && revision != null && revision == previous.revision) {
            return synchronized(lock) {
                checkCurrent(request);
                previous.copy(checkedAt = System.currentTimeMillis()).also { entries[request.source] = it; scheduleSave(); };
            };
        }
        val fileName = UUID.randomUUID().toString() + ".img";
        val temporary = File(directory, "$fileName.tmp");
        val destination = File(directory, fileName);
        var published = false;
        try {
            directory.mkdirs();
            val found = if (request.source.embedded) {
                MediaMetadataRetriever().use { retriever ->
                    retriever.setDataSource(appContext, Uri.parse(request.source.uri));
                    retriever.embeddedPicture?.let { bytes ->
                        if (bytes.size > MAX_SOURCE_BYTES) throw IOException("Artwork exceeds cache entry limit");
                        temporary.outputStream().use { it.write(bytes); };
                        true;
                    } ?: false;
                };
            } else {
                val uri = Uri.parse(request.source.uri);
                val stream = when {
                    uri.scheme == "file" -> FileInputStream(File(uri.path!!));
                    // Legacy albumart URIs expose image bytes directly, not typed thumbnails.
                    uri.authority == MediaStore.AUTHORITY && "audio" in uri.pathSegments && "albumart" !in uri.pathSegments -> {
                        val options = Bundle().apply { putParcelable(ContentResolver.EXTRA_SIZE, Point(1024, 1024)); };
                        resolver.openTypedAssetFile(uri, "image/*", options, null)?.createInputStream();
                    }
                    else -> resolver.openInputStream(uri);
                } ?: throw FileNotFoundException("Artwork source unavailable");
                stream.use { input ->
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024);
                        var total = 0L;
                        while (true) {
                            val count = input.read(buffer);
                            if (count < 0) break;
                            total += count;
                            if (total > MAX_SOURCE_BYTES) throw IOException("Artwork exceeds cache entry limit");
                            output.write(buffer, 0, count);
                        }
                    }
                };
                true;
            };
            if (revision != revision(request.source)) throw IOException("Artwork source changed while reading");
            val size = if (found) temporary.length() else 0;
            if (found && (size == 0L || size > maxBytes)) throw IOException("Artwork does not fit in cache");
            if (found) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; };
                BitmapFactory.decodeFile(temporary.path, bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Invalid artwork image");
            }
            synchronized(lock) {
                checkCurrent(request);
                if (found && !temporary.renameTo(destination)) throw IOException("Could not publish cached artwork");
                val now = System.currentTimeMillis();
                val entry = Entry(request.source, revision, if (found) fileName else null, size, now, now);
                entries.put(request.source, entry)?.fileName?.let { deleteLater(it); };
                published = true;
                evict(request.source);
                scheduleSave();
                return entry;
            }
        } finally {
            temporary.delete();
            if (!published) destination.delete();
        }
    }

    private fun revision(source: Source): String? {
        val uri = Uri.parse(source.uri);
        if (uri.scheme == "file") {
            val file = File(uri.path ?: throw IOException("Invalid artwork URI"));
            if (!file.isFile) throw FileNotFoundException("Artwork source was deleted");
            return "${file.lastModified()}:${file.length()}";
        }
        if (uri.authority == MediaStore.AUTHORITY && "albumart" in uri.pathSegments) return null;
        val columns = if (DocumentsContract.isDocumentUri(appContext, uri))
            arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE)
        else if (uri.authority == MediaStore.AUTHORITY)
            arrayOf(MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.SIZE)
        else return null;
        try {
            resolver.query(uri, columns, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) throw FileNotFoundException("Artwork source was deleted");
                val modified = cursor.getColumnIndex(columns[0]);
                val size = cursor.getColumnIndex(columns[1]);
                if (modified >= 0 && size >= 0 && !cursor.isNull(modified) && !cursor.isNull(size) && cursor.getLong(modified) > 0)
                    return "${cursor.getLong(modified)}:${cursor.getLong(size)}";
            }
        } catch (ex: RuntimeException) {
            // Some document providers do not implement modification metadata.
            if (ex !is IllegalArgumentException && ex !is UnsupportedOperationException) throw ex;
        }
        return null;
    }

    private fun expired(entry: Entry): Boolean {
        val age = System.currentTimeMillis() - entry.checkedAt;
        return entry.checkedAt == 0L || age < 0 || age >= REVALIDATE_MS;
    }

    private fun isCurrent(request: Request): Boolean = generations[request.source] == request.generation;

    private fun checkCurrent(request: Request) {
        if (!isCurrent(request)) throw IOException("Artwork request was invalidated");
    }

    private fun evict(keep: Source? = null) {
        var size = entries.values.sumOf { it.size };
        for (entry in entries.values.sortedBy { it.accessedAt }) {
            if (size <= maxBytes && entries.size <= MAX_ENTRIES) break;
            if (entry.source == keep) continue;
            entries.remove(entry.source);
            size -= entry.size;
            entry.fileName?.let { deleteLater(it); };
        }
    }

    private fun deleteLater(name: String) {
        maintenance.execute { File(directory, name).delete(); };
    }

    private fun scheduleSave() {
        if (saveScheduled) return;
        saveScheduled = true;
        maintenance.schedule({
            val snapshot = synchronized(lock) {
                saveScheduled = false;
                entries.values.map { it.copy(); };
            };
            try {
                writeIndex(snapshot);
            } catch (ex: Exception) {
                Logger.w("ArtworkCache", "Could not save artwork index: ${ex.message}");
            }
        }, 5, TimeUnit.SECONDS);
    }

    private fun readIndex() {
        val file = AtomicFile(File(directory, "index.json"));
        val restored = mutableMapOf<Source, Entry>();
        try {
            val json = JSONObject(file.openRead().bufferedReader().use { it.readText(); });
            if (json.getInt("version") == 1) {
                val list = json.getJSONArray("entries");
                for (i in 0 until list.length()) {
                    val item = list.getJSONObject(i);
                    val source = Source(item.getString("uri"), item.getBoolean("embedded"));
                    val name = item.optString("file").takeIf { it.isNotEmpty() };
                    if (name != null && !CACHE_FILE.matches(name)) continue;
                    val size = item.getLong("size");
                    if (size < 0 || size > MAX_SOURCE_BYTES) continue;
                    restored[source] = Entry(source, item.optString("revision").takeIf { it.isNotEmpty() }, name,
                        size, item.getLong("checked"), item.getLong("accessed"));
                }
            }
        } catch (ex: Exception) {
            restored.clear();
        }
        val referenced = synchronized(lock) {
            if (invalidatedBeforeReady) restored.replaceAll { _, entry -> entry.copy(checkedAt = 0); };
            entries.putAll(restored);
            evict();
            entries.values.mapNotNull { it.fileName }.toSet();
        };
        directory.listFiles()?.filter { it.name.endsWith(".tmp") || (CACHE_FILE.matches(it.name) && it.name !in referenced) }
            ?.forEach { it.delete(); };
    }

    private fun writeIndex(snapshot: List<Entry>) {
        val list = JSONArray();
        for (entry in snapshot) {
            list.put(JSONObject().put("uri", entry.source.uri).put("embedded", entry.source.embedded)
                .put("revision", entry.revision ?: "").put("file", entry.fileName ?: "").put("size", entry.size)
                .put("checked", entry.checkedAt).put("accessed", entry.accessedAt));
        }
        directory.mkdirs();
        val file = AtomicFile(File(directory, "index.json"));
        val stream = file.startWrite();
        try {
            stream.write(JSONObject().put("version", 1).put("entries", list).toString().toByteArray(Charsets.UTF_8));
            file.finishWrite(stream);
        } catch (ex: Exception) {
            file.failWrite(stream);
            throw ex;
        }
    }

    data class Source(val uri: String, val embedded: Boolean = false);
    data class Request(val source: Source, val generation: String);
    private data class Entry(val source: Source, val revision: String?, val fileName: String?, val size: Long,
        val checkedAt: Long, var accessedAt: Long);
    private data class Failure(val error: Exception, val retryAt: Long);
    private class Work(var priority: Int, private val order: Long, load: () -> Entry) :
        FutureTask<Entry>(load), Comparable<Work> {
        override fun compareTo(other: Work): Int = compareValuesBy(this, other, { it.priority }, { it.order });
    }

    companion object {
        private const val MAX_SOURCE_BYTES = 32L * 1024 * 1024;
        private const val MAX_ENTRIES = 10_000;
        private const val REVALIDATE_MS = 5 * 60 * 1000L;
        private val CACHE_FILE = Regex("[a-f0-9-]{36}\\.img");
        val instance: ArtworkCache by lazy { ArtworkCache(RootApplication.applicationContext); };
    }
}
