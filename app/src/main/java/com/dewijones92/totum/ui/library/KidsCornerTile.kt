package com.dewijones92.totum.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.ui.kids.KidsBanner

@Composable
internal fun KidsCornerTile(corner: KidsCorner, onOpen: () -> Unit) {
    val wardrobe = remember { corner.voyage().wardrobe }
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(scheme.secondaryContainer)
            .clickable(onClick = onOpen)
            .testTag(KIDS_CORNER_TILE_TAG),
    ) {
        KidsBanner(Modifier.fillMaxWidth().height(132.dp), wardrobe = wardrobe)
        Text(
            text = stringResource(R.string.kids_title),
            style = MaterialTheme.typography.titleMedium,
            color = scheme.onSecondaryContainer,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
        )
        Text(
            text = stringResource(R.string.kids_tile_detail),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSecondaryContainer,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        )
    }
}

const val KIDS_CORNER_TILE_TAG = "library-kids-corner-tile"
