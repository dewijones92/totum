package com.dewijones92.totum.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.notforme.NotForMe
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.innertube.actions.ActionResult
import com.dewijones92.totum.innertube.actions.VideoRating
import com.dewijones92.totum.innertube.actions.YouTubeActions
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.comments.Comment
import com.dewijones92.totum.innertube.comments.CommentSort
import com.dewijones92.totum.innertube.comments.YouTubeComments
import com.dewijones92.totum.innertube.related.RelatedResult
import com.dewijones92.totum.innertube.related.YouTubeRelated
import com.dewijones92.totum.playback.PlaybackIntent
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.stars.Stars
import com.dewijones92.totum.tell.AccountChange
import com.dewijones92.totum.tell.TellsTakenBack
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
    private val refusals: TellsTakenBack = TellsTakenBack { _, _ -> },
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
        data class Loaded(
            val comments: List<Comment>,
            val sort: CommentSort = CommentSort.TOP,
            val availableSorts: Set<CommentSort> = emptySet(),
            val totalCountText: String? = null,
            val moreToken: String? = null,
            val loadingMore: Boolean = false,
            val loadMoreError: Boolean = false,
            val switchingSort: Boolean = false,
            val sortError: Boolean = false,
        ) : CommentsState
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
        data class Loaded(
            val replies: List<Comment>,
            val moreToken: String?,
            val loadingMore: Boolean = false,
            val loadMoreError: Boolean = false,
        ) : RepliesState
        data object Error : RepliesState
    }

    private val commentsController = CommentsController(commentsSource, viewModelScope)
    val comments: StateFlow<CommentsState> get() = commentsController.comments

    private val _related = MutableStateFlow<RelatedState>(RelatedState.Loading)
    val related: StateFlow<RelatedState> = combine(_related, notForMe.items) { state, _ ->
        if (state is RelatedState.Loaded) {
            state.copy(videos = notForMe.without(state.videos, "the related tab"))
        } else {
            state
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RelatedState.Loading)

    val replies: StateFlow<Map<String, RepliesState>> get() = commentsController.replies.threads

    private val _signedIn = MutableStateFlow(false)
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    private val _rating = MutableStateFlow(VideoRating.NONE)
    val rating: StateFlow<VideoRating> = _rating.asStateFlow()

    private val _watchLater = MutableStateFlow(WatchLaterMark.NOT_READ)
    val watchLater: StateFlow<WatchLaterMark> = _watchLater.asStateFlow()

    private val _postState = MutableStateFlow(PostState.Idle)
    val postState: StateFlow<PostState> = _postState.asStateFlow()

    private var videoId: String? = null
    private var relatedFor: String? = null

    /**
     * Binds to the item playing. [withPage] false is a song playing as sound: it still gets its like
     * state, and its comments and related wait until a picture asks for them.
     */
    fun bind(videoId: String, withPage: Boolean = true) {
        if (videoId != this.videoId) {
            this.videoId = videoId
            relatedFor = null
            commentsController.bind(videoId)
            _rating.value = VideoRating.NONE
            _watchLater.value = WatchLaterMark.NOT_READ
            _postState.value = PostState.Idle
            viewModelScope.launch { _signedIn.value = account.isSignedIn() }
            viewModelScope.launch { readRating(videoId) }
        }
        if (relatedFor != videoId) loadRelated(videoId)
        if (withPage) loadComments()
    }

    fun loadComments() = commentsController.load()

    fun retryComments() = commentsController.retry()

    fun selectCommentSort(sort: CommentSort) = commentsController.selectSort(sort)

    fun loadMoreComments() = commentsController.loadMore()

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

    /** The Watch Later button is on the screen, so the account is asked what it should say. */
    fun watchLaterSeen() {
        val id = videoId ?: return
        if (_watchLater.value != WatchLaterMark.NOT_READ && _watchLater.value != WatchLaterMark.UNKNOWN) return
        _watchLater.value = WatchLaterMark.READING
        viewModelScope.launch {
            val read = WatchLaterMark.of(actions.savedToWatchLater(id))
            val stillAsked = videoId == id && _watchLater.value == WatchLaterMark.READING
            Diag.log("watch", "Watch Later of $id on the account: $read (shown=$stillAsked)")
            if (stillAsked) _watchLater.value = read
        }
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
        shownAtOnce(id, _rating, target, ratingChange(previous, target), { actions.setRating(id, target) }) {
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

    /** Takes the video out of Watch Later when it is known to be there, and saves it otherwise. */
    fun toggleWatchLater() {
        val id = videoId ?: return
        val save = _watchLater.value.saved != true
        if (_watchLater.value == WatchLaterMark.READING) _watchLater.value = WatchLaterMark.UNKNOWN
        val write = suspend { actions.setSavedToWatchLater(id, save) }
        shownAtOnce(id, _watchLater, WatchLaterMark.of(save), AccountChange.saving(save), write)
    }

    private fun ratingChange(from: VideoRating, to: VideoRating): AccountChange = when (to) {
        VideoRating.LIKE -> AccountChange.LIKE
        VideoRating.DISLIKE -> AccountChange.DISLIKE
        VideoRating.NONE -> if (from == VideoRating.DISLIKE) AccountChange.UNDISLIKE else AccountChange.UNLIKE
    }

    /**
     * Shows [target] before YouTube has answered. When YouTube does not take it, the page says so, and shows what it
     * showed before, unless that has changed since.
     */
    private fun <T> shownAtOnce(
        id: String,
        mark: MutableStateFlow<T>,
        target: T,
        change: AccountChange,
        write: suspend () -> ActionResult,
        taken: suspend () -> Unit = {},
    ) {
        val name = queue.nowPlaying.value?.item?.takeIf { it.id.value == id }?.let { ItemShields.titleOf(it) }
        val previous = mark.value
        mark.value = target
        viewModelScope.launch {
            val result = write()
            if (result is ActionResult.Success) return@launch taken()
            Diag.warn("watch", "dewidebug $change of $id was not taken: $result")
            if (videoId == id && mark.value == target) mark.value = previous
            refusals.takenBack(change, name)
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

    fun toggleReplies(comment: Comment) = commentsController.replies.toggle(comment)

    fun retryReplies(comment: Comment) = commentsController.replies.retry(comment)

    fun loadMoreReplies(commentId: String) = commentsController.replies.loadMore(commentId)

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
                    container.refusals,
                )
            }
        }
    }
}
