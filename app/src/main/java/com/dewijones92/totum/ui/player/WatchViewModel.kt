package com.dewijones92.totum.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.notforme.NotForMe
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.innertube.actions.ActionResult
import com.dewijones92.totum.innertube.actions.VideoRating
import com.dewijones92.totum.innertube.actions.YouTubeActions
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.comments.Comment
import com.dewijones92.totum.innertube.comments.CommentsResult
import com.dewijones92.totum.innertube.comments.RepliesResult
import com.dewijones92.totum.innertube.comments.YouTubeComments
import com.dewijones92.totum.innertube.related.RelatedResult
import com.dewijones92.totum.innertube.related.YouTubeRelated
import com.dewijones92.totum.playback.PlaybackIntent
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.stars.Stars
import com.dewijones92.totum.ui.common.toMediaItem
import com.dewijones92.totum.video.VideoPlaybackLauncher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Backs the full player's watch page for one video: reads comments (public),
 * and — when signed in — likes and posts comments. Keyed by video id, so
 * switching videos resets. Writes are optimistic where it helps responsiveness
 * but always reflect the real result.
 */
// The watch page's one view-model: comments, related/autoplay, rating, Watch
// Later, Listen, quality and comment-posting are all thin actions that belong
// together; splitting to satisfy the counter would only scatter the page's logic.
// Seven collaborators because the watch screen genuinely coordinates that many surfaces —
// comments, related, actions, account, playback, the queue and preferences. Splitting it
// would scatter one screen's logic rather than simplify it.
@Suppress("TooManyFunctions")
class WatchViewModel
@Suppress("LongParameterList")
constructor(
    private val commentsSource: YouTubeComments,
    private val relatedSource: YouTubeRelated,
    private val actions: YouTubeActions,
    private val account: YouTubeAccount,
    private val launcher: VideoPlaybackLauncher,
    private val queue: PlaybackQueue,
    private val preferences: AppPreferences,
    private val stars: Stars? = null,
    private val notForMe: NotForMe = NotForMe(),
) : ViewModel() {

    /** The current video's selectable qualities; switching replays from the same spot. */
    val quality: StateFlow<VideoPlaybackLauncher.QualityState> = launcher.quality

    fun selectQuality(id: String): Unit = launcher.selectQuality(id)

    /** Switches the current video's audio track — see [VideoPlaybackLauncher.selectAudioTrack]. */
    fun selectAudioTrack(languageCode: String) {
        viewModelScope.launch { launcher.selectAudioTrack(languageCode) }
    }

    /** Switch the current video to audio-only ("Listen"). */
    /**
     * Switches to audio and makes that the mode, so the next item plays the same way —
     * wanting audio is situational, not per-video.
     */
    fun listen() {
        PlaybackIntent.mark("listen (player)")
        queue.pictureRule.choose(listen = true, preferences, queue.nowPlaying.value?.item)
        changePlayingMode()
    }

    /** Leave audio-only and return to watching the video ("Watch"). */
    /** Switches to video and makes that the mode. */
    fun watch() {
        PlaybackIntent.mark("watch (player)")
        queue.pictureRule.choose(listen = false, preferences, queue.nowPlaying.value?.item)
        clearAnyEarlierRefusal()
        val noScreen = queue.pictureRule.deviceWithoutAScreen()
        if (noScreen == null) changePlayingMode() else queue.announce(QueueNotice.NoScreenThere(noScreen))
    }

    /**
     * Watches **this item only**, leaving the mode alone — for the unambiguous
     * "I want to see this" signals (Shorts, an explicit fullscreen tap).
     */
    fun watchOnce() {
        PlaybackIntent.mark("watch this one (player)")
        clearAnyEarlierRefusal()
        changePlayingMode(forceVideo = true)
    }

    private fun changePlayingMode(forceVideo: Boolean = false) {
        val expected = queue.nowPlaying.value?.item?.id ?: return
        viewModelScope.launch { queue.switchCurrentMode(expected, forceVideo) }
    }

    /**
     * Lets the picture be tried again for the item playing.
     *
     * The sound-only rescue is sticky per item, or the next automatic route undoes it and the item flaps
     * (0.1.437, "tennis video not working????"). Sticky must not mean permanent: asking for the picture by
     * hand is exactly the signal that overrules it, and an automatic decision that cannot be overruled is
     * worse than no automatic decision.
     */
    private fun clearAnyEarlierRefusal() {
        queue.nowPlaying.value?.item?.id?.let(queue::wantsThePictureAgain)
    }

    sealed interface CommentsState {
        data object Loading : CommentsState
        data class Loaded(val comments: List<Comment>) : CommentsState
        data object Disabled : CommentsState
        data object Error : CommentsState
    }

    enum class PostState { Idle, Posting, Posted, Failed }

    sealed interface RelatedState {
        data object Loading : RelatedState
        data class Loaded(
            val videos: List<MediaItem>,
            val description: String? = null,
            val videoId: String? = null,
            val publishedOn: java.time.LocalDate? = null,
        ) : RelatedState
        data object Error : RelatedState
    }

    /** A comment thread's replies, once expanded. Absent from the map = collapsed. */
    sealed interface RepliesState {
        data object Loading : RepliesState

        /** [moreToken] is set when the thread has further reply pages. */
        data class Loaded(val replies: List<Comment>, val moreToken: String?) : RepliesState
        data object Error : RepliesState
    }

    private val _comments = MutableStateFlow<CommentsState>(CommentsState.Loading)
    val comments: StateFlow<CommentsState> get() = _comments.asStateFlow()

    private val _related = MutableStateFlow<RelatedState>(RelatedState.Loading)
    val related: StateFlow<RelatedState> = combine(_related, notForMe.items) { state, _ ->
        if (state is RelatedState.Loaded) {
            state.copy(videos = notForMe.without(state.videos, "the related tab"))
        } else {
            state
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RelatedState.Loading)

    // Expanded comment threads, keyed by the parent comment id. Absent = collapsed.
    private val _replies = MutableStateFlow<Map<String, RepliesState>>(emptyMap())
    val replies: StateFlow<Map<String, RepliesState>> get() = _replies.asStateFlow()

    private val _signedIn = MutableStateFlow(false)
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    private val _rating = MutableStateFlow(VideoRating.NONE)
    val rating: StateFlow<VideoRating> = _rating.asStateFlow()

    private val _inWatchLater = MutableStateFlow(false)
    val inWatchLater: StateFlow<Boolean> = _inWatchLater.asStateFlow()

    private val _postState = MutableStateFlow(PostState.Idle)
    val postState: StateFlow<PostState> = _postState.asStateFlow()

    private var videoId: String? = null
    private var pageFor: String? = null
    private var relatedFor: String? = null

    /**
     * Binds to the item playing. [withPage] false is a song playing as sound: it still gets its like
     * state, and its comments and related wait until a picture asks for them.
     */
    fun bind(videoId: String, withPage: Boolean = true) {
        if (videoId != this.videoId) {
            this.videoId = videoId
            pageFor = null
            relatedFor = null
            _rating.value = VideoRating.NONE
            _inWatchLater.value = false
            _postState.value = PostState.Idle
            viewModelScope.launch { _signedIn.value = account.isSignedIn() }
            viewModelScope.launch { readRating(videoId) }
        }
        if (relatedFor != videoId) loadRelated(videoId)
        if (withPage) loadComments()
    }

    fun loadComments() {
        val videoId = videoId ?: return
        if (pageFor == videoId) return
        pageFor = videoId
        Diag.log("watch", "loading comments for $videoId")
        _comments.value = CommentsState.Loading
        _replies.value = emptyMap()
        viewModelScope.launch {
            val loaded = when (val result = commentsSource.forVideo(videoId)) {
                is CommentsResult.Success -> CommentsState.Loaded(result.comments)
                CommentsResult.Disabled -> CommentsState.Disabled
                is CommentsResult.Failure -> CommentsState.Error
            }
            if (this@WatchViewModel.videoId == videoId) _comments.value = loaded
        }
    }

    private fun loadRelated(videoId: String) {
        relatedFor = videoId
        _related.value = RelatedState.Loading
        viewModelScope.launch {
            val loaded = when (val result = relatedSource.relatedTo(videoId)) {
                // Converted here, at the boundary, so the list downstream is the domain
                // shape every other list uses — and therefore gets the shared row.
                is RelatedResult.Success -> {
                    val chars = result.description?.length ?: 0
                    Diag.log(
                        "watch",
                        "watch page for $videoId: $chars chars of description, " +
                            "published ${result.publishedOn ?: "not said"}",
                    )
                    RelatedState.Loaded(
                        result.videos.map { it.toMediaItem(RELATED_SOURCE) },
                        result.description,
                        videoId,
                        result.publishedOn,
                    )
                }
                is RelatedResult.Failure -> RelatedState.Error
            }
            if (this@WatchViewModel.videoId == videoId) _related.value = loaded
        }
    }

    private suspend fun readRating(id: String) {
        val read = actions.rating(id)
        Diag.log("watch", "rating of $id on the account: ${read ?: "unknown (signed out or not said)"}")
        if (read != null && this.videoId == id) _rating.value = read
    }

    /** Plays a tapped related video through the queue, like every other tap. */
    fun playRelated(video: MediaItem) {
        val playable = video.toPlayableOrNull() ?: return
        viewModelScope.launch { queue.playNow(playable) }
    }

    /**
     * Plays the next up-next video when the current one ends — the top related
     * that isn't the video just watched. No-op if related hasn't loaded or is
     * empty.
     */
    fun autoplayNext() {
        val videos = (_related.value as? RelatedState.Loaded)?.videos ?: return
        val next = videos.firstOrNull { it.id.value != videoId } ?: return
        playRelated(next)
    }

    /** Toggles like on/off (YouTube clears any dislike when you like). */
    fun toggleLike() {
        setRating(if (_rating.value == VideoRating.LIKE) VideoRating.NONE else VideoRating.LIKE)
    }

    /** Toggles dislike on/off (YouTube clears any like when you dislike). */
    fun toggleDislike() {
        setRating(if (_rating.value == VideoRating.DISLIKE) VideoRating.NONE else VideoRating.DISLIKE)
    }

    private fun setRating(target: VideoRating) {
        val id = videoId ?: return
        val previous = _rating.value
        _rating.value = target // optimistic
        viewModelScope.launch {
            if (actions.setRating(id, target) !is ActionResult.Success) {
                _rating.value = previous
                return@launch
            }
            val playing = queue.nowPlaying.value?.takeIf { it.item.id.value == id }
            val starring = target == VideoRating.LIKE
            if (playing == null) {
                Diag.log(
                    "stars",
                    "$id ${target.name.lowercase()}d in the player, but it is not the item playing; star unchanged"
                )
            } else if (starring || previous == VideoRating.LIKE) {
                stars?.markHere(playing, starring)
                Diag.log("stars", "$id ${if (starring) "liked, so starred" else "unliked, so unstarred"} here too")
            }
        }
    }

    /** Adds/removes the current video to/from Watch Later (optimistic). */
    fun toggleWatchLater() {
        val id = videoId ?: return
        val target = !_inWatchLater.value
        _inWatchLater.value = target
        viewModelScope.launch {
            if (actions.setSavedToWatchLater(id, target) !is ActionResult.Success) _inWatchLater.value = !target
        }
    }

    fun postComment(text: String) {
        val id = videoId ?: return
        if (text.isBlank() || _postState.value == PostState.Posting) return
        _postState.value = PostState.Posting
        viewModelScope.launch {
            _postState.value = if (actions.postComment(id, text.trim()) is ActionResult.Success) {
                PostState.Posted
            } else {
                PostState.Failed
            }
        }
    }

    /** Expands a comment's replies (loading them on first open) or collapses them. */
    fun toggleReplies(comment: Comment) {
        val token = comment.replyToken ?: return
        if (_replies.value.containsKey(comment.id)) {
            _replies.update { it - comment.id }
            return
        }
        _replies.update { it + (comment.id to RepliesState.Loading) }
        viewModelScope.launch {
            val state = when (val result = commentsSource.repliesFor(token)) {
                is RepliesResult.Success -> RepliesState.Loaded(result.replies, result.continuation)
                is RepliesResult.Failure -> RepliesState.Error
            }
            _replies.update { it + (comment.id to state) }
        }
    }

    /** Appends the next page of a long thread's replies ("show more replies"). */
    fun loadMoreReplies(commentId: String) {
        val loaded = _replies.value[commentId] as? RepliesState.Loaded ?: return
        val token = loaded.moreToken ?: return
        viewModelScope.launch {
            val result = commentsSource.repliesFor(token) as? RepliesResult.Success ?: return@launch
            _replies.update {
                it + (commentId to RepliesState.Loaded(loaded.replies + result.replies, result.continuation))
            }
        }
    }

    fun clearPostState() = _postState.update { PostState.Idle }

    companion object {
        /** Ad-hoc source for a related video — not tied to a subscribed channel or feed. */
        private val RELATED_SOURCE = SourceId("watch:related-video")

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                WatchViewModel(
                    container.youTubeComments,
                    container.youTubeRelated,
                    container.youTubeActions,
                    container.youTubeAccount,
                    container.videoPlaybackLauncher,
                    container.playbackQueue,
                    container.appPreferences,
                    container.stars,
                    container.notForMe,
                )
            }
        }
    }
}
