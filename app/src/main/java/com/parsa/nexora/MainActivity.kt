package com.parsa.nexora

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import android.os.Bundle
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private val prefs by lazy { getSharedPreferences("nexora", MODE_PRIVATE) }
    private val configPrefs by lazy { getSharedPreferences("nexora_config", MODE_PRIVATE) }
    private var pendingVpnJson = ""

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && pendingVpnJson.isNotBlank()) startVpnService(pendingVpnJson)
        else sendVpnStatus("disconnected", "مجوز VPN داده نشد.", 0)
    }

    private val vpnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == NexoraVpnService.ACTION_STATUS) {
                val status = intent.getStringExtra(NexoraVpnService.EXTRA_STATUS) ?: "error"
                val message = intent.getStringExtra(NexoraVpnService.EXTRA_MESSAGE) ?: ""
                sendVpnStatus(status, message, elapsedSeconds())
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 13, 24)
        window.navigationBarColor = android.graphics.Color.rgb(8, 13, 24)
        web = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.rgb(8, 13, 24))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.scheme == "file") return false
                    if (uri.scheme == "https" || uri.scheme == "http") {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                        return true
                    }
                    return true
                }
                override fun onPageFinished(view: WebView, url: String) {
                    super.onPageFinished(view, url)
                    verifySessionAndNotify()
                }
            }
            addJavascriptInterface(NexoraBridge(), "Nexora")
            loadUrl("file:///android_asset/index.html")
        }
        setContentView(web)
        ContextCompat.registerReceiver(this, vpnReceiver, IntentFilter(NexoraVpnService.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun api(path: String, method: String = "GET", body: JSONObject? = null, token: String? = null): JSONObject {
        val conn = URL("$API$path").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            conn.setRequestProperty("Accept", "application/json")
            if (!token.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return JSONObject(stream?.bufferedReader()?.use { it.readText() } ?: "{}")
        } finally { conn.disconnect() }
    }

    private fun verifySessionAndNotify() {
        thread {
            val token = prefs.getString("token", "") ?: ""
            var authenticated = false
            var banned = false
            if (token.isNotBlank()) {
                try {
                    val result = api("/api/me", token = token)
                    authenticated = result.optBoolean("success")
                    banned = result.optString("code") == "ACCOUNT_BANNED"
                    if (!authenticated && !banned) prefs.edit().remove("token").apply()
                } catch (_: Exception) { authenticated = true }
            }
            val assignedConfigs = if (authenticated) {
                try { api("/api/my-configs", token = token).optJSONArray("configs") ?: JSONArray() }
                catch (_: Exception) { JSONArray() }
            } else JSONArray()
            val state = JSONObject().apply {
                put("authenticated", authenticated); put("banned", banned)
                put("config", configPrefs.getString("config_text", "") ?: "")
                put("assignedConfigs", assignedConfigs)
                put("status", NexoraVpnService.currentStatus)
                put("message", NexoraVpnService.currentMessage)
                put("elapsed", elapsedSeconds())
            }
            runOnUiThread { web.evaluateJavascript("window.onNativeReady && window.onNativeReady($state)", null) }
        }
    }

    private fun elapsedSeconds(): Int {
        val start = NexoraVpnService.connectedAtElapsed
        return if (start > 0L && NexoraVpnService.currentStatus == "running")
            ((SystemClock.elapsedRealtime() - start) / 1000L).toInt().coerceAtLeast(0) else 0
    }

    private fun sendVpnStatus(status: String, message: String, elapsed: Int) {
        val safeStatus = JSONObject.quote(status)
        val safeMessage = JSONObject.quote(message)
        runOnUiThread {
            if (::web.isInitialized) web.evaluateJavascript("window.onVpnStatus && window.onVpnStatus($safeStatus,$safeMessage,$elapsed)", null)
        }
    }

    private fun startVpnService(json: String) {
        try {
            val intent = Intent(this, NexoraVpnService::class.java).apply {
                action = NexoraVpnService.ACTION_START
                putExtra(NexoraVpnService.EXTRA_CONFIG_JSON, json)
            }
            ContextCompat.startForegroundService(this, intent)
            sendVpnStatus("connecting", "درخواست اتصال ارسال شد.", 0)
        } catch (e: Exception) { sendVpnStatus("error", e.message ?: "شروع سرویس ناموفق بود.", 0) }
    }

    inner class NexoraBridge {
        @JavascriptInterface fun onPageReady() { runOnUiThread { verifySessionAndNotify() } }

        @JavascriptInterface fun authenticate(mode: String, first: String, last: String, phone: String, password: String) {
            thread {
                val result = try {
                    val body = JSONObject().apply {
                        put("phone", phone.trim()); put("password", password)
                        if (mode == "register") { put("first_name", first.trim()); put("last_name", last.trim()) }
                    }
                    val path = if (mode == "register") "/api/register" else "/api/login"
                    val response = api(path, "POST", body)
                    if (response.optBoolean("success")) {
                        val token = response.optString("token")
                        if (token.isNotBlank() && token != "null") {
                            prefs.edit().putString("token", token).apply()
                            JSONObject().put("success", true)
                        } else JSONObject().put("success", false).put("message", "توکن ورود از سرور دریافت نشد.")
                    } else JSONObject().put("success", false).put("banned", response.optString("code") == "ACCOUNT_BANNED").put("message", response.optString("message", response.optString("error", "ورود ناموفق بود.")))
                } catch (e: Exception) { JSONObject().put("success", false).put("message", "خطا در ارتباط با سرور: ${e.message}") }
                runOnUiThread { web.evaluateJavascript("window.onAuthResult && window.onAuthResult($result)", null) }
            }
        }

        @JavascriptInterface fun saveConfig(raw: String): String {
            return try {
                VlessConfigParser.convert(raw.trim())
                configPrefs.edit().putString("config_text", raw.trim()).apply()
                "OK"
            } catch (e: Exception) { e.message ?: "کانفیگ VLESS معتبر نیست." }
        }

        @JavascriptInterface fun getSavedConfig(): String = configPrefs.getString("config_text", "") ?: ""

        @JavascriptInterface fun selectConfig(raw: String): String {
            return try {
                VlessConfigParser.convert(raw.trim())
                configPrefs.edit().putString("config_text", raw.trim()).apply()
                "OK"
            } catch (e: Exception) { e.message ?: "کانفیگ VLESS معتبر نیست." }
        }

        @JavascriptInterface fun toggleVPN() {
            runOnUiThread {
                if (NexoraVpnService.currentStatus == "running" || NexoraVpnService.currentStatus == "connecting") {
                    startService(Intent(this@MainActivity, NexoraVpnService::class.java).setAction(NexoraVpnService.ACTION_STOP))
                    return@runOnUiThread
                }
                val raw = configPrefs.getString("config_text", "") ?: ""
                if (raw.isBlank()) { sendVpnStatus("disconnected", "ابتدا یک کانفیگ VLESS ذخیره کن.", 0); return@runOnUiThread }
                try {
                    pendingVpnJson = VlessConfigParser.convert(raw)
                    val permission = VpnService.prepare(this@MainActivity)
                    if (permission == null) startVpnService(pendingVpnJson) else vpnPermission.launch(permission)
                } catch (e: Exception) { sendVpnStatus("error", e.message ?: "کانفیگ نامعتبر است.", 0) }
            }
        }

        private fun submitConfigRequest(kind: String, volume: Int, days: Int, deviceCount: Int, note: String) {
            thread {
                val response = try {
                    val token = prefs.getString("token", "") ?: ""
                    val serverId = if (kind == "premium_canada") "ca-premium-request" else {
                        val serversResponse = api("/api/servers")
                        val servers = serversResponse.optJSONArray("servers") ?: JSONArray()
                        if (servers.length() > 0) servers.getJSONObject(0).optString("id") else ""
                    }
                    if (serverId.isBlank()) JSONObject().put("success", false).put("message", "در حال حاضر سروری برای ثبت درخواست موجود نیست.")
                    else {
                        val body = JSONObject().apply {
                            put("server_id", serverId); put("mode", kind)
                            put("volume", "$volume GB"); put("expiry", "$days days")
                            put("device_count", deviceCount.coerceIn(1, 10)); put("note", note)
                        }
                        api("/api/config-request", "POST", body, token)
                    }
                } catch (e: Exception) { JSONObject().put("success", false).put("message", "ارتباط با سرور برقرار نشد: ${e.message}") }
                runOnUiThread { web.evaluateJavascript("window.onRequestResult && window.onRequestResult($response)", null) }
            }
        }

        @JavascriptInterface fun requestConfig(kind: String, volume: Int, days: Int, note: String) {
            submitConfigRequest(kind, volume, days, 1, note)
        }

        @JavascriptInterface fun requestConfigAdvanced(kind: String, volume: Int, days: Int, deviceCount: Int, note: String) {
            submitConfigRequest(kind, volume, days, deviceCount, note)
        }

        @JavascriptInterface fun logout() {
            thread {
                try { api("/api/logout", "POST", token = prefs.getString("token", "")) } catch (_: Exception) {}
                prefs.edit().remove("token").apply()
                runOnUiThread {
                    web.evaluateJavascript("document.body.classList.add('auth-required');document.getElementById('authScreen').classList.add('show');document.getElementById('authSubmit').style.display='';document.getElementById('authError').textContent='';", null)
                }
            }
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(vpnReceiver) } catch (_: Exception) {}
        if (::web.isInitialized) { web.removeJavascriptInterface("Nexora"); web.destroy() }
        super.onDestroy()
    }

    companion object { private const val API = "https://nexora-api.parsakarimi92j.workers.dev" }
}
