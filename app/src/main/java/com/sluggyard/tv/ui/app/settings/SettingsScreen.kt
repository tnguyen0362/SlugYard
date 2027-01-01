package com.sluggyard.tv.ui.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.sluggyard.tv.core.streamresolution.DebridService
import com.sluggyard.tv.data.local.PlayerSettings
import com.sluggyard.tv.data.local.TraktAuthState
import com.sluggyard.tv.ui.app.data.HomeSettings
import com.sluggyard.tv.ui.app.data.ProfileState
import com.sluggyard.tv.ui.app.debrid.DebridConnection
import com.sluggyard.tv.core.addonprotocol.ManagedAddon
import com.sluggyard.tv.core.aggregation.HomeCatalogKey

@Composable
fun SettingsScreen(
    facade: SettingsFacade,
    onSignedOut: () -> Unit,
    onOpenAuth: () -> Unit,
    homeSettings: HomeSettings,
    profileState: ProfileState,
    onHideUnreleasedChanged: (Boolean) -> Unit,
    onRememberProfileChanged: (Boolean) -> Unit,
    @Suppress("UNUSED_PARAMETER") onCatalogOrderChanged: (List<HomeCatalogKey>) -> Unit,
    debridConnection: DebridConnection,
    onConnect: suspend (DebridService, String) -> Unit,
    onDisconnect: suspend (DebridService) -> Unit,
    @Suppress("UNUSED_PARAMETER") onDebridEnabledChanged: suspend (Boolean) -> Unit,
    onSelect: suspend (DebridService) -> Unit,
    addons: List<ManagedAddon>,
    onInstallAddon: suspend (manifestUrl: String) -> Unit,
    onUninstallAddon: suspend (manifestUrl: String) -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenCloudFiles: () -> Unit,
    onExitLeft: () -> Unit,
    contentFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var section by rememberSaveable { mutableStateOf(SettingsSection.entries.first()) }
    val scope = rememberCoroutineScope()
    val traktAuth by facade.traktAuth.collectAsState(initial = TraktAuthState())
    val player by facade.playerSettings.collectAsState(initial = PlayerSettings())

    SettingsTwoPane(
        selected = section,
        onSelected = { section = it },
        entryFocusRequester = contentFocusRequester,
        onExitLeft = onExitLeft,
        modifier = modifier,
    ) { shown ->
        when (shown) {
            SettingsSection.Service -> {
                DebridSettings(debridConnection, onConnect, onDisconnect, onSelect, onOpenCloudFiles)
                TraktSettings(facade, traktAuth)
                AddonsSettings(
                    addons = addons,
                    onInstallAddon = onInstallAddon,
                    onUninstallAddon = onUninstallAddon,
                )
            }
            SettingsSection.Picture -> {
                SourcesSettings(facade)
                DisplaySettings(facade, player, scope)
                AudioOutputSettings(facade, player, scope)
            }
            SettingsSection.Language -> {
                AudioLanguageSettings(facade, player, scope)
                SubtitleSettings(facade, player, scope)
            }
            SettingsSection.Home -> {
                AccountSettings(facade, onSignedOut, onOpenAuth)
                ProfilesSettings(profileState, onOpenProfiles)
                LayoutSettings(facade, homeSettings, profileState, onHideUnreleasedChanged, onRememberProfileChanged)
                TmdbSettings(facade)
            }
            SettingsSection.About -> AboutSettings(facade)
        }
    }
}
