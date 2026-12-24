package com.dewijones92.totum.innertube.subscriptions

/**
 * Port: the signed-in user's subscribed channels, from YouTube's account
 * feeds. The pillar-agnostic subscription store consumes the result via a
 * small adapter — this only knows YouTube.
 */
public interface YouTubeSubscriptions {
    public suspend fun list(): SubscriptionsResult
}

public sealed interface SubscriptionsResult {
    public data class Success(
        val channels: List<SubscribedChannel>,
        /**
         * Whether [channels] is the whole list. A fetch that read some pages and then
         * failed keeps the pages that worked — a short list serves the UI better than
         * none — but it says so here, because a consumer handing the list onward as
         * the account's subscriptions (the export) cannot stand over a list it knows
         * is short, and a later reader must be able to tell the two apart.
         */
        val complete: Boolean = true,
    ) : SubscriptionsResult

    /** No live session — the user must sign in (again). */
    public data object SignedOut : SubscriptionsResult

    public data class Failure(val detail: String) : SubscriptionsResult
}
