package com.dewijones92.totum.data.labels

import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import kotlinx.coroutines.flow.Flow

/** Each source has its own answer, so that what a person sets hides the others and does not lose them. */
public interface ItemLabelStore {
    public fun observe(): Flow<KnownLabels>

    /** All that [by] says of these today. An empty answer takes back what it said before. */
    public suspend fun say(by: LabelSource, said: Map<MediaItemId, Said>)

    /** The same for all from one channel or show ([source], as `longOnesSource` names it). */
    public suspend fun sayOfSource(by: LabelSource, source: String, said: Said)
}
