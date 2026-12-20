package de.libf.kordbook.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.QrCode
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import de.libf.kordbook.data.settings.AppSettings
import de.libf.kordbook.data.settings.ThemeMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.libf.kordbook.data.sync.DiscoveredHost
import de.libf.kordbook.data.sync.SYNC_DEFAULT_PORT
import de.libf.kordbook.data.sync.SyncManager
import de.libf.kordbook.data.sync.SyncStatus
import org.koin.compose.koinInject

/**
 * Settings button: a tap opens [SettingsDialog], a long press pauses or resumes following while connected.
 * Tinted primary while linked, error while following is paused or the connection is down.
 */
@Composable
fun SyncControls(modifier: Modifier = Modifier) {
    val sync: SyncManager = koinInject()
    val status by sync.status.collectAsState()
    val following by sync.following.collectAsState()
    var dialogOpen by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    val active = status is SyncStatus.Hosting || status is SyncStatus.Connected

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            // Keeps keyboard focus on the song, where Space toggles auto-scroll.
            .focusProperties { canFocus = false }
            .combinedClickable(
                onClick = { dialogOpen = true },
                onLongClick = {
                    if (active) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        sync.setFollowing(!following)
                    }
                },
                onLongClickLabel = if (following) "Folgen pausieren" else "Wieder folgen",
            ),
    ) {
        Icon(
            Icons.Rounded.Settings,
            contentDescription = if (active && !following) "Einstellungen (Folgen pausiert)" else "Einstellungen",
            tint = when {
                active && !following -> MaterialTheme.colorScheme.error
                active -> MaterialTheme.colorScheme.primary
                status is SyncStatus.Connecting || status is SyncStatus.Failed -> MaterialTheme.colorScheme.error
                else -> LocalContentColor.current
            }
        )
    }

    if (dialogOpen) {
        SettingsDialog(onDismiss = { dialogOpen = false })
    }
}

@Composable
fun SettingsDialog(onDismiss: () -> Unit) {
    val sync: SyncManager = koinInject()
    val status by sync.status.collectAsState()
    val following by sync.following.collectAsState()
    val peers by sync.peers.collectAsState()
    val clientsCanControl by sync.clientsCanControl.collectAsState()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Einstellungen") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Schließen") } },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                SectionTitle("Geräte synchronisieren")
                when (val s = status) {
                    SyncStatus.Off, is SyncStatus.Failed -> {
                        if (s is SyncStatus.Failed) {
                            Text(s.message, color = MaterialTheme.colorScheme.error)
                        }
                        ConnectSection(sync)
                        Divider()
                        Button(onClick = { sync.startHosting() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Als Master starten")
                        }
                    }

                    is SyncStatus.Hosting -> {
                        Text("Master läuft")
                        Text(
                            if (s.addresses.isEmpty()) "Port ${s.port}"
                            else s.addresses.joinToString("\n") { "$it:${s.port}" },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (s.addresses.isNotEmpty()) {
                            WebViewerUrls(s.addresses.map { "http://$it:${s.port}/" })
                        }
                        SettingSwitch("Clients dürfen steuern", clientsCanControl) { sync.setClientsCanControl(it) }
                        SettingSwitch("Folgen", following) { sync.setFollowing(it) }
                        PeerList(peers)
                        OutlinedButton(onClick = { sync.stop() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Master beenden")
                        }
                    }

                    is SyncStatus.Connecting -> {
                        Text("Verbinde mit ${s.host}:${s.port} …")
                        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        OutlinedButton(onClick = { sync.stop() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Abbrechen")
                        }
                    }

                    is SyncStatus.Connected -> {
                        Text("Verbunden mit ${s.host}:${s.port}")
                        if (!clientsCanControl) {
                            Text(
                                "Der Master erlaubt nur Zuschauen.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        SettingSwitch("Folgen", following) { sync.setFollowing(it) }
                        PeerList(peers)
                        OutlinedButton(onClick = { sync.stop() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Trennen")
                        }
                    }
                }

                Divider()
                SectionTitle("Darstellung")
                ThemeModeSelector()
                Divider()
                ShortcutOverview()
            }
        }
    )
}

@Composable
private fun WebViewerUrls(urls: List<String>) {
    var visible by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Web-Viewer: " + urls.joinToString("  "),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { visible = !visible }) {
            Icon(Icons.Rounded.QrCode, contentDescription = if (visible) "QR-Code ausblenden" else "QR-Code anzeigen")
        }
    }
    AnimatedVisibility(visible) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            urls.forEach { url ->
                // White quiet zone so the code stays scannable in dark mode
                Image(
                    painter = rememberQrCodePainter(url),
                    contentDescription = "QR-Code für $url",
                    modifier = Modifier.size(200.dp).background(Color.White).padding(12.dp),
                )
                Text(url, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

/** Keys handled in the song view, see ChordsScreen.onKey and DesktopChordScreen.handleKeypress. */
private val SHORTCUTS = listOf(
    "Leertaste" to "Auto-Scroll an/aus",
    "+  oder  ]" to "Scroll-Tempo schneller",
    "−  oder  /" to "Scroll-Tempo langsamer",
    "↓  oder  S" to "Nach unten scrollen (halten)",
    "↑  oder  W" to "Nach oben scrollen (halten)",
    "Bild ↑ / Bild ↓" to "Seitenweise scrollen",
    "U" to "Transponieren +1",
    "I" to "Transponieren −1",
    "\\" to "Seitenleiste ein/aus (Desktop)",
    "T" to "Seitenleiste einblenden (Desktop)",
    "F" to "Seitenleiste und Suche ausblenden (Desktop)",
    "G" to "Suche einblenden und fokussieren (Desktop)",
)

@Composable
private fun ShortcutOverview() {
    var expanded by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
    ) {
        Box(Modifier.weight(1f)) { SectionTitle("Tastenkürzel") }
        Icon(
            if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
            contentDescription = if (expanded) "Zuklappen" else "Aufklappen",
        )
    }
    AnimatedVisibility(expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SHORTCUTS.forEach { (keys, action) ->
                Row {
                    Text(
                        keys,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.width(120.dp),
                    )
                    Text(action, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeModeSelector() {
    val settings: AppSettings = koinInject()
    val themeMode by settings.themeMode.collectAsState()
    val options = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Hell", ThemeMode.DARK to "Dunkel")

    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (mode, label) ->
            SegmentedButton(
                selected = themeMode == mode,
                onClick = { settings.setThemeMode(mode) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) {
                Text(label)
            }
        }
    }
}

@Composable
private fun ConnectSection(sync: SyncManager) {
    val hosts by remember { sync.browse() }.collectAsState(emptyList<DiscoveredHost>())
    var address by remember { mutableStateOf("") }

    Text("Master im Netzwerk", style = MaterialTheme.typography.titleSmall)
    if (hosts.isEmpty()) {
        Text("Suche …", style = MaterialTheme.typography.bodySmall)
    }
    hosts.forEach { host ->
        Text(
            "${host.name} (${host.host})",
            modifier = Modifier
                .fillMaxWidth()
                .clickable { sync.connect(host.host, host.port) }
                .padding(vertical = 8.dp),
        )
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = address,
            onValueChange = { address = it.trim() },
            label = { Text("IP oder IP:Port") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Button(
            enabled = address.isNotEmpty(),
            onClick = {
                val host = address.substringBeforeLast(':', address)
                val port = address.substringAfterLast(':', "").toIntOrNull() ?: SYNC_DEFAULT_PORT
                sync.connect(host, port)
            },
        ) {
            Text("Verbinden")
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun PeerList(peers: List<String>) {
    if (peers.isEmpty()) return
    Text("Geräte (${peers.size})", style = MaterialTheme.typography.titleSmall)
    peers.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
}
