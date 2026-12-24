package com.dewijones92.totum.data.subscription

import com.dewijones92.totum.domain.MediaItemId
import java.time.Instant

/** All that "what is new?" needs of an item. A whole one also carries its description and chapters. */
public data class PublishedItem(val id: MediaItemId, val publishedAt: Instant)
