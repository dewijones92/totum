package com.dewijones92.totum.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.parts.PartPinButton
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.ui.kids.KidsBanner
import com.dewijones92.totum.ui.kids.rememberWardrobe

@Composable
internal fun KidsCornerTile(corner: KidsCorner, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    PartMenu(TotumPart.KIDS_CORNER) { showMenu ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(scheme.secondaryContainer)
                .combinedClickable(
                    onClick = onOpen,
                    onLongClickLabel = stringResource(R.string.part_home),
                    onLongClick = showMenu,
                )
                .testTag(KIDS_CORNER_TILE_TAG),
        ) {
            KidsBanner(Modifier.fillMaxWidth().height(132.dp), wardrobe = rememberWardrobe(corner))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.kids_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f).padding(top = 8.dp),
                )
                PartPinButton(TotumPart.KIDS_CORNER, tint = scheme.onSecondaryContainer, onClick = showMenu)
            }
            Text(
                text = stringResource(R.string.kids_tile_detail),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSecondaryContainer,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 16.dp),
            )
        }
    }
}

const val KIDS_CORNER_TILE_TAG = "library-kids-corner-tile"
