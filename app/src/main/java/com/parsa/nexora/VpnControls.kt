package com.parsa.nexora

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
private val NexoraCyan = Color(0xFF00D9FF)
private val NexoraGreen = Color(0xFF00E676)

@Composable
fun VpnControls(configText: String, onNavigate: (String) -> Unit = {}) {
    val context = LocalContext.current
    var status by remember { mutableStateOf(NexoraVpnService.currentStatus) }
    var message by remember { mutableStateOf(NexoraVpnService.currentMessage) }
    var pendingConfig by remember { mutableStateOf("") }
    var elapsed by remember { mutableIntStateOf(0) }
    fun startVpn(json: String) {
        try {
            val i = Intent(context, NexoraVpnService::class.java).apply { action = NexoraVpnService.ACTION_START; putExtra(NexoraVpnService.EXTRA_CONFIG_JSON, json) }
            ContextCompat.startForegroundService(context, i); message = "درخواست اتصال ارسال شد."
        } catch (e: Exception) { status = "error"; message = e.message ?: "شروع سرویس ناموفق بود." }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK && pendingConfig.isNotBlank()) startVpn(pendingConfig)
        else { status = "disconnected"; message = "مجوز VPN داده نشد." }
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                if (i?.action == NexoraVpnService.ACTION_STATUS) {
                    status = i.getStringExtra(NexoraVpnService.EXTRA_STATUS) ?: "error"
                    message = i.getStringExtra(NexoraVpnService.EXTRA_MESSAGE) ?: ""
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(NexoraVpnService.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    LaunchedEffect(status) {
        if (status == "running") while (true) {
            val started = NexoraVpnService.connectedAtElapsed
            elapsed = if (started > 0L) ((SystemClock.elapsedRealtime() - started) / 1000L).toInt().coerceAtLeast(0) else 0
            delay(1000)
        } else elapsed = 0
    }
    val connected = status == "running"
    val anim = rememberInfiniteTransition(label = "nexora-wave")
    val phase1 by anim.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(9000), RepeatMode.Restart), label = "phase1")
    val phase2 by anim.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(14000), RepeatMode.Restart), label = "phase2")
    Card(Modifier.fillMaxWidth().padding(top = 12.dp), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color(0xCC151C32)), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x447C5CFF))) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(when (status) { "running" -> "وضعیت: متصل"; "connecting" -> "در حال اتصال..."; "error" -> "خطا در اتصال"; else -> "وضعیت: قطع شده" }, color = if (connected) NexoraGreen else Color(0xFFB9B5C5), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Box(Modifier.fillMaxWidth().height(278.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(224.dp)) {
                    val c = Offset(size.width / 2f, size.height / 2f); val base = size.minDimension * .43f; val amp = size.minDimension * .035f
                    fun wave(phase: Float, second: Boolean): Path {
                        val p = Path()
                        for (i in 0..260) {
                            val a = i.toFloat() / 260f * 2f * PI.toFloat()
                            val r = base + sin(a * 3f + phase) * amp + sin(a * 7f - phase * .65f) * amp * .32f + if (second) sin(a * 5f + phase * .4f) * amp * .25f else 0f
                            val x = c.x + cos(a) * r; val y = c.y + sin(a) * r
                            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                        }
                        p.close(); return p
                    }
                    drawCircle(Color(0x227C5CFF), size.minDimension * .46f, c)
                    drawPath(wave(if (connected) phase1 else 0f, false), NexoraPurple.copy(alpha = .88f), style = Stroke(2.8.dp.toPx(), cap = StrokeCap.Round))
                    drawPath(wave(if (connected) phase2 else 0f, true), NexoraCyan.copy(alpha = .58f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
                    if (connected) drawCircle(NexoraGreen.copy(alpha = .2f), size.minDimension * .47f, c, style = Stroke(3.dp.toPx()))
                }
                Box(Modifier.size(136.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFFC8B1FF), NexoraPurple, Color(0xFF7044DF)))).border(1.dp, Color(0x99E5D8FF), CircleShape).clickable {
                    if (connected) context.startService(Intent(context, NexoraVpnService::class.java).setAction(NexoraVpnService.ACTION_STOP))
                    else if (configText.isBlank()) message = "ابتدا یک کانفیگ VLESS اضافه و ذخیره کن."
                    else try {
                        pendingConfig = VlessConfigParser.convert(configText.trim())
                        val p = VpnService.prepare(context)
                        if (p == null) startVpn(pendingConfig) else permission.launch(p)
                    } catch (e: Exception) { status = "error"; message = e.message ?: "کانفیگ نامعتبر است." }
                }, contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (connected) timerText(elapsed) else if (status == "connecting") "..." else "NEXORA", color = Color.White, fontSize = if (connected) 22.sp else 19.sp, fontWeight = FontWeight.ExtraBold)
                        Text(if (connected) "TAP TO STOP" else "TAP TO CONNECT", color = Color.White.copy(alpha = .82f), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    }
                }
                OrbMenu("⌖", "سرور", Modifier.align(Alignment.TopCenter)) { onNavigate("configs") }
                OrbMenu("▤", "کانفیگ", Modifier.align(Alignment.CenterEnd).offset(x = (-2).dp, y = (-34).dp)) { onNavigate("configs") }
                OrbMenu("◇", "رایگان", Modifier.align(Alignment.BottomCenter)) { onNavigate("free") }
                OrbMenu("⚙", "تنظیمات", Modifier.align(Alignment.CenterStart).offset(x = 2.dp, y = (-34).dp)) { onNavigate("settings") }
            }
            Text(if (connected) "NEXORA SECURE • CONNECTED" else "NEXORA SECURE", color = Color(0xFFB8C4E2), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(5.dp))
            Text(message.ifBlank { if (connected) "اتصال امن برقرار است." else "برای اتصال، دکمه دایره‌ای را لمس کن." }, color = Color(0xFF9AA6C4), fontSize = 10.sp)
        }
    }
}

@Composable
private fun OrbMenu(icon: String, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.width(64.dp).clip(CircleShape).clickable(onClick = onClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(39.dp).background(Color(0xDD202744), CircleShape).border(1.dp, Color(0x667C5CFF), CircleShape), contentAlignment = Alignment.Center) { Text(icon, color = Color(0xFFD6CCFF), fontSize = 18.sp) }
        Text(label, color = Color(0xFFADB9D8), fontSize = 8.sp)
    }
}

private fun timerText(total: Int): String {
    val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
    return "%02d:%02d:%02d".format(h, m, s)
}
