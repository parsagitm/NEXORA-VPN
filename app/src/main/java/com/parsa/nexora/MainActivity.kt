package com.parsa.nexora
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
private val Background = Color(0xFF080D12)
private val Panel = Color(0xFF141D25)
private val Green = Color(0xFF00E676)
private val White = Color.White
private val Gray = Color(0xFF9EABB5)
private val Red = Color(0xFFFF7070)
private const val API = "https://nexora-api.parsakarimi92j.workers.dev"
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("nexora", MODE_PRIVATE)
        val savedToken = prefs.getString("token", "") ?: ""
        setContent {
            NexoraApp(
                initialToken = savedToken,
                saveToken = { token ->
                    prefs.edit().putString("token", token).apply()
                },
                clearToken = {
                    prefs.edit().remove("token").apply()
                }
            )
        }
    }
}
private data class Server(
    val id: String,
    val name: String,
    val flag: String,
    val status: String
)
private suspend fun apiRequest(
    path: String,
    method: String = "GET",
    body: JSONObject? = null,
    token: String? = null
): JSONObject = withContext(Dispatchers.IO) {
    val connection = URL("$API$path").openConnection() as HttpURLConnection
    try {
        connection.requestMethod = method
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.setRequestProperty("Accept", "application/json")
        if (!token.isNullOrBlank()) {
            connection.setRequestProperty("Authorization", "Bearer $token")
        }
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=utf-8"
            )
            connection.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) {
            connection.inputStream
        } else {
            connection.errorStream
        }
        val response = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
        JSONObject(response)
    } finally {
        connection.disconnect()
    }
}
@Composable
private fun NexoraApp(
    initialToken: String,
    saveToken: (String) -> Unit,
    clearToken: () -> Unit
) {
    var token by remember { mutableStateOf(initialToken) }
    var authenticated by remember { mutableStateOf(false) }
    var banned by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(initialToken.isNotBlank()) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(initialToken) {
        if (initialToken.isNotBlank()) {
            try {
                val result = apiRequest("/api/me", token = initialToken)
                if (result.optBoolean("success")) {
                    token = initialToken
                    authenticated = true
                } else if (result.optString("code") == "ACCOUNT_BANNED") {
                    token = initialToken
                    banned = true
                } else {
                    clearToken()
                    token = ""
                }
            } catch (_: Exception) {
                // Keep the saved token during temporary network failures; do not log users out offline.
            }
        }
        checking = false
    }
    LaunchedEffect(token, authenticated) {
        if (authenticated && token.isNotBlank()) {
            while (true) {
                delay(15000)
                try {
                    val result = apiRequest("/api/me", token = token)
                    if (result.optString("code") == "ACCOUNT_BANNED") {
                        banned = true
                        authenticated = false
                        context.startService(Intent(context, NexoraVpnService::class.java).setAction("com.parsa.nexora.STOP_VPN"))
                        break
                    }
                } catch (_: Exception) {
                    // A temporary network failure does not change account state.
                }
            }
        }
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Background,
            surface = Panel,
            primary = Green
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Background
        ) {
            when {
                checking -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Green)
                }
                banned -> BannedScreen(
                    onLogout = {
                        scope.launch {
                            try { if (token.isNotBlank()) apiRequest("/api/logout", "POST", token = token) } catch (_: Exception) { }
                            clearToken()
                            token = ""
                            banned = false
                            authenticated = false
                        }
                    }
                )
                authenticated -> HomeScreen(
                    token = token,
                    onLogout = {
                        scope.launch {
                            try {
                                apiRequest("/api/logout", "POST", token = token)
                            } catch (_: Exception) {
                            }
                            clearToken()
                            token = ""
                            authenticated = false
                        }
                    }
                )
                else -> AuthScreen(
                    onBanned = { banned = true },
                    onSuccess = { newToken ->
                        token = newToken
                        saveToken(newToken)
                        authenticated = true
                    }
                )
            }
        }
    }
}
@Composable
private fun BannedScreen(onLogout: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("NEXORA", color = Color(0xFFFF3158), fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(28.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1B1018)),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "کاربر شما در NEXORA VPN توسط مدیر حذف شدید!",
                    color = Color(0xFFFF3158), fontSize = 21.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(12.dp))
                Text("دسترسی به تمام امکانات مسدود شده است.", color = Color(0xFFFFB7C4), fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(26.dp))
        OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF3158))) {
            Text("خروج از اپلیکیشن")
        }
    }
}
@Composable
private fun AuthScreen(onBanned: () -> Unit, onSuccess: (String) -> Unit) {
    var registerMode by remember { mutableStateOf(false) }
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .background(Brush.linearGradient(listOf(Color(0xFF080D18), Color(0xFF11162A), Color(0xFF080D18))))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "NEXORA",
            color = Color(0xFFB7A2FF),
            fontSize = 38.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            "YOUR CONNECTION. YOUR FREEDOM.",
            color = Gray,
            fontSize = 11.sp
        )
        Spacer(Modifier.height(30.dp))
        Text(
            if (registerMode) "ساخت حساب کاربری" else "ورود به حساب کاربری",
            color = White,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(18.dp))
        if (registerMode) {
            NexoraInput(firstName, { firstName = it }, "نام")
            NexoraInput(lastName, { lastName = it }, "نام خانوادگی")
        }
        NexoraInput(
            phone,
            { phone = it },
            "شماره موبایل",
            keyboard = KeyboardType.Phone
        )
        NexoraInput(
            password,
            { password = it },
            "رمز عبور",
            password = true
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                if (
                    phone.isBlank() ||
                    password.isBlank() ||
                    (registerMode && (firstName.isBlank() || lastName.isBlank()))
                ) {
                    message = "لطفاً تمام فیلدها را تکمیل کن."
                    return@Button
                }
                if (registerMode && password.length < 8) {
                    message = "رمز عبور باید حداقل ۸ کاراکتر باشد."
                    return@Button
                }
                loading = true
                message = ""
                scope.launch {
                    try {
                        val data = JSONObject().apply {
                            put("phone", phone.trim())
                            put("password", password)
                            if (registerMode) {
                                put("first_name", firstName.trim())
                                put("last_name", lastName.trim())
                            }
                        }
                        val path = if (registerMode) "/api/register" else "/api/login"
                        val result = apiRequest(path, "POST", data)
                        if (result.optString("code") == "ACCOUNT_BANNED") {
                            onBanned()
                        } else if (result.optBoolean("success")) {
                            val newToken = result.optString("token")
                            if (newToken.isNotBlank() && newToken != "null") {
                                onSuccess(newToken)
                            } else {
                                message = "توکن ورود از سرور دریافت نشد."
                            }
                        } else {
                            message = result.optString(
                                "message",
                                result.optString("error", "عملیات ناموفق بود.")
                            )
                        }
                    } catch (e: Exception) {
                        message = "خطا در ارتباط با سرور: ${e.message}"
                    }
                    loading = false
                }
            },
            enabled = !loading,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF7C5CFF),
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(14.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = Background
                )
            } else {
                Text(
                    if (registerMode) "ثبت‌نام" else "ورود",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.height(15.dp))
        Text(
            if (registerMode) "قبلاً حساب ساخته‌ای؟ ورود"
            else "حساب کاربری نداری؟ ثبت‌نام",
            color = Color(0xFFB7A2FF),
            modifier = Modifier.clickable {
                registerMode = !registerMode
                message = ""
            }
        )
        if (message.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            Text(message, color = Red, fontSize = 13.sp)
        }
    }
}
@Composable
private fun NexoraInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboard: KeyboardType = KeyboardType.Text,
    password: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (password) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = White,
            unfocusedTextColor = White,
            focusedContainerColor = Color(0xAA101A2B),
            unfocusedContainerColor = Color(0x88101A2B),
            focusedBorderColor = Color(0xFF7C5CFF),
            unfocusedBorderColor = Color(0x669AA6C4),
            focusedLabelColor = Color(0xFFB7A2FF),
            unfocusedLabelColor = Gray,
            cursorColor = Color(0xFF00D9FF)
        )
    )
}
@Composable
private fun HomeScreen(token: String, onLogout: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("nexora_config", Context.MODE_PRIVATE) }
    var configText by remember { mutableStateOf(prefs.getString("config_text", "") ?: "") }
    var configMessage by remember { mutableStateOf("") }
    var servers by remember { mutableStateOf(emptyList<Server>()) }
    var selected by remember { mutableStateOf(prefs.getString("selected_server", "de-01") ?: "de-01") }
    var page by remember { mutableStateOf("home") }
    var english by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var apiStatus by remember { mutableStateOf("در حال دریافت سرورها...") }
    var sending by remember { mutableStateOf(false) }
    var requestMessage by remember { mutableStateOf("") }
    var showRequest by remember { mutableStateOf(false) }
    var volume by remember { mutableStateOf("30") }
    var expiry by remember { mutableStateOf("30") }
    var note by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val tr: (String, String) -> String = { fa, en -> if (english) en else fa }
    LaunchedEffect(Unit) {
        try {
            val result = apiRequest("/api/servers")
            val arr = result.getJSONArray("servers")
            val list = mutableListOf<Server>()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                list.add(Server(item.getString("id"), item.getString("name"), item.optString("flag", "🌐"), item.optString("status", "coming_soon")))
            }
            servers = list
            if (list.none { it.id == selected } && list.isNotEmpty()) selected = list.first().id
            apiStatus = "متصل"
        } catch (_: Exception) { apiStatus = "خطا در دریافت سرورها" }
        loading = false
    }
    fun submit(gb: Int, days: Int, kind: String, details: String) {
        if (sending) return
        sending = true
        scope.launch {
            try {
                val body = JSONObject().apply {
                    put("server_id", selected); put("mode", kind)
                    put("volume", "$gb GB"); put("expiry", "$days days"); put("note", details)
                }
                val result = apiRequest("/api/config-request", "POST", body, token)
                requestMessage = if (result.optBoolean("success")) {
                    val id = result.optString("request_id", "-")
                    "درخواست $id ثبت شد. پس از بررسی مدیر، کانفیگ به حساب اضافه می‌شود."
                } else result.optString("message", result.optString("error", "ثبت درخواست ناموفق بود."))
                apiStatus = requestMessage
                if (result.optBoolean("success")) showRequest = false
            } catch (_: Exception) { requestMessage = "ارتباط با سرور برقرار نشد." }
            sending = false
        }
    }
    @Composable fun Panel(content: @Composable ColumnScope.() -> Unit) {
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xCC151C32)),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x337C5CFF))) {
            Column(Modifier.padding(16.dp), content = content)
        }
    }
    Column(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF080D18), Color(0xFF11162A), Color(0xFF080D18))))) {
        Row(Modifier.fillMaxWidth().padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(39.dp).background(Brush.linearGradient(listOf(Color(0xFF7C5CFF), Color(0xFF00D9FF))), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                Text("N", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("NEXORA VPN", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                Text("SECURE & ENCRYPTED", color = Color(0xFF9AA6C4), fontSize = 9.sp)
            }
            Text("v0.2.0", color = Color(0xFFC8BCFF), modifier = Modifier.background(Color(0x227C5CFF), RoundedCornerShape(30.dp)).padding(10.dp), fontSize = 11.sp)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            when (page) {
                "home" -> {
                    Text(tr("داشبورد", "Dashboard"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(tr("به فضای امن خودت خوش آمدی.", "Welcome to your secure space."), color = Color(0xFF9AA6C4), fontSize = 12.sp)
                    VpnControls(configText, onNavigate = { page = it })
                    Spacer(Modifier.height(12.dp))
                    Panel {
                        Text(tr("سرور انتخاب‌شده", "Selected server"), color = Color(0xFF9AA6C4), fontSize = 11.sp)
                        val s = servers.firstOrNull { it.id == selected }
                        Row(Modifier.fillMaxWidth().clickable { page = "configs" }.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(s?.flag ?: "🌐", fontSize = 25.sp); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) { Text(s?.name ?: "انتخاب سرور", color = Color.White); Text(apiStatus, color = Color(0xFF9AA6C4), fontSize = 10.sp) }
                            Text("›", color = Color(0xFF00D9FF), fontSize = 24.sp)
                        }
                    }
                }
                "free" -> {
                    Text("NEXORA FREE", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
                    Text(tr("دسترسی رایگان با سهمیه و زمان مشخص.", "Free access with a defined quota and validity."), color = Color(0xFF9AA6C4), fontSize = 12.sp)
                    Spacer(Modifier.height(15.dp))
                    Panel {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text("◇", color = Color(0xFFB9A5FF), fontSize = 48.sp) }
                        Text(tr("پلن رایگان", "Free plan"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("2 GB", color = Color(0xFFB9A5FF), fontSize = 38.sp, fontWeight = FontWeight.ExtraBold)
                        Text(tr("۲۴ ساعت از زمان فعال‌سازی توسط مدیر", "24 hours from admin activation"), color = Color(0xFF9AA6C4), fontSize = 12.sp)
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = { submit(2, 1, "free", "NEXORA FREE: 2GB / 24h") }, enabled = !sending && servers.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(15.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C5CFF))) {
                            if (sending) CircularProgressIndicator(Modifier.size(19.dp), color = Color.White) else Text(tr("درخواست فعال‌سازی پلن رایگان", "Request free plan"), color = Color.White)
                        }
                    }
                    Text(tr("درخواست برای مدیر ارسال می‌شود. سهمیه و اعتبار پس از تخصیص کانفیگ توسط سرور کنترل می‌شود.", "Your request goes to the admin. Quota and expiry are enforced after a config is assigned."), color = Color(0xFF9AA6C4), fontSize = 11.sp, modifier = Modifier.padding(10.dp))
                    if (requestMessage.isNotBlank()) Text(requestMessage, color = Color(0xFF00D9A0), fontSize = 12.sp)
                }
                "configs" -> {
                    Text(tr("کانفیگ‌های من", "My Configs"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(tr("مدیریت سرورها و اتصال‌های ذخیره‌شده.", "Manage servers and saved connections."), color = Color(0xFF9AA6C4), fontSize = 12.sp)
                    Spacer(Modifier.height(12.dp))
                    Panel {
                        Text(tr("انتخاب سرور", "Select server"), color = Color.White, fontWeight = FontWeight.Bold)
                        if (loading) CircularProgressIndicator(color = Color(0xFF7C5CFF))
                        servers.forEach { s ->
                            Row(Modifier.fillMaxWidth().clickable { selected = s.id; prefs.edit().putString("selected_server", s.id).apply() }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(s.flag, fontSize = 23.sp); Spacer(Modifier.width(10.dp))
                                Text(s.name, color = Color.White, modifier = Modifier.weight(1f))
                                if (selected == s.id) Text("✓", color = Color(0xFF00D9FF))
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Panel {
                        Text(tr("کانفیگ ذخیره‌شده", "Saved configuration"), color = Color.White, fontWeight = FontWeight.Bold)
                        OutlinedTextField(value = configText, onValueChange = { configText = it; configMessage = "" }, modifier = Modifier.fillMaxWidth(), label = { Text("VLESS") }, minLines = 3, maxLines = 6)
                        OutlinedButton(onClick = {
                            val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
                            configText = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context).toString() else ""
                            configMessage = if (configText.isBlank()) "کلیپ‌بورد خالی است." else "متن وارد شد."
                        }, modifier = Modifier.fillMaxWidth()) { Text(tr("چسباندن از کلیپ‌بورد", "Paste from clipboard")) }
                        Button(onClick = {
                            try {
                                VlessConfigParser.convert(configText.trim())
                                configText = configText.trim()
                                prefs.edit().putString("config_text", configText).apply()
                                configMessage = "کانفیگ VLESS معتبر است و ذخیره شد."
                            } catch (e: Exception) { configMessage = e.message ?: "کانفیگ VLESS معتبر نیست." }
                        }, enabled = configText.isNotBlank(), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C5CFF))) { Text(tr("بررسی و ذخیره", "Validate & save"), color = Color.White) }
                        if (configMessage.isNotBlank()) Text(configMessage, color = Color(0xFF00D9A0), fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { volume = "30"; expiry = "30"; note = ""; showRequest = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF242C46))) { Text(tr("＋ درخواست کانفیگ جدید", "＋ Request new config"), color = Color.White) }
                }
                "settings" -> {
                    Text(tr("تنظیمات", "Settings"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Panel {
                        Text(tr("زبان برنامه", "App language"), color = Color.White, fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = { english = !english }, modifier = Modifier.fillMaxWidth()) { Text(if (english) "Switch to فارسی" else "Switch to English") }
                        Text(tr("وضعیت سرویس", "Service status") + ": $apiStatus", color = Color(0xFF9AA6C4), fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(15.dp))
                    OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) { Text(tr("خروج از حساب کاربری", "Sign out"), color = Color(0xFFFF718B)) }
                }
                "about" -> Panel {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(72.dp).background(Brush.linearGradient(listOf(Color(0xFF7C5CFF), Color(0xFF00D9FF))), RoundedCornerShape(23.dp)), contentAlignment = Alignment.Center) { Text("N", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold) }
                    }
                    Text("NEXORA VPN", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text(tr("اتصال امن. تجربه‌ای ساده. طراحی نسل جدید.", "Secure connection. Simple experience."), color = Color(0xFF9AA6C4), fontSize = 12.sp)
                    Text("Version 0.2.0", color = Color.White, modifier = Modifier.padding(vertical = 10.dp))
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x2210182B)).clickable { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://instagram.com/qorveh_mobile_parsa"))) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        SocialBrandIcon(instagram = true)
                        Spacer(Modifier.width(12.dp))
                        Column { Text("Instagram", color = Color.White, fontWeight = FontWeight.Bold); Text("@qorveh_mobile_parsa", color = Color(0xFF9AA6C4), fontSize = 11.sp) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x2210182B)).clickable { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/qorveh_mobile_parsa"))) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        SocialBrandIcon(instagram = false)
                        Spacer(Modifier.width(12.dp))
                        Column { Text("Telegram", color = Color.White, fontWeight = FontWeight.Bold); Text("@qorveh_mobile_parsa", color = Color(0xFF9AA6C4), fontSize = 11.sp) }
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
        }
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(start = 12.dp, end = 12.dp, bottom = 12.dp).background(Color(0xEE101A2B), RoundedCornerShape(20.dp)).border(1.dp, Color(0x33A6B1FF), RoundedCornerShape(20.dp)).padding(vertical = 11.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf(Triple("home", "⌂", tr("خانه", "Home")), Triple("free", "◇", tr("رایگان", "Free")), Triple("configs", "▤", tr("کانفیگ‌ها", "Configs")), Triple("settings", "⚙", tr("تنظیمات", "Settings")), Triple("about", "ⓘ", tr("درباره", "About"))).forEach { item ->
                Column(Modifier.clip(RoundedCornerShape(13.dp)).background(if (page == item.first) Color(0x337C5CFF) else Color.Transparent).clickable { page = item.first }.padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(item.second, color = if (page == item.first) Color(0xFFBCA8FF) else Color(0xFF8995B3), fontSize = 20.sp, fontWeight = FontWeight.Medium)
                    Text(item.third, color = if (page == item.first) Color.White else Color(0xFF8995B3), fontSize = 9.sp)
                }
            }
        }
    }
    if (showRequest) AlertDialog(
        onDismissRequest = { if (!sending) showRequest = false }, containerColor = Color(0xFF151C32),
        title = { Text(tr("درخواست کانفیگ جدید", "New config request"), color = Color(0xFFBCA8FF)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(value = volume, onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) volume = it }, label = { Text("GB") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(value = expiry, onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) expiry = it }, label = { Text(tr("مدت اعتبار به روز", "Validity in days")) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(value = note, onValueChange = { note = it.take(1000) }, label = { Text(tr("توضیحات اختیاری", "Optional note")) }, minLines = 2)
        } },
        confirmButton = { Button(enabled = !sending, onClick = {
            val gb = volume.toIntOrNull(); val days = expiry.toIntOrNull()
            if (gb == null || gb !in 1..100000 || days == null || days !in 1..3650) requestMessage = "مقادیر معتبر نیستند."
            else submit(gb, days, "normal", note)
        }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C5CFF))) { Text(tr("ارسال درخواست", "Submit")) } },
        dismissButton = { TextButton(onClick = { showRequest = false }) { Text(tr("انصراف", "Cancel")) } }
    )
}



@Composable
private fun SocialBrandIcon(instagram: Boolean) {
    androidx.compose.foundation.Canvas(Modifier.size(30.dp)) {
        if (instagram) {
            val brush = Brush.linearGradient(listOf(Color(0xFFFFD600), Color(0xFFFF0069), Color(0xFF7638FA)))
            drawRoundRect(brush, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * .28f))
            drawRoundRect(Color.White, topLeft = androidx.compose.ui.geometry.Offset(size.width*.23f,size.height*.23f), size = androidx.compose.ui.geometry.Size(size.width*.54f,size.height*.54f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width*.16f), style = androidx.compose.ui.graphics.drawscope.Stroke(size.width*.07f))
            drawCircle(Color.White, size.width*.105f, androidx.compose.ui.geometry.Offset(size.width*.5f,size.height*.5f), style = androidx.compose.ui.graphics.drawscope.Stroke(size.width*.07f))
            drawCircle(Color.White, size.width*.045f, androidx.compose.ui.geometry.Offset(size.width*.69f,size.height*.31f))
        } else {
            val path = androidx.compose.ui.graphics.Path().apply { moveTo(size.width*.08f,size.height*.45f); lineTo(size.width*.91f,size.height*.12f); lineTo(size.width*.72f,size.height*.88f); lineTo(size.width*.48f,size.height*.65f); lineTo(size.width*.36f,size.height*.79f); lineTo(size.width*.38f,size.height*.58f); close() }
            drawPath(path, Color(0xFF29B6F6))
            drawLine(Color.White, androidx.compose.ui.geometry.Offset(size.width*.38f,size.height*.58f), androidx.compose.ui.geometry.Offset(size.width*.73f,size.height*.32f), size.width*.045f)
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        color = White,
        fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
    )
}
