package com.example.smoothcam

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private val Gold = Color(0xFFFFD60A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { CameraScreen() } }
    }
}

@Composable
fun CameraScreen() {
    var granted by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result -> granted = result.values.all { it } }

    LaunchedEffect(Unit) {
        permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    if (granted) {
        CameraUi()
    } else {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("Izinkan akses kamera dan mikrofon", color = Color.White)
        }
    }
}

@Composable
fun Pill(text: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x66000000))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(text, color = if (active) Gold else Color.White, fontSize = 13.sp)
    }
}

@Composable
fun CameraUi() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val engine = remember { CameraRecorder(context) }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }

    var videoMode by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var flashOn by remember { mutableStateOf(false) }
    var gridOn by remember { mutableStateOf(false) }
    var ratio169 by remember { mutableStateOf(false) }
    var stabOn by remember { mutableStateOf(true) }
    var front by remember { mutableStateOf(false) }
    var showEv by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(CamInfo()) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var ev by remember { mutableFloatStateOf(0f) }
    var message by remember { mutableStateOf("") }

    LaunchedEffect(videoMode, front, ratio169, stabOn) {
        engine.bind(owner, previewView, videoMode, front, ratio169, stabOn, flashOn) { i ->
            info = i
            zoom = 1f
            ev = 0f
        }
    }
    LaunchedEffect(message) {
        if (message.isNotEmpty()) {
            delay(2500)
            message = ""
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {

        // ---------- Preview ----------
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 64.dp)
                .fillMaxWidth()
                .aspectRatio(if (ratio169) 9f / 16f else 3f / 4f)
                .clip(RoundedCornerShape(12.dp))
        ) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            if (gridOn) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    for (i in 1..2) {
                        drawLine(Color(0x88FFFFFF), Offset(w / 3 * i, 0f), Offset(w / 3 * i, h), 2f)
                        drawLine(Color(0x88FFFFFF), Offset(0f, h / 3 * i), Offset(w, h / 3 * i), 2f)
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { o -> engine.focus(previewView, o.x, o.y) }
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, z, _ -> zoom = engine.pinchZoom(z) }
                    }
            )
        }

        // ---------- Bar atas ----------
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Pill("⚡", flashOn) {
                flashOn = !flashOn
                engine.setFlash(videoMode, flashOn)
            }
            Pill("STB", stabOn) { if (!recording) stabOn = !stabOn }
            Pill(if (ratio169) "16:9" else "4:3") { if (!recording) ratio169 = !ratio169 }
            Pill("GRID", gridOn) { gridOn = !gridOn }
            Pill("EV", showEv) { showEv = !showEv }
        }

        // ---------- Kontrol bawah ----------
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0x55000000))
                .navigationBarsPadding()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (message.isNotEmpty()) {
                Text(message, color = Color.White, fontSize = 13.sp)
            }
            if (showEv && info.evMax > info.evMin) {
                Slider(
                    value = ev,
                    onValueChange = {
                        ev = it
                        engine.setEv(it.roundToInt())
                    },
                    valueRange = info.evMin.toFloat()..info.evMax.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = Gold, activeTrackColor = Gold),
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }

            // Zoom
            val presets = listOf(0.5f, 1f, 2f, 3f, 5f)
                .filter { it >= info.minZoom - 0.01f && it <= info.maxZoom + 0.01f }
                .ifEmpty { listOf(1f) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { z ->
                    val label = if (z < 1f) "0,5" else "${z.toInt()}×"
                    Pill(label, abs(zoom - z) < 0.05f) {
                        zoom = z
                        engine.setZoom(z)
                    }
                }
            }

            // Pilih mode
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Text(
                    "FOTO",
                    color = if (!videoMode) Gold else Color.White,
                    modifier = Modifier.clickable { if (!recording) videoMode = false }
                )
                Text(
                    "VIDEO",
                    color = if (videoMode) Gold else Color.White,
                    modifier = Modifier.clickable { if (!recording) videoMode = true }
                )
            }

            // Shutter + flip
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.size(48.dp))
                Box(
                    Modifier
                        .size(76.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .clickable {
                            if (videoMode) {
                                engine.toggleRecording { rec, msg ->
                                    recording = rec
                                    if (msg != null) message = msg
                                }
                            } else {
                                engine.takePhoto { message = it }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(if (recording) 28.dp else 60.dp)
                            .clip(if (recording) RoundedCornerShape(6.dp) else CircleShape)
                            .background(if (videoMode) Color(0xFFFF3B30) else Color.White)
                    )
                }
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable { if (!recording) front = !front },
                    contentAlignment = Alignment.Center
                ) {
                    Text("⟲", color = Color.White, fontSize = 22.sp)
                }
            }
        }
    }
}
