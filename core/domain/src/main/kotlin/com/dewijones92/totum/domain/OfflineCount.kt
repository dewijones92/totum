package com.dewijones92.totum.domain

public enum class OfflineStanding { ON_PHONE, COMING, MISSING, CANNOT }

public fun offlineStanding(
    id: MediaItemId,
    state: DownloadState?,
    fetchable: Boolean = true,
): OfflineStanding = when {
    id.isOnThisPhone || state is DownloadState.Downloaded -> OfflineStanding.ON_PHONE
    state is DownloadState.Downloading -> OfflineStanding.COMING
    !fetchable -> OfflineStanding.CANNOT
    else -> OfflineStanding.MISSING
}

public data class OfflineCount(
    public val total: Int,
    public val downloaded: Int,
    public val inProgress: Int,
    public val cannot: Int = 0,
) {
    public val missing: Int get() = total - downloaded - inProgress - cannot

    public val complete: Boolean get() = downloaded > 0 && missing == 0 && inProgress == 0

    public companion object {
        public val NONE: OfflineCount = OfflineCount(0, 0, 0)
    }
}

public data class CollectionMember(public val id: MediaItemId, public val fetchable: Boolean = true)

public val PlayableItem.asMember: CollectionMember get() = CollectionMember(item.id, fetchable = fetchUrl != null)

public fun offlineCount(ids: List<MediaItemId>, states: Map<MediaItemId, DownloadState>): OfflineCount =
    offlineCountOf(ids.map { CollectionMember(it) }, states)

public fun offlineCountOf(
    members: List<CollectionMember>,
    states: Map<MediaItemId, DownloadState>,
): OfflineCount {
    val standings = members.distinctBy { it.id }.map { offlineStanding(it.id, states[it.id], it.fetchable) }
    return OfflineCount(
        total = standings.size,
        downloaded = standings.count { it == OfflineStanding.ON_PHONE },
        inProgress = standings.count { it == OfflineStanding.COMING },
        cannot = standings.count { it == OfflineStanding.CANNOT },
    )
}
