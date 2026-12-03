package com.futo.music.ui.views.images

import android.view.View
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.futo.music.logging.Logger
import com.futo.music.models.playable.IPlayable
import com.futo.music.states.StateApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlayableThumbnailLoader(private val imageView: ImageView) : View.OnAttachStateChangeListener {
    private val requests = Glide.with(imageView);
    private var playable: IPlayable? = null;
    private var placeholder = 0;
    private var job: Job? = null;
    private var version = 0L;

    init {
        imageView.addOnAttachStateChangeListener(this);
    }

    fun load(item: IPlayable, fallback: Int) {
        cancel();
        playable = item;
        placeholder = fallback;
        imageView.setImageResource(placeholder);
        if (imageView.isAttachedToWindow)
            start();
    }

    fun clear() {
        playable = null;
        cancel();
    }

    override fun onViewAttachedToWindow(view: View) {
        if (job == null)
            start();
    }

    override fun onViewDetachedFromWindow(view: View) {
        cancel();
    }

    private fun start() {
        val item = playable ?: return;
        val requestVersion = version;
        imageView.setImageResource(placeholder);
        job = StateApp.instance.scopeOrNull?.launch(Dispatchers.Main.immediate) {
            try {
                val image = withContext(thumbnailDispatcher) { item.getImage(); };
                if (version == requestVersion && imageView.isAttachedToWindow) {
                    if (image?.isEmpty == false)
                        image.setImageView(imageView, placeholder);
                    else
                        imageView.setImageResource(placeholder);
                }
            }
            catch (ex: CancellationException) {
                throw ex;
            }
            catch (ex: Exception) {
                Logger.w("PlayableThumbnail", "Failed to load thumbnail: ${ex.message}");
            }
        };
    }

    private fun cancel() {
        version++;
        job?.cancel();
        job = null;
        requests.clear(imageView);
    }

    companion object {
        // Bound native artwork reads separately so they cannot occupy the library's IO queue.
        private val thumbnailDispatcher = Dispatchers.IO.limitedParallelism(4);
    }
}
