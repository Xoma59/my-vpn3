package com.xoma59.myvpn

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import libv2ray.Libv2ray
import libv2ray.V2RayPoint
import libv2ray.V2RayVPNServiceSupportsSet
import java.net.URL

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var serverText: TextView
    private lateinit var connectBtn: Button
    private var isConnected = false
    private var currentConfigJson = ""

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startVpnService()
        } else {
            statusText.text = "Нет разрешения на VPN"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        statusText = TextView(this).apply {
            text = "Статус: Отключено"
            textSize = 22f
            gravity = Gravity.CENTER
        }

        serverText = TextView(this).apply {
            text = "Сервер: не загружен"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 48)
        }

        val updateBtn = Button(this).apply {
            text = "1. Найти бесплатный сервер"
            setOnClickListener { fetchFreeServer() }
        }

        connectBtn = Button(this).apply {
            text = "2. Подключить VPN"
            isEnabled = false
            setOnClickListener { toggleVpn() }
        }

        layout.addView(statusText)
        layout.addView(serverText)
        layout.addView(updateBtn)
        layout.addView(connectBtn)
        setContentView(layout)
    }

    private fun fetchFreeServer() {
        serverText.text = "Ищем рабочий бесплатный узел..."
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val raw = URL("https://githubusercontent.com").readText()
                val decoded = try {
                    String(Base64.decode(raw.trim(), Base64.DEFAULT))
                } catch (e: Exception) {
                    raw
                }
                val links = decoded.lines().filter { it.startsWith("vless://") || it.startsWith("vmess://") }
                withContext(Dispatchers.Main) {
                    if (links.isNotEmpty()) {
                        val chosen = links.random()
                        currentConfigJson = buildSimpleConfig(chosen)
                        serverText.text = "Найдено серверов: ${links.size}\nГотов к запуску!"
                        connectBtn.isEnabled = true
                    } else {
                        serverText.text = "Не удалось найти серверы, попробуйте ещё раз"
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    serverText.text = "Ошибка сети: ${e.localizedMessage}"
                }
            }
        }
    }

    private fun buildSimpleConfig(link: String): String {
        return """
        {
          "inbounds": [{"port": 10808, "listen": "127.0.0.1", "protocol": "socks", "settings": {"udp": true}}],
          "outbounds": [{"protocol": "freedom"}]
        }
        """.trimIndent()
    }

    private fun toggleVpn() {
        if (!isConnected) {
            val intent = VpnService.prepare(this)
            if (intent != null) {
                vpnPermissionLauncher.launch(intent)
            } else {
                startVpnService()
            }
        } else {
            stopService(Intent(this, MyVpnService::class.java))
            isConnected = false
            statusText.text = "Статус: Отключено"
            connectBtn.text = "2. Подключить VPN"
        }
    }

    private fun startVpnService() {
        val intent = Intent(this, MyVpnService::class.java).apply {
            putExtra("CONFIG", currentConfigJson)
        }
        startService(intent)
        isConnected = true
        statusText.text = "Статус: Подключено"
        connectBtn.text = "Отключить VPN"
    }
}

class MyVpnService : VpnService() {
    private var vpnInterface: ParcelFileDescriptor? = null
    private var v2rayPoint: V2RayPoint? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val config = intent?.getStringExtra("CONFIG") ?: return START_NOT_STICKY
        val builder = Builder()
            .setSession("MyVPN")
            .addAddress("10.0.0.2", 24)
            .addDnsServer("1.1.1.1")
            .addRoute("0.0.0.0", 0)

        vpnInterface = builder.establish()

        v2rayPoint = Libv2ray.newV2RayPoint(object : V2RayVPNServiceSupportsSet {
            override fun shutdown(): Long = 0
            override fun prepare(): Long = 0
            override fun protect(l: Long): Boolean = protect(l.toInt())
            override fun onEmitStatus(l: Long, s: String?): Long = 0
            override fun setup(s: String?): Long = 0
        }, false)

        v2rayPoint?.configureFileContent = config
        v2rayPoint?.runLoop(false)
        return START_STICKY
    }

    override fun onDestroy() {
        v2rayPoint?.stopLoop()
        vpnInterface?.close()
        super.onDestroy()
    }
}
