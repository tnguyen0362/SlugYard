package com.sluggyard.tv.ui.app.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.streams.StreamLinkCodecFilter
import com.sluggyard.tv.ui.app.streams.StreamLinkFilterSettings
import com.sluggyard.tv.ui.app.streams.StreamLinkMaxResolution
import com.sluggyard.tv.ui.app.streams.StreamLinkSizeGbOptions
import com.sluggyard.tv.ui.app.streams.sizeGbLabel
import com.sluggyard.tv.ui.design.SlugYardPalette
import kotlinx.coroutines.launch

@Composable
internal fun SourcesSettings(facade: SettingsFacade) {
    val scope = rememberCoroutineScope()
    val filters by facade.streamLinkFilterSettings.collectAsState(initial = StreamLinkFilterSettings())
    SettingsGroup("Quality") {
        Text(
            "SlugYard picks the best version this TV can play within these limits. Cinema recordings are never used.",
            modifier = Modifier.padding(horizontal = 14.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = SlugYardPalette.OnCanvasMuted,
        )
        CycleRow(
            "Highest resolution",
            filters.maxResolution.label,
            StreamLinkMaxResolution.entries.map { it.label },
        ) { value ->
            scope.launch {
                facade.setStreamLinkMaxResolution(
                    StreamLinkMaxResolution.entries.first { it.label == value },
                )
            }
        }
        CycleRow(
            "Largest file",
            filters.maxSizeGb.sizeGbLabel(),
            StreamLinkSizeGbOptions.map { it.sizeGbLabel() },
        ) { value ->
            scope.launch {
                val gb = StreamLinkSizeGbOptions.first { it.sizeGbLabel() == value }
                facade.setStreamLinkMaxSizeGb(gb)
            }
        }
        ToggleRow(
            "Full Blu-ray files",
            "The best quality, and the largest files. Needs fast internet.",
            filters.allowRemux,
        ) { scope.launch { facade.setStreamLinkAllowRemux(it) } }
        ToggleRow(
            "Dolby Vision",
            "Turn off if colors look wrong on your TV.",
            filters.allowDolbyVision,
        ) { scope.launch { facade.setStreamLinkAllowDolbyVision(it) } }
    }
    SettingsGroup("Video format") {
        Text(
            "Leave on Any unless your TV struggles with one format.",
            modifier = Modifier.padding(horizontal = 14.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = SlugYardPalette.OnCanvasMuted,
        )
        CodecBubbleRow(
            selected = filters.codec,
            onSelect = { codec -> scope.launch { facade.setStreamLinkCodec(codec) } },
        )
    }
}

@Composable
private fun CodecBubbleRow(
    selected: StreamLinkCodecFilter,
    onSelect: (StreamLinkCodecFilter) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StreamLinkCodecFilter.entries.forEach { codec ->
            TvButton(
                label = codec.label,
                onClick = { onSelect(codec) },
                icon = if (selected == codec) Icons.Filled.Check else null,
                selected = selected == codec,
            )
        }
    }
}
