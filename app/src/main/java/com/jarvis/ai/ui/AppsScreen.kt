package com.jarvis.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val integrations = listOf(
    "Claude AI" to "Not connected. Phase 4",
    "Voice" to "Working. Tap Speak on Home. Wake word comes later",
    "Alarms, camera, settings" to "Working. Type commands in Chat",
    "Phone calls" to "Not set up. Phase 7",
    "WhatsApp" to "Not set up. Phase 7",
    "YouTube" to "Not connected. Phase 8"
)

/** The app integrations dashboard. */
@Composable
fun AppsScreen() {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { ScreenTitle("App integrations") }
        items(integrations) { (name, status) -> InfoCard(name, status) }
    }
}
