package com.motionstudio.pro.editor

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.motionstudio.pro.ui.*
import kotlinx.coroutines.delay

private enum class VoState { IDLE, COUNTDOWN, RECORDING, PAUSED }

/**
 * Voice over: countdown 3-2-1, rekam dari mikrofon sambil video diputar dari posisi playhead.
 * Disarankan memakai headset agar suara video tidak ikut terekam.
 */
@Composable
fun VoiceOverDialog(
    initialStartMs: Long, onPlay: () -> Unit, onPause: () -> Unit, onSeek: (Long) -> Unit,
    onDone: (java.io.File, Long) -> Unit, onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val startMs = remember { initialStartMs }
    var state by remember { mutableStateOf(VoState.IDLE) }
    var count by remember { mutableIntStateOf(3) }
    var gain by remember { mutableFloatStateOf(1f) }
    var error by remember { mutableStateOf<String?>(null) }
    val levels = remember { mutableStateListOf<Int>() }
    val recorder = remember { VoiceRecorder(ctx) { l -> levels.add(l); if (levels.size > 60) levels.removeAt(0) } }
    DisposableEffect(Unit) { onDispose { recorder.cancel(); onPause() } }
    LaunchedEffect(gain) { recorder.gain = gain }

    fun beginCountdown() { error = null; levels.clear(); onSeek(startMs); count = 3; state = VoState.COUNTDOWN }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) beginCountdown() else error = "Izin mikrofon ditolak. Aktifkan di Pengaturan aplikasi."
    }

    LaunchedEffect(state) {
        if (state == VoState.COUNTDOWN) {
            while (count > 0) { delay(1000); count-- }
            recorder.gain = gain
            if (recorder.start()) { state = VoState.RECORDING; onPlay() }
            else { state = VoState.IDLE; error = "Mikrofon tidak bisa dibuka" }
        }
    }

    AlertDialog(
        onDismissRequest = { if (state == VoState.IDLE) onDismiss() },
        title = { Text("Voice Over") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (state) {
                    VoState.IDLE -> {
                        Text("Rekaman dimulai dari posisi playhead (${formatTime(startMs)}) sambil video diputar.")
                        Text("Volume input: ${(gain * 100).toInt()}%")
                        Slider(gain, { gain = it }, valueRange = 0.2f..3f)
                    }
                    VoState.COUNTDOWN -> Text(if (count > 0) "Mulai dalam $count…" else "Mulai…", style = MaterialTheme.typography.headlineMedium)
                    else -> {
                        Text(if (state == VoState.PAUSED) "Dijeda" else "● Merekam…", color = if (state == VoState.PAUSED) Cyan else MaterialTheme.colorScheme.error)
                        Canvas(Modifier.fillMaxWidth().height(60.dp)) {
                            val step = size.width / 60
                            levels.forEachIndexed { i, l ->
                                val h = (l / 100f * size.height).coerceAtLeast(2f)
                                drawLine(Cyan, Offset(i * step, size.height / 2 - h / 2), Offset(i * step, size.height / 2 + h / 2), strokeWidth = step * 0.6f)
                            }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            when (state) {
                VoState.IDLE -> Button({
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) beginCountdown()
                    else permission.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text("Rekam") }
                VoState.COUNTDOWN -> {}
                else -> Button({
                    onPause(); val f = recorder.stop()
                    if (f != null) { recorder.keep = true; onDone(f, startMs) } else error = "Rekaman gagal"
                }) { Text("Stop & simpan") }
            }
        },
        dismissButton = {
            Row {
                if (state == VoState.RECORDING) TextButton({ recorder.paused = true; onPause(); state = VoState.PAUSED }) { Text("Jeda") }
                if (state == VoState.PAUSED) TextButton({ recorder.paused = false; onPlay(); state = VoState.RECORDING }) { Text("Lanjut") }
                if (state == VoState.RECORDING || state == VoState.PAUSED) TextButton({
                    onPause(); recorder.cancel(); state = VoState.IDLE; beginCountdown()
                }) { Text("Ulang") }
                if (state != VoState.COUNTDOWN) TextButton({ recorder.cancel(); onPause(); onDismiss() }) { Text("Batal") }
            }
        },
    )
}
