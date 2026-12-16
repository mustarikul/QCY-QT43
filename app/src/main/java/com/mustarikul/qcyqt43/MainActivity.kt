package com.mustarikul.qcyqt43

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mustarikul.qcyqt43.ble.Qt43BleClient
import com.mustarikul.qcyqt43.protocol.*
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private lateinit var bleClient: Qt43BleClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        bleClient = Qt43BleClient(applicationContext)
        setContent {
            val dark = isSystemInDarkTheme()
            val ctx = LocalContext.current
            val colors = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            MaterialTheme(colorScheme = colors) {
                Qt43App(bleClient)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bleClient.disconnect()
    }
}

@Composable
fun Qt43App(ble: Qt43BleClient) {
    val state by ble.state.collectAsState()
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) ble.startScanAndConnect()
    }

    fun connectWithPerms() {
        val perms = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        val missing = perms.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) ble.startScanAndConnect() else permLauncher.launch(missing.toTypedArray())
    }

    LaunchedEffect(Unit) {
        connectWithPerms()
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Outlined.Home, contentDescription = "Home") },
                    label = { Text("Home") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Outlined.GraphicEq, contentDescription = "Sound") },
                    label = { Text("Sound") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Outlined.TouchApp, contentDescription = "Controls") },
                    label = { Text("Controls") }
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    icon = { Icon(Icons.Outlined.Headphones, contentDescription = "Device") },
                    label = { Text("Device") }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(4.dp))
            when (tab) {
                0 -> HomeTab(state, onConnect = ::connectWithPerms, onDisconnect = ble::disconnect, onGameMode = ble::setGameMode, onOpenSound = { tab = 1 })
                1 -> SoundTab(state, onSelectPreset = ble::selectPreset, onCustomEq = ble::setCustomEq, onBalance = ble::setBalance)
                2 -> ControlsTab(state, onSetGesture = ble::setGesture)
                3 -> DeviceTab(state, onSleepMode = ble::setSleepMode, onPromptVol = ble::setPromptVolume, onAutoPowerOff = ble::setAutoPowerOff, onPowerOff = ble::powerOff)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
fun HomeTab(
    state: Qt43State,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onGameMode: (Boolean) -> Unit,
    onOpenSound: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text("QCY QT43", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (state.connected) "Connected • Firmware ${state.firmware}" else state.statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        FilledTonalButton(onClick = if (state.connected) onDisconnect else onConnect) {
            Text(if (state.connected) "Disconnect" else "Connect")
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Battery", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                BatteryItem("Left", state.batteryLeft)
                BatteryItem("Case", state.batteryCase)
                BatteryItem("Right", state.batteryRight)
            }
        }
    }

    Card(modifier = Modifier.fillMaxWidth().clickable { onOpenSound() }) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Sound", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                val label = EqPreset.fromId(state.eqPresetId)?.label ?: "Custom"
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null)
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Game mode", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (state.gameMode) "Low latency on" else "Off",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = state.gameMode, onCheckedChange = onGameMode, enabled = state.connected)
        }
    }
}

@Composable
fun BatteryItem(label: String, level: Int?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(
            if (level != null) "$level%" else "—",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun SoundTab(
    state: Qt43State,
    onSelectPreset: (EqPreset) -> Unit,
    onCustomEq: (List<Int>) -> Unit,
    onBalance: (Int) -> Unit
) {
    Text("Sound", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)

    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        EqPreset.entries.forEach { preset ->
            FilterChip(
                selected = state.eqPresetId == preset.id,
                onClick = { onSelectPreset(preset) },
                enabled = state.connected,
                label = { Text(preset.label) }
            )
        }
    }

    var selectedBand by remember { mutableIntStateOf(0) }
    var draftGains by remember(state.eqGains) { mutableStateOf(state.eqGains.map { it.coerceIn(-6, 6) }) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val activeName = EqPreset.fromId(state.eqPresetId)?.label ?: "Custom"
            Text("On earbuds: $activeName", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            EqCurvePreview(gains = state.eqGains, modifier = Modifier.fillMaxWidth().height(120.dp))

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Qt43Protocol.EQ_FREQS.forEachIndexed { idx, freq ->
                    FilterChip(
                        selected = selectedBand == idx,
                        onClick = { selectedBand = idx },
                        label = { Text("$freq (${draftGains[idx]})") }
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${Qt43Protocol.EQ_FREQS[selectedBand]} Hz", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = draftGains[selectedBand].toFloat(),
                    onValueChange = { v ->
                        val next = draftGains.toMutableList()
                        next[selectedBand] = v.roundToInt().coerceIn(-6, 6)
                        draftGains = next
                    },
                    onValueChangeFinished = { onCustomEq(draftGains) },
                    valueRange = -6f..6f,
                    steps = 11,
                    enabled = state.connected,
                    modifier = Modifier.weight(1f)
                )
                Text("${draftGains[selectedBand]} dB", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Left-right balance", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        state.balance < 50 -> "L ${50 - state.balance}"
                        state.balance > 50 -> "R ${state.balance - 50}"
                        else -> "Centre"
                    },
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = state.balance.toFloat(),
                onValueChange = { onBalance(it.roundToInt()) },
                valueRange = 0f..100f,
                enabled = state.connected
            )
        }
    }
}

@Composable
fun EqCurvePreview(gains: List<Int>, modifier: Modifier = Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val zeroColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier = modifier) {
        val midY = size.height / 2f
        drawLine(zeroColor, Offset(0f, midY), Offset(size.width, midY), strokeWidth = 2f)
        if (gains.isEmpty()) return@Canvas
        val maxAbs = maxOf(6, gains.maxOf { kotlin.math.abs(it) }).toFloat()
        val stepX = size.width / (gains.size - 1).coerceAtLeast(1)
        val path = Path()
        gains.forEachIndexed { i, g ->
            val x = i * stepX
            val y = midY - (g / maxAbs) * (size.height * 0.42f)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            drawCircle(lineColor, radius = 6f, center = Offset(x, y))
        }
        drawPath(path, lineColor, style = Stroke(width = 4f, cap = StrokeCap.Round))
    }
}

@Composable
fun ControlsTab(state: Qt43State, onSetGesture: (Int, Int, Int) -> Unit) {
    Text("Controls", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    var editing by remember { mutableStateOf<Pair<Int, GestureType>?>(null) }

    listOf(1 to "Left earbud", 2 to "Right earbud").forEach { (side, title) ->
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                GestureType.entries.forEach { g ->
                    val actionId = state.gestures[side to g.id] ?: 0
                    val actionLabel = GestureAction.fromId(actionId).label
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = state.connected) { editing = side to g }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(g.label, style = MaterialTheme.typography.bodyLarge)
                        Text(actionLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }

    editing?.let { (side, g) ->
        val current = state.gestures[side to g.id] ?: 0
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(g.label) },
            text = {
                Column {
                    GestureAction.entries.forEach { act ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSetGesture(side, g.id, act.id)
                                    editing = null
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = current == act.id, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(act.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editing = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun DeviceTab(
    state: Qt43State,
    onSleepMode: (Boolean) -> Unit,
    onPromptVol: (Int) -> Unit,
    onAutoPowerOff: (Int) -> Unit,
    onPowerOff: () -> Unit
) {
    Text("Device", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Sleep mode", style = MaterialTheme.typography.titleMedium)
                    Text("Disable touch controls", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = state.sleepMode, onCheckedChange = onSleepMode, enabled = state.connected)
            }

            HorizontalDivider()

            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Voice prompt volume", style = MaterialTheme.typography.titleMedium)
                    Text("${state.promptVolume}", color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = state.promptVolume.toFloat(),
                    onValueChange = { onPromptVol(it.roundToInt()) },
                    valueRange = 0f..16f,
                    steps = 15,
                    enabled = state.connected
                )
            }

            HorizontalDivider()

            Text("Timed power off", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0 to "Off", 15 to "15m", 30 to "30m", 60 to "60m", 90 to "90m").forEach { (mins, label) ->
                    FilterChip(
                        selected = state.autoPowerOffMinutes == mins,
                        onClick = { onAutoPowerOff(mins) },
                        enabled = state.connected,
                        label = { Text(label) }
                    )
                }
            }
        }
    }

    OutlinedButton(
        onClick = onPowerOff,
        enabled = state.connected,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
    ) {
        Text("Power off earbuds")
    }
}
