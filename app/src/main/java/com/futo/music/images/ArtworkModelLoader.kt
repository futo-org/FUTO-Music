package com.futo.music.images

import android.graphics.drawable.Drawable
import android.net.Uri
import com.bumptech.glide.Glide
import com.futo.music.RootApplication
import com.bumptech.glide.Priority
import com.bumptech.glide.RequestBuilder
import com.bumptech.glide.RequestManager
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.data.DataFetcher
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.model.ModelLoader
import com.bumptech.glide.load.model.ModelLoaderFactory
import com.bumptech.glide.load.model.MultiModelLoaderFactory
import com.bumptech.glide.signature.ObjectKey
import java.io.InputStream
import java.io.IOException

class ArtworkModelLoader : ModelLoader<ArtworkCache.Request, InputStream> {
    override fun handles(model: ArtworkCache.Request): Boolean = true;

    override fun buildLoadData(model: ArtworkCache.Request, width: Int, height: Int, options: Options): ModelLoader.LoadData<InputStream> =
        ModelLoader.LoadData(ObjectKey(model), Fetcher(model));

    class Factory : ModelLoaderFactory<ArtworkCache.Request, InputStream> {
        override fun build(multiFactory: MultiModelLoaderFactory): ModelLoader<ArtworkCache.Request, InputStream> = ArtworkModelLoader();
        override fun teardown() {};
    }

    companion object {
        private val registration: Unit by lazy {
            Glide.get(RootApplication.applicationContext).registry.prepend(
                ArtworkCache.Request::class.java, InputStream::class.java, Factory());
            Unit;
        };

        fun register() { registration; };
    }

    private class Fetcher(private val request: ArtworkCache.Request) : DataFetcher<InputStream> {
        private var stream: InputStream? = null;
        @Volatile private var cancelled = false;

        override fun loadData(priority: Priority, callback: DataFetcher.DataCallback<in InputStream>) {
            try {
                if (cancelled) return;
                val opened = ArtworkCache.instance.open(request, priority == Priority.IMMEDIATE || priority == Priority.HIGH);
                synchronized(this) {
                    if (cancelled) opened.close();
                    else { stream = opened; callback.onDataReady(opened); };
                }
            } catch (ex: Exception) {
                if (!cancelled) callback.onLoadFailed(ex);
            }
        }

        override fun cleanup() = synchronized(this) {
            try { stream?.close(); } catch (_: IOException) { }
            stream = null;
        };

        override fun cancel() { cancelled = true; };
        override fun getDataClass(): Class<InputStream> = InputStream::class.java;
        override fun getDataSource(): DataSource = DataSource.LOCAL;
    }
}

fun RequestManager.loadArtwork(value: Any?): RequestBuilder<Drawable> {
    val source = when (value) {
        is ArtworkCache.Source -> value;
        is String, is Uri -> {
            val uri = if (value is Uri) value else Uri.parse(value as String);
            if (uri.scheme == "file" || uri.scheme == "content")
                ArtworkCache.Source(uri.toString()) else null;
        }
        else -> null;
    };
    return if (source != null) {
        ArtworkModelLoader.register();
        load(ArtworkCache.instance.request(source)).diskCacheStrategy(DiskCacheStrategy.NONE);
    } else load(value);
}
