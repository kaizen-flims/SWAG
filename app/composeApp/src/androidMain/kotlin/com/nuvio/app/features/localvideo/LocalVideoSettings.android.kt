package com.nuvio.app.features.localvideo

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.settings.SettingsClickableRow
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSection
import com.nuvio.app.features.settings.SettingsSwitchRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun rememberVideoFolderPicker(onSelected: () -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val error = stringResource(Res.string.local_video_select_failed)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            scope.launch {
                try {
                    LocalVideoStore.select(context.applicationContext, uri)
                    onSelected()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    NuvioToastController.show(error)
                }
            }
        }
    }
    return {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                LocalVideoStore.folder.value?.let { putExtra(DocumentsContract.EXTRA_INITIAL_URI, it.tree) }
            }
        }
        runCatching { launcher.launch(intent) }.onFailure { NuvioToastController.show(error) }
    }
}

@Composable
internal actual fun LocalVideoSettings(isTablet: Boolean) {
    val folder by LocalVideoStore.folder.collectAsStateWithLifecycle()
    val pick = rememberVideoFolderPicker()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    SettingsSection(title = stringResource(Res.string.local_video_title), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsNavigationRow(
                title = stringResource(Res.string.local_video_folder),
                description = folder?.name ?: stringResource(Res.string.local_video_folder_description),
                isTablet = isTablet,
                onClick = pick,
            )
            folder?.let { current ->
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    title = stringResource(Res.string.local_video_subfolders),
                    description = stringResource(Res.string.local_video_subfolders_description),
                    checked = current.recursive,
                    isTablet = isTablet,
                    onCheckedChange = { enabled -> scope.launch { LocalVideoStore.includeSubfolders(enabled) } },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsClickableRow(
                    title = stringResource(Res.string.local_video_disconnect),
                    isTablet = isTablet,
                    onClick = { scope.launch { LocalVideoStore.select(context.applicationContext, null) } },
                )
            }
        }
    }
}
