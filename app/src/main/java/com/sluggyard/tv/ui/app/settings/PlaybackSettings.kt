package com.sluggyard.tv.ui.app.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sluggyard.tv.BuildConfig
import com.sluggyard.tv.data.local.AVAILABLE_SUBTITLE_LANGUAGES
import com.sluggyard.tv.data.local.AudioLanguageOption
import com.sluggyard.tv.data.local.AudioOutputChannels
import com.sluggyard.tv.data.local.FrameRateMatchingMode
import com.sluggyard.tv.data.local.PlayerSettings
import com.sluggyard.tv.data.local.PreferredAudioLayout
import com.sluggyard.tv.ui.util.languageCodeToName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private fun preferredAudioLayoutLabel(layout: PreferredAudioLayout): String = when (layout) {
    PreferredAudioLayout.NONE -> "No preference"
    PreferredAudioLayout.STEREO -> "Stereo"
    PreferredAudioLayout.SURROUND_5_1 -> "5.1"
    PreferredAudioLayout.SURROUND_7_1 -> "7.1+"
}

private fun languageOptionLabel(code: String): String = when (code) {
    "None" -> "None"
    AudioLanguageOption.DEVICE -> "Device language"
    AudioLanguageOption.DEFAULT -> "Media default"
    AudioLanguageOption.ORIGINAL -> "Original language"
    else -> languageCodeToName(code)
}

private fun FrameRateMatchingMode.label(): String = when (this) {
    FrameRateMatchingMode.OFF -> "Off"
    FrameRateMatchingMode.START -> "Match on start"
    FrameRateMatchingMode.START_STOP -> "Match frame rate"
}

@Composable
internal fun DisplaySettings(facade: SettingsFacade, player: PlayerSettings, scope: CoroutineScope) {
    SettingsGroup("TV picture") {
        CycleRow("Frame-rate matching", player.frameRateMatchingMode.label(), FrameRateMatchingMode.entries.map { it.label() }) { value -> scope.launch { facade.setFrameRateMatchingMode(FrameRateMatchingMode.entries.first { it.label() == value }) } }
        ToggleRow("Resolution matching", "Switches the TV to the video's own resolution when it can.", player.resolutionMatchingEnabled) { scope.launch { facade.setResolutionMatchingEnabled(it) } }
        CycleRow("Picture size", resizeModeLabel(player.resizeMode), listOf("Fit", "Fill", "Stretch", "Center", "Automatic")) { value -> scope.launch { facade.setResizeMode(listOf(0, 1, 2, 3, 4)[listOf("Fit", "Fill", "Stretch", "Center", "Automatic").indexOf(value)]) } }
    }
}

@Composable
internal fun SubtitleSettings(facade: SettingsFacade, player: PlayerSettings, scope: CoroutineScope) {
    val style = player.subtitleStyle
    val languages = AVAILABLE_SUBTITLE_LANGUAGES.map { it.code }
    SettingsGroup("Subtitles") {
        CycleRow("Subtitle language", style.preferredLanguage, languages, valueLabel = ::languageOptionLabel) { scope.launch { facade.setSubtitlePreferredLanguage(it) } }
        CycleRow("Backup subtitle language", style.secondaryPreferredLanguage ?: "None", listOf("None") + languages, valueLabel = ::languageOptionLabel) { value -> scope.launch { facade.setSubtitleSecondaryLanguage(value.takeUnless { it == "None" }) } }
        ToggleRow("Only translate foreign scenes", "Shows subtitles just for lines in another language, when the video has them.", style.useForcedSubtitles) { scope.launch { facade.setUseForcedSubtitles(it) } }
        ToggleRow("Hide other languages", "Lists only your chosen subtitle languages while watching.", style.showOnlyPreferredLanguages) { scope.launch { facade.setSubtitleShowOnlyPreferredLanguages(it) } }
    }
    SettingsGroup("Subtitle style") {
        CycleRow("Size", "${style.size}%", listOf(80, 100, 120, 140, 160, 180).map { "$it%" }) { value -> scope.launch { facade.setSubtitleSize(value.removeSuffix("%").toInt()) } }
        CycleRow("Position", "${style.verticalOffset}%", listOf(-10, 0, 5, 15, 25, 40).map { "$it%" }) { value -> scope.launch { facade.setSubtitleVerticalOffset(value.removeSuffix("%").toInt()) } }
        CycleRow(
            "Text color",
            subtitleColorLabel(style.textColor),
            listOf("White", "Yellow", "Cyan", "Green", "Magenta"),
        ) { value ->
            scope.launch { facade.setSubtitleTextColor(subtitleColorArgb(value)) }
        }
        ToggleRow("Bold text", "Easier to read from the couch.", style.bold) { scope.launch { facade.setSubtitleBold(it) } }
        ToggleRow("Outline", "A dark edge so text stays readable on bright scenes.", style.outlineEnabled) { scope.launch { facade.setSubtitleOutlineEnabled(it) } }
        CycleRow("Outline width", "${style.outlineWidth}px", (1..5).map { "${it}px" }) { value -> scope.launch { facade.setSubtitleOutlineWidth(value.removeSuffix("px").toInt()) } }
    }
}

private fun subtitleColorLabel(argb: Int): String = when (argb or 0xFF000000.toInt()) {
    android.graphics.Color.WHITE or 0xFF000000.toInt() -> "White"
    android.graphics.Color.YELLOW or 0xFF000000.toInt() -> "Yellow"
    android.graphics.Color.CYAN or 0xFF000000.toInt() -> "Cyan"
    android.graphics.Color.GREEN or 0xFF000000.toInt() -> "Green"
    android.graphics.Color.MAGENTA or 0xFF000000.toInt() -> "Magenta"
    else -> "White"
}

private fun subtitleColorArgb(label: String): Int = when (label) {
    "Yellow" -> android.graphics.Color.YELLOW
    "Cyan" -> android.graphics.Color.CYAN
    "Green" -> android.graphics.Color.GREEN
    "Magenta" -> android.graphics.Color.MAGENTA
    else -> android.graphics.Color.WHITE
}

@Composable
internal fun AudioLanguageSettings(facade: SettingsFacade, player: PlayerSettings, scope: CoroutineScope) {
    SettingsGroup("Audio") {
        CycleRow("Audio language", player.preferredAudioLanguage, listOf(AudioLanguageOption.DEVICE, AudioLanguageOption.DEFAULT, AudioLanguageOption.ORIGINAL) + AVAILABLE_SUBTITLE_LANGUAGES.map { it.code }, valueLabel = ::languageOptionLabel) { scope.launch { facade.setPreferredAudioLanguage(it) } }
        CycleRow("Backup audio language", player.secondaryPreferredAudioLanguage ?: "None", listOf("None", AudioLanguageOption.DEVICE, AudioLanguageOption.ORIGINAL) + AVAILABLE_SUBTITLE_LANGUAGES.map { it.code }, valueLabel = ::languageOptionLabel) { value -> scope.launch { facade.setSecondaryPreferredAudioLanguage(value.takeUnless { it == "None" }) } }
    }
}

@Composable
internal fun AudioOutputSettings(facade: SettingsFacade, player: PlayerSettings, scope: CoroutineScope) {
    SettingsGroup("Sound") {
        CycleRow(
            "Preferred sound",
            preferredAudioLayoutLabel(player.preferredAudioLayout),
            PreferredAudioLayout.entries.map { preferredAudioLayoutLabel(it) },
        ) { value ->
            scope.launch {
                facade.setPreferredAudioLayout(
                    PreferredAudioLayout.entries.first { preferredAudioLayoutLabel(it) == value },
                )
            }
        }
        ToggleRow("Downmix surround", "Folds surround sound into the speakers chosen below.", player.downmixEnabled) { scope.launch { facade.setDownmixEnabled(it) } }
        CycleRow("Output channels", player.audioOutputChannels.displayLabel, AudioOutputChannels.entries.map { it.displayLabel }) { value -> scope.launch { facade.setAudioOutputChannels(AudioOutputChannels.entries.first { it.displayLabel == value }) } }
        ToggleRow("Preserve original mix", "Keeps voices and effects at their original balance when downmixing.", player.maintainOriginalAudioOnDownmix) { scope.launch { facade.setMaintainOriginalAudioOnDownmix(it) } }
    }
    SettingsGroup("Advanced sound") {
        ToggleRow("Tunneling", "Sends video and sound straight to the hardware. Turn off if sound drops out.", player.tunnelingEnabled) { scope.launch { facade.setTunnelingEnabled(it) } }
        ToggleRow("Optical passthrough", "For receivers and soundbars connected with an optical cable.", player.forceOpticalPassthrough) { scope.launch { facade.setForceOpticalPassthrough(it) } }
    }
}

@Composable
internal fun AboutSettings(facade: SettingsFacade) {
    val scope = rememberCoroutineScope()
    val crashReporting by facade.crashReportingEnabled.collectAsState(initial = true)
    var openDoc by remember { mutableStateOf<AboutDoc?>(null) }
    SettingsGroup("About SlugYard") {
        ValueRow("Application", "SlugYard TV")
        ValueRow("Version", BuildConfig.VERSION_NAME)
        ActionRow(
            title = "License",
            description = "GNU General Public License v3.0 (GPLv3)",
            actionLabel = "View",
            onClick = { openDoc = AboutDoc.License },
        )
        ActionRow(
            title = "Terms of Service",
            description = "Rules for using this pre-release app.",
            actionLabel = "View",
            onClick = { openDoc = AboutDoc.Terms },
        )
        ActionRow(
            title = "Privacy Policy",
            description = "What stays on-device and what optional sync does.",
            actionLabel = "View",
            onClick = { openDoc = AboutDoc.Privacy },
        )
        ActionRow(
            title = "Credits & attribution",
            description = "ExoPlayer / Media3, mpv, Kodi downmix, and more.",
            actionLabel = "View",
            onClick = { openDoc = AboutDoc.Credits },
        )
    }
    SettingsGroup("Diagnostics") {
        ToggleRow(
            title = "Crash reporting",
            description = "Send crash and ANR reports to SlugYard (stack trace, device, safe breadcrumbs). On by default. No screenshots, passwords, or full logs.",
            checked = crashReporting,
        ) { enabled -> scope.launch { facade.setCrashReportingEnabled(enabled) } }
    }
    openDoc?.let { doc ->
        AlertDialog(
            onDismissRequest = { openDoc = null },
            title = {
                Text(
                    when (doc) {
                        AboutDoc.License -> "License"
                        AboutDoc.Terms -> "Terms of Service"
                        AboutDoc.Privacy -> "Privacy Policy"
                        AboutDoc.Credits -> "Credits & attribution"
                    },
                )
            },
            text = {
                Text(
                    text = when (doc) {
                        AboutDoc.License -> ABOUT_LICENSE
                        AboutDoc.Terms -> ABOUT_TERMS
                        AboutDoc.Privacy -> ABOUT_PRIVACY
                        AboutDoc.Credits -> ABOUT_CREDITS
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = { openDoc = null }) { Text("Close") }
            },
        )
    }
}

private enum class AboutDoc { License, Terms, Privacy, Credits }

private val ABOUT_LICENSE = """
SlugYard is free software under the GNU General Public License, version 3.

You may copy, modify, and redistribute it under the terms of that license.
There is no warranty. Full text: LICENSE in the project repository.

https://www.gnu.org/licenses/gpl-3.0.en.html
""".trimIndent()

private val ABOUT_TERMS = """
SlugYard is a client-side Android TV app. It does not host or distribute media.

You are responsible for the content you play and for any debrid keys, addons, and third-party accounts you connect.

This is a public pre-release (beta). Features may change or break.

Full Terms: TERMS.md in the project repository
(https://github.com/tnguyen0362/SlugYard).
""".trimIndent()

private val ABOUT_PRIVACY = """
Debrid API keys stay on this device and are not uploaded with SlugYard sync.

Optional sign-in can sync profiles, watch progress, and non-secret preferences via Supabase. Trakt tokens may sync if you link Trakt. Guest mode needs no account.

Optional crash reporting (on by default; toggle in About) sends crash/ANR stack traces, device metadata, and safe breadcrumbs to SlugYard's Sentry project. It does not send screenshots, passwords, tokens, request bodies, or full device logs.

Third-party services (debrid, addons, TMDB, Trakt, etc.) have their own policies.

Full Privacy Policy: PRIVACY.md in the project repository.
""".trimIndent()

private val ABOUT_CREDITS = """
Playback stack:
• ExoPlayer / AndroidX Media3 (Apache-2.0)
• mpv / libmpv-android
• Kodi-derived FFmpeg audio downmix (ffmpeg-decoder-downmix/)

Also: Jetpack Compose, Hilt, OkHttp, Coil, and other libraries declared in Gradle.
""".trimIndent()

