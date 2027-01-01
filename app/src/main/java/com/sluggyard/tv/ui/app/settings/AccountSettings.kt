package com.sluggyard.tv.ui.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import com.sluggyard.tv.core.sync.auth.SupabaseSessionState
import com.sluggyard.tv.ui.app.data.HomeSettings
import com.sluggyard.tv.ui.app.data.ProfileState
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

@Composable
internal fun AccountSettings(
    facade: SettingsFacade,
    onSignedOut: () -> Unit,
    onOpenAuth: () -> Unit,
) {
    var signedIn by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        signedIn = facade.sessions.read() is SupabaseSessionState.Active
    }
    SettingsGroup("Account") {
        ValueRow("Status", when (signedIn) { true -> "Signed in"; false -> "Guest"; null -> "Checking" })
        ValueRow("Sync", if (signedIn == true) "Enabled for this profile" else "Available after sign-in")
        if (signedIn == true) {
            ActionRow("Sign out", "Remove the active account from this device.") {
                scope.launch {
                    facade.auth.signOut()
                    signedIn = false
                    onSignedOut()
                }
            }
        } else if (signedIn == false) {
            ActionRow(
                "Sign in",
                "Keep your list and progress on every TV. Nothing on this one is lost.",
                actionLabel = "Open",
                onClick = onOpenAuth,
            )
        }
    }
}

@Composable
internal fun ProfilesSettings(state: ProfileState, onOpenProfiles: () -> Unit) {
    SettingsGroup("Profiles") {
        ValueRow("Active profile", state.activeProfile.name)
        ValueRow("Profiles on this device", state.profiles.size.toString())
        ActionRow(
            "Manage profiles",
            "Switch, add, rename or remove.",
            onClick = onOpenProfiles,
        )
    }
}

@Composable
internal fun LayoutSettings(
    facade: SettingsFacade,
    homeSettings: HomeSettings,
    profileState: ProfileState,
    onHideUnreleasedChanged: (Boolean) -> Unit,
    onRememberProfileChanged: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val landscapeExpand by facade.layoutPreferences.modernLandscapePostersEnabled.collectAsState(initial = true)
    SettingsGroup("Home") {
        ToggleRow(
            "Hide unreleased titles",
            "Only show movies and shows you can watch at home now. Hides upcoming titles and movies still in cinemas.",
            homeSettings.hideUnreleased,
            onHideUnreleasedChanged,
        )
        ToggleRow(
            "Open posters to landscape",
            "Highlighted posters widen to show their artwork.",
            landscapeExpand,
        ) { enabled -> scope.launch { facade.layoutPreferences.setModernLandscapePostersEnabled(enabled) } }
        ToggleRow("Remember profile", "Starts on the last profile used.", profileState.rememberLastProfile, onRememberProfileChanged)
    }
}
