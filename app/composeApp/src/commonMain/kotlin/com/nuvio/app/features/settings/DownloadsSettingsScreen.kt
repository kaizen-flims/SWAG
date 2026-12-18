package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.features.downloads.DownloadsSettingsRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.local_video_settings
import org.jetbrains.compose.resources.stringResource

@Composable
fun DownloadsSettingsScreen(
    onBack: () -> Unit,
) {
    DownloadsSettingsRepository.ensureLoaded()

    NuvioScreen(
        modifier = Modifier.fillMaxSize(),
    ) {
        stickyHeader {
            NuvioScreenHeader(
                title = stringResource(Res.string.local_video_settings),
                onBack = onBack,
            )
        }
        downloadsSettingsContent(isTablet = false)
    }
}
