package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal expect fun DownloadArtwork(item: DownloadItem, seriesPoster: Boolean, modifier: Modifier)
