package com.example.parcial3

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Parcial3Screen()
                }
            }
        }
    }
}

private fun hasBluetoothConnectPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun BluetoothDevice.safeLabel(context: Context): String {
    return if (hasBluetoothConnectPermission(context)) {
        try {
            "${name ?: "Dispositivo"} ($address)"
        } catch (_: SecurityException) {
            "Dispositivo Bluetooth (Sin permiso)"
        }
    } else {
        "Dispositivo Bluetooth (Permiso requerido)"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Parcial3Screen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val btManager = remember { Esp32BluetoothManager(context) }
    val audioEngine = remember { WhiteNoiseAudioEngine() }

    DisposableEffect(Unit) {
        onDispose {
            audioEngine.stop()
            btManager.disconnect()
        }
    }

    var pairedDevices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var selectedDevice by remember { mutableStateOf<BluetoothDevice?>(null) }
    var btDropdownExpanded by remember { mutableStateOf(false) }
    var isConnected by remember { mutableStateOf(false) }
    var connectionStatus by remember { mutableStateOf("Desconectado del ESP32") }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms.values.all { it }) {
            pairedDevices = btManager.getPairedDevices()
            if (pairedDevices.isNotEmpty() && selectedDevice == null) {
                selectedDevice = pairedDevices.first()
            }
        } else {
            connectionStatus = "Permisos Bluetooth denegados"
        }
    }

    LaunchedEffect(Unit) {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN)
        }
        permissionLauncher.launch(permissions)
    }

    var selectedProgram by remember { mutableStateOf(NeuroProgram.A0) }
    var programSpinnerExpanded by remember { mutableStateOf(false) }

    var isTestMode by remember { mutableStateOf(true) }
    var maxLedIntensity by remember { mutableFloatStateOf(80f) }
    var whiteNoiseVolume by remember { mutableFloatStateOf(65f) }
    var whiteNoisePitch by remember { mutableFloatStateOf(50f) }
    var isWhiteNoiseSelected by remember { mutableStateOf(true) }
    var showProgressChart by remember { mutableStateOf(true) }

    var isRunning by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var elapsedRealSeconds by remember { mutableFloatStateOf(0f) }

    val totalDurationRealSeconds = remember(selectedProgram, isTestMode) {
        if (isTestMode) selectedProgram.durationMinutes.toFloat()
        else selectedProgram.durationMinutes * 60f
    }

    val currentProgramMinutes = remember(elapsedRealSeconds, isTestMode) {
        if (isTestMode) elapsedRealSeconds else elapsedRealSeconds / 60f
    }

    val currentEval = remember(selectedProgram, currentProgramMinutes) {
        selectedProgram.evaluateAt(currentProgramMinutes)
    }

    val effectiveLedOutput = ((currentEval.ledAmplitudePct / 100f) * maxLedIntensity)
        .coerceIn(0f, 100f)

    LaunchedEffect(whiteNoiseVolume, whiteNoisePitch, isWhiteNoiseSelected, currentEval.frequencyHz) {
        audioEngine.volumePct = whiteNoiseVolume
        audioEngine.tonePitchPct = whiteNoisePitch
        audioEngine.isWhiteNoiseMode = isWhiteNoiseSelected
        audioEngine.modulationFreqHz = currentEval.frequencyHz
    }

    LaunchedEffect(isRunning, isPaused, selectedProgram, isTestMode) {
        if (isRunning && !isPaused) {
            audioEngine.start()
            val tickMs = 100L
            while (isRunning && !isPaused && elapsedRealSeconds < totalDurationRealSeconds) {
                val eval = selectedProgram.evaluateAt(
                    if (isTestMode) elapsedRealSeconds else elapsedRealSeconds / 60f
                )
                val ledOut = ((eval.ledAmplitudePct / 100f) * maxLedIntensity).toInt()
                val cmd = String.format(
                    Locale.US,
                    "RUN,%s,%.2f,%d,%d",
                    selectedProgram.code,
                    eval.frequencyHz,
                    ledOut,
                    eval.patternId
                )
                btManager.sendCommand(cmd)

                delay(tickMs.milliseconds)
                elapsedRealSeconds += tickMs / 1000f
            }

            if (elapsedRealSeconds >= totalDurationRealSeconds) {
                isRunning = false
                isPaused = false
                audioEngine.stop()
                btManager.sendCommand("STOP,${selectedProgram.code},0.00,0,0")
            }
        } else {
            audioEngine.stop()
            if (!isRunning) {
                btManager.sendCommand("STOP,${selectedProgram.code},0.00,0,0")
            } else if (isPaused) {
                btManager.sendCommand("PAUSE,${selectedProgram.code},0.00,0,0")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Parcial3",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )

        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFF3F6FA))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("1. Conexión Bluetooth (ESP32)", fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Estado: $connectionStatus",
                    color = if (isConnected) Color(0xFF1B7F3A) else Color(0xFFB3261E),
                    fontSize = 13.sp
                )

                ExposedDropdownMenuBox(
                    expanded = btDropdownExpanded,
                    onExpandedChange = { btDropdownExpanded = !btDropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedDevice?.safeLabel(context)
                            ?: "Selecciona ESP32 emparejado",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Dispositivo Bluetooth") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = btDropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = btDropdownExpanded,
                        onDismissRequest = { btDropdownExpanded = false }
                    ) {
                        pairedDevices.forEach { device ->
                            DropdownMenuItem(
                                text = { Text(device.safeLabel(context)) },
                                onClick = {
                                    selectedDevice = device
                                    btDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (!hasBluetoothConnectPermission(context)) {
                                connectionStatus = "Falta permiso BLUETOOTH_CONNECT"
                                return@Button
                            }
                            pairedDevices = btManager.getPairedDevices()
                            val target = selectedDevice ?: return@Button
                            val deviceName = target.safeLabel(context)
                            scope.launch {
                                connectionStatus = "Conectando..."
                                val res = btManager.connect(target)
                                isConnected = res.isSuccess
                                connectionStatus = if (res.isSuccess) {
                                    "Conectado a $deviceName"
                                } else {
                                    "Error al conectar: ${res.exceptionOrNull()?.message}"
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Conectar")
                    }

                    OutlinedButton(
                        onClick = {
                            btManager.disconnect()
                            isConnected = false
                            connectionStatus = "Desconectado"
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Desconectar")
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFF3F6FA))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("2. Selección de Programa y Escala", fontWeight = FontWeight.SemiBold)

                ExposedDropdownMenuBox(
                    expanded = programSpinnerExpanded,
                    onExpandedChange = {
                        if (!isRunning) programSpinnerExpanded = !programSpinnerExpanded
                    }
                ) {
                    OutlinedTextField(
                        value = selectedProgram.title,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !isRunning,
                        label = { Text("Programa (Spinner)") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = programSpinnerExpanded)
                        },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = !isRunning)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = programSpinnerExpanded,
                        onDismissRequest = { programSpinnerExpanded = false }
                    ) {
                        NeuroProgram.entries.forEach { prog ->
                            DropdownMenuItem(
                                text = { Text(prog.title) },
                                onClick = {
                                    selectedProgram = prog
                                    elapsedRealSeconds = 0f
                                    programSpinnerExpanded = false
                                }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Modo Prueba (1 min = 1 seg)", fontWeight = FontWeight.Medium)
                        Text(
                            text = if (isTestMode)
                                "Duración escalada: ${selectedProgram.durationMinutes} segundos"
                            else
                                "Duración real: ${selectedProgram.durationMinutes} minutos",
                            fontSize = 12.sp,
                            color = Color.DarkGray
                        )
                    }
                    Switch(
                        checked = isTestMode,
                        enabled = !isRunning,
                        onCheckedChange = {
                            isTestMode = it
                            elapsedRealSeconds = 0f
                        }
                    )
                }
            }
        }

        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFF3F6FA))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("3. Configuración de Estímulos", fontWeight = FontWeight.SemiBold)

                Text("Intensidad máxima LEDs: ${maxLedIntensity.toInt()}%")
                Slider(
                    value = maxLedIntensity,
                    onValueChange = { maxLedIntensity = it },
                    valueRange = 0f..100f
                )

                Text("Tipo de Audio:", fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isWhiteNoiseSelected,
                        onClick = { isWhiteNoiseSelected = true },
                        label = { Text("Ruido Blanco") }
                    )
                    FilterChip(
                        selected = !isWhiteNoiseSelected,
                        onClick = { isWhiteNoiseSelected = false },
                        label = { Text("Tono Modulado") }
                    )
                }

                Text("Volumen Ruido Blanco / Tono: ${whiteNoiseVolume.toInt()}%")
                Slider(
                    value = whiteNoiseVolume,
                    onValueChange = { whiteNoiseVolume = it },
                    valueRange = 0f..100f
                )

                Text("Tono / Pitch (Grave ↔ Agudo): ${whiteNoisePitch.toInt()}%")
                Slider(
                    value = whiteNoisePitch,
                    onValueChange = { whiteNoisePitch = it },
                    valueRange = 0f..100f
                )
            }
        }

        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFF3F6FA))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("4. Mostrar Gráfica de Progreso", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = showProgressChart,
                            onClick = { showProgressChart = true },
                            label = { Text("Sí") }
                        )
                        FilterChip(
                            selected = !showProgressChart,
                            onClick = { showProgressChart = false },
                            label = { Text("No") }
                        )
                    }
                }

                val unitLabel = if (isTestMode) "seg" else "min"
                val currentDisplayTime = if (isTestMode) elapsedRealSeconds else elapsedRealSeconds / 60f
                val totalDisplayTime = selectedProgram.durationMinutes.toFloat()

                Text(
                    text = String.format(
                        Locale.US,
                        "Tiempo: %.1f / %.0f %s  |  Frec: %.1f Hz  |  LED: %.0f%%",
                        currentDisplayTime,
                        totalDisplayTime,
                        unitLabel,
                        currentEval.frequencyHz,
                        effectiveLedOutput
                    ),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF0D47A1)
                )

                if (showProgressChart) {
                    ProgramProgressChart(
                        program = selectedProgram,
                        currentProgramMinutes = currentProgramMinutes,
                        isTestMode = isTestMode
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    if (!isRunning) {
                        if (elapsedRealSeconds >= totalDurationRealSeconds) {
                            elapsedRealSeconds = 0f
                        }
                        isRunning = true
                        isPaused = false
                    } else {
                        isPaused = !isPaused
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                Text(
                    text = when {
                        !isRunning -> "Iniciar Programa"
                        isPaused -> "Reanudar"
                        else -> "Pausar"
                    },
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = {
                    isRunning = false
                    isPaused = false
                    elapsedRealSeconds = 0f
                },
                modifier = Modifier
                    .weight(0.7f)
                    .height(50.dp)
            ) {
                Text("Detener")
            }
        }
    }
}

@Composable
fun ProgramProgressChart(
    program: NeuroProgram,
    currentProgramMinutes: Float,
    isTestMode: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White, RoundedCornerShape(8.dp))
            .padding(12.dp)
    ) {
        Text(
            text = "Curva de Frecuencia (0 - 40 Hz) | Eje X en ${if (isTestMode) "segundos" else "minutos"}",
            fontSize = 11.sp,
            color = Color.Gray
        )
        Spacer(modifier = Modifier.height(6.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
        ) {
            val maxFreq = 40f
            val totalMin = program.durationMinutes.toFloat()

            for (hz in 0..40 step 10) {
                val y = size.height - (hz / maxFreq) * size.height
                drawLine(
                    color = Color(0xFFE0E0E0),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx()
                )
            }

            val path = Path()
            program.points.forEachIndexed { idx, pt ->
                val x = (pt.minuteMark / totalMin) * size.width
                val y = size.height - (pt.frequencyHz / maxFreq) * size.height
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }

            drawPath(
                path = path,
                color = Color(0xFF1976D2),
                style = Stroke(width = 3.dp.toPx())
            )

            val clampedMin = currentProgramMinutes.coerceIn(0f, totalMin)
            val currentX = (clampedMin / totalMin) * size.width
            val currentPt = program.evaluateAt(clampedMin)
            val currentY = size.height - (currentPt.frequencyHz / maxFreq) * size.height

            drawLine(
                color = Color(0xFFD32F2F),
                start = Offset(currentX, 0f),
                end = Offset(currentX, size.height),
                strokeWidth = 2.dp.toPx()
            )

            drawCircle(
                color = Color(0xFFD32F2F),
                radius = 5.dp.toPx(),
                center = Offset(currentX, currentY)
            )
        }
    }
}