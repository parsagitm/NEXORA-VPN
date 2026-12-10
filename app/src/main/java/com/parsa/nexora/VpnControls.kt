package com.parsa.nexora

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val NexoraPurple = Color(0xFF9567FF)
private val NexoraPurpleDark = Color(0xFF7044DF)
private val NexoraCyan = Color(0xFF00D9FF)
private val NexoraGreen = Color(0xFF00E676)

@Composable
fun VpnControls(configText: String) {
    val context = LocalContext.current
    var status by remember { mutableStateOf(NexoraVpnService.currentStatus) }
    var message by remember { mutableStateOf(NexoraVpnService.currentMessage) }
    var pendingConfig by remember { mutableStateOf("") }
    var elapsedSeconds by remember { mutableIntStateOf(0) }

    fun startVpn(config: String) {
        try {
            val intent = Intent(context, NexoraVpnService::class.java).apply {
                action = NexoraVpnService.ACTION_START
                putExtra(NexoraVpnService.EXTRA_CONFIG_JSON, config)
            }
            ContextCompat.startForegroundService(context, intent)
            message = "درخواست اتصال ارسال شد."
        } catch (e: Exception) {
            status = "error"
            message = e.message ?: "شروع سرویس ناموفق بود."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            if (pendingConfig.isNotBlank()) startVpn(pendingConfig)
        } else {
            status = "disconnected"
            message = "مجوز VPN داده نشد."
        }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == NexoraVpnService.ACTION_STATUS) {
                    status = intent.getStringExtra(NexoraVpnService.EXTRA_STATUS) ?: "error"
                    message = intent.getStringExtra(NexoraVpnService.EXTRA_MESSAGE) ?: ""
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(NexoraVpnService.ACTION_STATUS),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    LaunchedEffect(status) {
        if (status == "running") {
            while (true) {
                val started = NexoraVpnService.connectedAtElapsed
                elapsedSeconds = if (started > 0L) {
                    ((SystemClock.elapsedRealtime() - started) / 1000L).toInt().coerceAtLeast(0)
                } else 0
                delay(1000)
            }
        } else {
            elapsedSeconds = 0
        }
    }

    val connected = status == "running"
    val transition = rememberInfiniteTransition(label = "nexora-wave")
    val wavePhase by transition.animateFloat(
        initialValue = 0f, targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(9000), RepeatMode.Restart),
        label = "wave-phase"
    )
    val reversePhase by transition.animateFloat(
        initialValue = 0f, targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(14000), RepeatMode.Restart),
        label = "wave-reverse"
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF15151D)),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = when (status) {
                    "running" -> "اتصال امن برقرار است"
                    "connecting" -> "در حال اتصال"
                    "error" -> "خطا در اتصال"
                    else -> "متصل نیست"
                },
                color = if (connected) NexoraGreen else Color(0xFFB9B5C5),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(250.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val baseRadius = size.minDimension * 0.385f
                    val amplitude = size.minDimension * 0.028f
                    fun wavePath(phase: Float, secondary: Boolean): Path {
                        val path = Path()
                        for (i in 0..260) {
                            val angle = (i.toFloat() / 260f * 2f * PI).toFloat()
                            val r = baseRadius +
                                sin(angle * 3f + phase) * amplitude +
                                sin(angle * 7f - phase * 0.65f) * amplitude * 0.32f +
                                if (secondary) sin(angle * 5f + phase * 0.4f) * amplitude * 0.25f else 0f
                            val point = Offset(
                                center.x + cos(angle + if (connected) phase * 0.12f else 0f) * r,
                                center.y + sin(angle + if (connected) phase * 0.12f else 0f) * r
                            )
                            if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                        }
                        path.close()
                        return path
                    }
                    val phaseA = if (connected) wavePhase else 0f
                    val phaseB = if (connected) reversePhase else 0f
                    drawPath(wavePath(phaseA, false), NexoraPurple.copy(alpha = 0.8f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                    drawPath(wavePath(phaseB, true), NexoraPurpleDark.copy(alpha = 0.8f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFB99AFF), NexoraPurple, NexoraPurpleDark),
                            center = center,
                            radius = size.minDimension * 0.34f
                        ),
                        radius = size.minDimension * 0.29f,
                        center = center
                    )
                    if (connected) {
                        drawCircle(NexoraCyan.copy(alpha = 0.18f), radius = size.minDimension * 0.33f, center = center, style = Stroke(2.dp.toPx()))
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (connected) formatDuration(elapsedSeconds) else "NEXORA",
                        color = Color.White,
                        fontSize = if (connected) 25.sp else 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (!connected) {
                        Text("VPN", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                    }
                }
            }
            Text(message, color = Color(0xFFAAA6B5), fontSize = 11.sp)
            Spacer(Modifier.height(12.dp))
            if (connected) {
                Button(
                    onClick = {
                        val intent = Intent(context, NexoraVpnService::class.java).apply {
                            action = NexoraVpnService.ACTION_STOP
                        }
                        context.startService(intent)
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF303039), contentColor = Color.White)
                ) { Text("قطع اتصال") }
            } else {
                Button(
                    onClick = {
                        if (configText.isBlank()) {
                            message = "ابتدا یک کانفیگ VLESS اضافه و ذخیره کن."
                        } else {
                            try {
                                pendingConfig = VlessConfigParser.convert(configText.trim())
                                val permission = VpnService.prepare(context)
                                if (permission == null) startVpn(pendingConfig) else permissionLauncher.launch(permission)
                            } catch (e: Exception) {
                                status = "error"
                                message = e.message ?: "کانفیگ نامعتبر است."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = NexoraPurple, contentColor = Color.White)
                ) { Text("اتصال", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

private fun formatDuration(totalSeconds: Int): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}
