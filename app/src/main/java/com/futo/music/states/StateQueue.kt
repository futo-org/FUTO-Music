package com.futo.music.states

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import com.futo.music.UIDialogs
import com.futo.music.constructs.Event1
import com.futo.music.logic.PlayerManager
import com.futo.music.models.playable.IPlayable
import com.futo.music.models.playable.IPlayableTrack
import com.futo.music.models.playable.PlayableDescriptor
import com.futo.music.models.playable.QueueType
import com.futo.music.models.playable.Vibe
import com.futo.music.services.PlaybackService
import com.futo.music.storage.db.DBAlbum
import com.futo.music.storage.db.DBArtist
import com.futo.music.storage.db.DBPlaylist
import com.futo.music.storage.db.DBTrack
import com.futo.music.storage.file.FragmentedStorage
import com.futo.music.storage.file.ManagedStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random


@OptIn(UnstableApi::class)
class StateQueue {

    val _queue: MutableList<IPlayableTrack> = mutableListOf();
    val isQueueEmpty: Boolean get() = _queue.isEmpty();
    val isShuffleEnabled: Boolean get() = _queuePlayer?.shuffleModeEnabled == true;

    var queueType: QueueType = QueueType.Unknown
        private set;

    val onQueueChanged = Event1<List<IPlayableTrack>>();

    private var _player: PlayerManager? = null;
    private var _queuePlayer: Player? = null;
    private val _playNext = mutableListOf<Any>();
    private var _currentUid: Any? = null;
    private var _queueOrder: List<Int>? = null;
    private val _queueEditMutex = Mutex();
    private val _queueVersion = AtomicLong();
    private var _activeQueueVersion = 0L;
    private val _queueListener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            updateQueueOrder();
        }
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            updateQueueOrder();
            applyPlayNextOrder();
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = _queuePlayer ?: return;
            val uid = if (player.mediaItemCount > 0) windowUid(player.currentMediaItemIndex) else null;
            if (uid != _currentUid) {
                if (uid != null && _playNext.firstOrNull() == uid)
                    _playNext.removeAt(0);
                else
                    _playNext.clear();
            }
            _currentUid = uid;
        }
    };

    private var _lastSetQueuePlayable: IPlayable? = null;
    private var _lastSetMediaItems: List<MediaItem>? = null;

    private var _reasons: List<String?>? = null;

    private val _lastSetQueuePlayableDescriptor: ManagedStore<PlayableDescriptor?> = FragmentedStorage.storeJson<PlayableDescriptor?>("lastPlayable").load();

    fun setPlayer(manager: PlayerManager) {
        val player = PlaybackService.resolveLocalPlayer(manager.player);
        _queuePlayer?.removeListener(_queueListener);
        _player = manager;
        _queuePlayer = player;
        player.addListener(_queueListener);
        updateQueueOrder();
    }

    fun onPlayerReleased(player: Player) {
        if (_queuePlayer !== player)
            return;
        player.removeListener(_queueListener);
        _queuePlayer = null;
        _playNext.clear();
        _currentUid = null;
    }

    fun getRecommendationReason(queueIndex: Int): String? {
        return _reasons?.elementAtOrNull(queueIndex);
    }

    fun restoreQueue(context: Context) {
        if (synchronized(_queue) { _queue.isNotEmpty() })
            return;
        val item = _lastSetQueuePlayableDescriptor.getItems().firstOrNull();
        if(item != null)
        {
            val restored = item.restore(context);
            if(restored != null) {
                val mediaItems = restored.tracks.map { it.getMediaItem() };
                synchronized(_queue) {
                    if (_queue.isNotEmpty())
                        return;
                    _lastSetQueuePlayable = restored.item;
                    if (mediaItems.isNotEmpty())
                        _lastSetMediaItems = mediaItems;
                }
            }
        }
    }
    fun setPersistentQueue(playable: IPlayable, tracks: List<IPlayableTrack>) {
        _lastSetQueuePlayableDescriptor.saveAllAsync(listOf(PlayableDescriptor(
            playable.type,
            tracks.mapNotNull { it.getItemId()?.toLongOrNull() },
            if(playable is DBAlbum)
                playable.id
            else if(playable is DBArtist)
                playable.id
            else if(playable is DBTrack)
                playable.id
            else if(playable is DBPlaylist)
                playable.id
            else
                -1
        )));
    }
    fun clearPersistentQueue() {
        _lastSetQueuePlayableDescriptor.saveAllAsync(listOf());
    }


    fun setLastMediaItems(items: List<MediaItem>) {
        _lastSetMediaItems = items;
    }
    fun getLastMediaItems(): List<MediaItem>? {
        return _lastSetMediaItems;
    }
    //Hackfix for missing data temporarily
    fun restoreMediaItem(item: MediaItem?): MediaItem? {
        if(item == null)
            return null;
        if(item.localConfiguration?.uri != null) {
            val original =
                PlaybackService.getLastMediaItems().find { it.localConfiguration?.uri != null && it.localConfiguration?.uri == item.localConfiguration?.uri } ?:
                _lastSetMediaItems?.find { it.localConfiguration?.uri != null && it.localConfiguration?.uri == item.localConfiguration?.uri };
            if(original != null)
                return original;
        }
        return item;
    }

    fun getQueuePlayable(): IPlayable? = _lastSetQueuePlayable;
    fun getQueue(): List<IPlayableTrack> {
        synchronized(_queue) {
            return getQueueOrder().map { _queue[it] };
        }
    }

    private fun setQueueState(items: List<IPlayableTrack>, playable: IPlayable?, reasons: List<String?>?) {
        synchronized(_queue) {
            _queue.clear();
            _queue.addAll(items);
            _reasons = reasons;
            _lastSetQueuePlayable = playable;
        }
    }
    fun setQueue(context: Context, playable: IPlayable, cb: ((List<IPlayableTrack>)->Unit)? = null, index: Int = -1) {
        val version = _queueVersion.incrementAndGet();
        StateApp.instance.scopeOrNull?.launch(Dispatchers.IO) {
            try {
                val items = playable.getTracks(context);
                if (version != _queueVersion.get())
                    return@launch;
                if (items.isEmpty()) {
                    cb?.invoke(items);
                    return@launch;
                }

                require(index == -1 || index in items.indices) { "Selected track is no longer in this collection" };

                if(playable is DBAlbum)
                    StateDatabase.instance.setPlayedAlbum(playable.id);
                else if(playable is DBArtist)
                    StateDatabase.instance.setPlayedArtist(playable.id);
                else if(playable is DBTrack)
                    StateDatabase.instance.setPlayedTrack(playable.id, true);
                else if(playable is DBPlaylist)
                    StateDatabase.instance.setPlayedPlaylist(playable.id);

                val reasons = if (playable is Vibe) playable.recomReasons else null;
                val mediaItems = items.map { it.getMediaItem() };
                require(mediaItems.all { it.localConfiguration != null }) { "Track has no playback URI" };
                withContext(Dispatchers.Main) {
                    if (version != _queueVersion.get())
                        return@withContext;

                    queueType = if (playable is Vibe) playable.vibeType else QueueType.Unknown;
                    if (queueType == QueueType.Shuffle || queueType == QueueType.SmartShuffle)
                        _queuePlayer?.shuffleModeEnabled = false;

                    _activeQueueVersion = version;
                    _playNext.clear();
                    setQueueState(items, playable, reasons);
                    setLastMediaItems(mediaItems);
                    if (index >= 0)
                        _queuePlayer?.setMediaItems(mediaItems, index, 0);
                    else
                        _queuePlayer?.setMediaItems(mediaItems);
                    _queuePlayer?.prepare();
                    _queuePlayer?.play();
                    setPersistentQueue(playable, items);
                    onQueueChanged.emit(getQueue());
                }
                if (version == _queueVersion.get())
                    cb?.invoke(items);
            }
            catch (ex: CancellationException) {
                throw ex;
            }
            catch (ex: Exception) {
                if (version == _queueVersion.get())
                    UIDialogs.appToast("Failed to load queue\n" + ex.message);
            }
        }
    }

    fun clearQueue() {
        _queueVersion.incrementAndGet();
        _playNext.clear();
        synchronized(_queue) {
            _queue.clear();
            _reasons = null;
            _lastSetQueuePlayable = null;
            setLastMediaItems(listOf());
            clearPersistentQueue();
        }
        _queuePlayer?.clearMediaItems();
        onQueueChanged.emit(listOf());
    }

    fun removeQueueItem(item: IPlayableTrack) = removeQueueItem(getQueue().indexOf(item));

    fun removeQueueItem(index: Int) {
        val player = _queuePlayer ?: return;
        val mediaIndex = getQueueOrder().getOrNull(index) ?: return;
        val currentQueue = synchronized(_queue) { _queue.toMutableList() };
        if (mediaIndex >= player.mediaItemCount)
            return;
        val reasons = _reasons?.let { existing -> currentQueue.indices.map { existing.getOrNull(it) }.toMutableList(); };
        currentQueue.removeAt(mediaIndex);
        reasons?.removeAt(mediaIndex);
        setQueueState(currentQueue, _lastSetQueuePlayable, reasons);
        player.removeMediaItem(mediaIndex);
        persistEditedQueue(getQueue());
        onQueueChanged.emit(getQueue());
    }

    fun moveQueueItem(from: Int, to: Int) {
        if (_queuePlayer == null || from == to || from !in _queue.indices || to !in _queue.indices)
            return;
        moveQueueItem(from, to, null);
        val next = getQueueOrder().drop((getCurrentIndex() ?: -1) + 1).take(_playNext.size).map { windowUid(it) };
        if (next != _playNext)
            _playNext.clear();
    }

    fun setQueueCurrent(track: IPlayableTrack) = setQueueCurrent(getQueue().indexOf(track));

    fun setQueueCurrent(index: Int) {
        val player = _queuePlayer ?: return;
        val mediaIndex = getQueueOrder().getOrNull(index) ?: return;
        if (mediaIndex < player.mediaItemCount)
            player.seekTo(mediaIndex, 0);
    }

    fun getCurrentIndex(): Int? = getQueueOrder().indexOf(_queuePlayer?.currentMediaItemIndex).takeIf { it >= 0 };

    fun getCurrentTrack(): IPlayableTrack? = getCurrentIndex()?.let { getQueue().getOrNull(it) };

    fun setQueueModify(context: Context, playable: IPlayable) {
        StateApp.instance.scopeOrNull?.launch(Dispatchers.IO) {
            if(playable is DBAlbum)
                StateDatabase.instance.setPlayedAlbum(playable.id);
            else if(playable is DBArtist)
                StateDatabase.instance.setPlayedArtist(playable.id);
            else if(playable is DBTrack)
                StateDatabase.instance.setPlayedTrack(playable.id, true);
            else if(playable is DBPlaylist)
                StateDatabase.instance.setPlayedPlaylist(playable.id);


            val items = playable.getTracks(context);
            setQueueModify(context, items);
        }
    }
    fun setQueueModify(context: Context, items: List<IPlayableTrack>) {

        val currentPlayable = getQueuePlayable() ?: return;
        val oldCurrentIndex = _queuePlayer?.currentMediaItemIndex ?: return setQueue(context, currentPlayable);
        val currentPlaying = getCurrentTrack() ?: return setQueue(context, currentPlayable);

        setPersistentQueue(currentPlayable, items)

        val oldQueue = _queue.toMutableList();
        val newQueue: List<IPlayableTrack>;
        synchronized(_queue) {
            _queue.clear();
            _queue.addAll(items);
            _reasons = null;
            _lastSetQueuePlayable = currentPlayable;
            newQueue = _queue.toList();
        }
        val currentPlayingNew = newQueue.find { it.getItemId() != null && it.getItemId() == currentPlaying.getItemId() } ?: setQueue(context, currentPlayable);
        val newCurrentIndex = newQueue.indexOf(currentPlayingNew);

        StateApp.instance.scopeOrNull?.launch(Dispatchers.IO) {
            val mediaItems = newQueue.map { it.getMediaItem() }
            withContext(Dispatchers.Main) {
                setLastMediaItems(mediaItems);
                StateApp?.instance?.scopeOrNull?.launch(Dispatchers.Main) {
                    val player = _player ?: return@launch;

                    //Reconstruct new queue without touching current item
                    var addedCount = 0;
                    var handled = HashSet<IPlayableTrack>();
                    for(newPos in 0..<newQueue.size) {
                        val item = newQueue[newPos];
                        val oldPos = oldQueue.indexOfFirst { it.getItemId() != null && it.getItemId() == item.getItemId() }
                        val itemOld = oldQueue.getOrNull(oldPos);
                        if(itemOld != null && !handled.contains(itemOld)) {
                                handled.add(itemOld)
                                player.player.moveMediaItem(oldPos, newPos);
                                Collections.swap(oldQueue, oldPos, newPos);
                        }
                        else {
                            player.player.addMediaItem(newPos, mediaItems[newPos]);
                            oldQueue.add(newPos, item);
                            addedCount++;
                        }
                    }
                    /*
                    for (i in 0..<oldCurrentIndex)
                        player.player.removeMediaItem(i);
                    for (i in 1+oldCurrentIndex..<player.player.mediaItemCount - 1)
                        player.player.removeMediaItem(i);
                    for (i in 0..<newCurrentIndex)
                        player.player.addMediaItem(i, mediaItems[i]);
                    for (i in newCurrentIndex + 1..<newQueue.size)
                        player.player.addMediaItem(i, mediaItems[i]);
                    */
                }
                onQueueChanged.emit(newQueue);
            }
        }
    }


    fun setQueuePlayNext(context: Context, playable: IPlayableTrack) = queueTrack(playable, true);

    fun setQueueAdd(context: Context, playable: IPlayableTrack) = queueTrack(playable, false);

    private fun windowUid(index: Int): Any = _queuePlayer!!.currentTimeline.getWindow(index, Timeline.Window()).uid;

    private fun applyPlayNextOrder() {
        val player = _queuePlayer ?: return;
        val uids = (0 until player.mediaItemCount).map { windowUid(it) };
        _playNext.retainAll(uids.toSet());
        for (uid in _playNext.asReversed().toList()) {
            val mediaIndex = (0 until player.mediaItemCount).firstOrNull { windowUid(it) == uid } ?: continue;
            val from = getQueueOrder().indexOf(mediaIndex);
            val current = getCurrentIndex() ?: return;
            if (from >= 0 && from != current)
                moveQueueItem(from, if (from < current) current else current + 1, player.currentMediaItemIndex);
        }
    }

    private fun getQueueOrder(): List<Int> {
        return synchronized(_queue) {
            _queueOrder?.takeIf { it.size == _queue.size } ?: _queue.indices.toList();
        };
    }

    private fun updateQueueOrder() {
        val player = _queuePlayer ?: return;
        val timeline = player.currentTimeline;
        val order = mutableListOf<Int>();
        val shuffle = player.shuffleModeEnabled;
        var index = timeline.getFirstWindowIndex(shuffle);
        while (index != C.INDEX_UNSET) {
            order.add(index);
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffle);
        }
        synchronized(_queue) {
            _queueOrder = order;
        }
        val uids = (0 until player.mediaItemCount).map { windowUid(it) }.toSet();
        _playNext.retainAll(uids);
        onQueueChanged.emit(getQueue());
    }

    private fun moveQueueItem(from: Int, to: Int, afterMediaIndex: Int?) {
        val player = _queuePlayer ?: return;
        val order = getQueueOrder().toMutableList();
        if (from !in order.indices || to !in order.indices || player.mediaItemCount != order.size)
            return;
        if (from == to && afterMediaIndex == null)
            return;
        if (player.shuffleModeEnabled && player !is ExoPlayer)
            return;

        val mediaFrom = order[from];
        val target = afterMediaIndex ?: order[to];
        val moveAfter = afterMediaIndex != null || from < to;
        val mediaTo = if (moveAfter) target + (if (mediaFrom > target) 1 else 0)
            else target - (if (mediaFrom < target) 1 else 0);
        val currentQueue = synchronized(_queue) { _queue.toMutableList() };
        val reasons = _reasons?.let { existing -> currentQueue.indices.map { existing.getOrNull(it) }.toMutableList(); };
        currentQueue.add(mediaTo, currentQueue.removeAt(mediaFrom));
        reasons?.add(mediaTo, reasons.removeAt(mediaFrom));

        val mediaOrder = order.indices.toMutableList();
        mediaOrder.add(mediaTo, mediaOrder.removeAt(mediaFrom));
        val newIndices = IntArray(order.size);
        mediaOrder.forEachIndexed { index, oldIndex -> newIndices[oldIndex] = index; };
        order.add(to, order.removeAt(from));

        setQueueState(currentQueue, _lastSetQueuePlayable, reasons);
        player.moveMediaItem(mediaFrom, mediaTo);
        if (player.shuffleModeEnabled && player is ExoPlayer)
            player.setShuffleOrder(DefaultShuffleOrder(order.map { newIndices[it] }.toIntArray(), System.nanoTime()));
        updateQueueOrder();
        persistEditedQueue(getQueue());
    }

    private fun persistEditedQueue(queue: List<IPlayableTrack>) {
        val player = _queuePlayer ?: return;
        setLastMediaItems((0 until player.mediaItemCount).map { player.getMediaItemAt(it) });
        if (queue.isEmpty()) clearPersistentQueue();
        else _lastSetQueuePlayable?.let { setPersistentQueue(it, queue); };
    }

    private fun queueTrack(playable: IPlayableTrack, playNext: Boolean) {
        if (_lastSetQueuePlayable == null)
            return;
        val player = _queuePlayer ?: return;
        val version = _queueVersion.get();
        val activeVersion = _activeQueueVersion;
        StateApp.instance.scopeOrNull?.launch(Dispatchers.Main) {
            _queueEditMutex.withLock {
                try {
                    if (version != _queueVersion.get())
                        return@withLock;
                    val mediaItem = withContext(Dispatchers.IO) { playable.getMediaItem() };
                    require(mediaItem.localConfiguration != null) { "Track has no playback URI" };
                    if (_queuePlayer !== player || version != _queueVersion.get() || activeVersion != _activeQueueVersion)
                        return@withLock;

                    val currentQueue = getQueue();
                    val index = getCurrentIndex() ?: -1;
                    val itemId = playable.getItemId();
                    val existingIndex = if (playNext) currentQueue.indices.firstOrNull {
                        it != index && (currentQueue[it] == playable || (itemId != null && currentQueue[it].getItemId() == itemId))
                    } else null;

                    if (existingIndex != null)
                        moveQueueItem(existingIndex, if (existingIndex < index) index else index + 1, player.currentMediaItemIndex);
                    else {
                        val insertIndex = when {
                            playNext -> index + 1;
                            player.shuffleModeEnabled -> Random.nextInt((index + 1 + _playNext.size).coerceAtMost(currentQueue.size), currentQueue.size + 1);
                            else -> currentQueue.size;
                        };
                        val mediaIndex = if (playNext && currentQueue.isNotEmpty()) player.currentMediaItemIndex + 1 else currentQueue.size;
                        insertQueueItem(playable, mediaItem, insertIndex, mediaIndex);
                    }
                    if (playNext) {
                        val next = getQueueOrder().getOrNull((getCurrentIndex() ?: -1) + 1);
                        if (next != null) {
                            val uid = windowUid(next);
                            _playNext.remove(uid);
                            _playNext.add(0, uid);
                        }
                    }
                }
                catch (ex: CancellationException) {
                    throw ex;
                }
                catch (ex: Exception) {
                    UIDialogs.appToast("Failed to add track to queue\n" + ex.message);
                }
            }
        }
    }

    private fun insertQueueItem(playable: IPlayableTrack, mediaItem: MediaItem, index: Int, mediaIndex: Int) {
        val player = _queuePlayer ?: return;
        val order = getQueueOrder().toMutableList();
        if (index !in 0..order.size || player.mediaItemCount != order.size)
            return;
        if (player.shuffleModeEnabled && player !is ExoPlayer)
            return;

        val currentQueue = synchronized(_queue) { _queue.toMutableList() };
        val reasons = _reasons?.let { existing -> currentQueue.indices.map { existing.getOrNull(it) }.toMutableList(); };
        currentQueue.add(mediaIndex, playable);
        reasons?.add(mediaIndex, null);
        setQueueState(currentQueue, _lastSetQueuePlayable, reasons);
        val mediaItems = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }.toMutableList();
        mediaItems.add(mediaIndex, mediaItem);
        setLastMediaItems(mediaItems);
        player.addMediaItem(mediaIndex, mediaItem);

        if (player.shuffleModeEnabled && player is ExoPlayer) {
            for (position in order.indices)
                if (order[position] >= mediaIndex)
                    order[position]++;
            order.add(index, mediaIndex);
            player.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), System.nanoTime()));
        }
        persistEditedQueue(getQueue());
        onQueueChanged.emit(getQueue());
    }

    companion object {

        private val TAG = "StateQueue";
        @SuppressLint("StaticFieldLeak") //This is only alive while MainActivity is alive
        private var _instance : StateQueue? = null;
        val instance : StateQueue
            get(){
                if(_instance == null)
                    _instance = StateQueue();
                return _instance!!
            };

    }
}
