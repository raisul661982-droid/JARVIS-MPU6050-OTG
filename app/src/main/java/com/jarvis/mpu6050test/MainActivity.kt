package com.jarvis.mpu6050test

import android.app.Activity
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.webkit.JavascriptInterface
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.view.ViewGroup
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.driver.ProbeTable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class MainActivity : Activity() {
    companion object {
        private const val ACTION_USB_PERMISSION = "com.jarvis.mpu6050test.USB_PERMISSION"
        private const val BAUD_RATE = 115200
    }

    private lateinit var usbManager: UsbManager
    private lateinit var status: TextView
    private lateinit var connectButton: Button
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var web: WebView

    @Volatile private var port: UsbSerialPort? = null
    private val reading = AtomicBoolean(false)
    @Volatile private var connected = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                        openDevice(device)
                    } else {
                        setStatus("USB permission denied. Tap USB CONNECT and allow permission.")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    setStatus("USB device detected. Tap USB CONNECT.")
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    stopReading()
                    closePort()
                    setStatus("USB disconnected. Reconnect the OTG cable.")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 14, 14, 8)
            setBackgroundColor(0xFF071426.toInt())
        }
        status = TextView(this).apply {
            text = "USB not connected • Connect ESP32-C3 using an OTG data cable"
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(8, 10, 8, 10)
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        connectButton = Button(this).apply {
            text = "USB CONNECT"
            isAllCaps = false
            setOnClickListener { findUsbDevice() }
        }
        startButton = Button(this).apply {
            text = "START"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { startReading() }
        }
        stopButton = Button(this).apply {
            text = "STOP"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { stopReading(); setStatus("Stopped • USB remains connected") }
        }
        controls.addView(connectButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        controls.addView(startButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        controls.addView(stopButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            addJavascriptInterface(PhoneControls(), "JarvisPhone")
            webViewClient = WebViewClient()
            loadUrl("file:///android_asset/index.html")
        }

        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        root.addView(controls, LinearLayout.LayoutParams(-1, -2))
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(usbReceiver, filter)
        }
        updateButtons()
    }


    inner class PhoneControls {
        @JavascriptInterface
        fun setVolume(percent: Int) {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = (percent.coerceIn(0, 100) * max / 100.0).toInt()
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }

        @JavascriptInterface
        fun getVolumePercent(): Int {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            return audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
        }

        @JavascriptInterface
        fun getBatteryPercent(): Int {
            val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            return if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else -1
        }

        @JavascriptInterface
        fun getWifiState(): String {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return "OFF"
            val caps = cm.getNetworkCapabilities(network) ?: return "OFF"
            return if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) "ON" else "OFF"
        }
    }

    private fun findUsbDevice() {
        val devices = usbManager.deviceList.values.toList()
        if (devices.isEmpty()) {
            setStatus("No USB device detected. Connect ESP32-C3 with a DATA-capable OTG cable.")
            return
        }

        // Try Android's standard USB-serial drivers first, then Espressif native USB CDC.
        val defaultDrivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        val table = ProbeTable().apply {
            addProduct(0x303A, 0x1001, CdcAcmSerialDriver::class.java)
            addProduct(0x303A, 0x0002, CdcAcmSerialDriver::class.java)
        }
        val customDrivers = UsbSerialProber(table).findAllDrivers(usbManager)
        val driver = (defaultDrivers + customDrivers).distinctBy { it.device.deviceId }.firstOrNull()

        if (driver == null) {
            val ids = devices.joinToString { "VID:%04X PID:%04X".format(it.vendorId, it.productId) }
            setStatus("USB device found, but no supported serial interface. $ids")
            return
        }
        val device = driver.device
        if (!usbManager.hasPermission(device)) {
            val permissionIntent = PendingIntent.getBroadcast(
                this, 0, Intent(ACTION_USB_PERMISSION).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            usbManager.requestPermission(device, permissionIntent)
            setStatus("Requesting USB permission… Please tap Allow.")
        } else {
            openDevice(device)
        }
    }

    private fun openDevice(device: UsbDevice) {
        try {
            val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager) +
                UsbSerialProber(ProbeTable().apply {
                    addProduct(0x303A, 0x1001, CdcAcmSerialDriver::class.java)
                    addProduct(0x303A, 0x0002, CdcAcmSerialDriver::class.java)
                }).findAllDrivers(usbManager)
            val driver = drivers.firstOrNull { it.device.deviceId == device.deviceId }
                ?: throw IllegalStateException("USB serial driver not found")
            val connection = usbManager.openDevice(device)
                ?: throw IllegalStateException("Android could not open USB device")
            val serialPort = driver.ports.firstOrNull()
                ?: throw IllegalStateException("USB serial port not available")
            serialPort.open(connection)
            serialPort.setParameters(BAUD_RATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            port = serialPort
            connected = true
            runOnUiThread {
                status.text = "USB CONNECTED • 115200 baud • Press START to read MPU6050"
                updateButtons()
            }
        } catch (e: Exception) {
            connected = false
            setStatus("USB connection error: ${e.message ?: "unknown error"}")
            updateButtons()
        }
    }

    private fun startReading() {
        val serialPort = port
        if (!connected || serialPort == null) {
            setStatus("Connect USB first, then press START.")
            return
        }
        if (!reading.compareAndSet(false, true)) return
        updateButtons()
        setStatus("STARTED • Waiting for MPU6050 data…")
        thread(name = "JARVIS-USB-Reader") {
            val buffer = ByteArray(256)
            val line = StringBuilder()
            while (reading.get()) {
                try {
                    val count = serialPort.read(buffer, 200)
                    for (i in 0 until count) {
                        val ch = (buffer[i].toInt() and 0xFF).toChar()
                        if (ch == '\n') {
                            parseLine(line.toString().trim())
                            line.setLength(0)
                        } else if (ch != '\r' && line.length < 160) {
                            line.append(ch)
                        } else if (line.length >= 160) {
                            line.setLength(0)
                        }
                    }
                } catch (e: Exception) {
                    reading.set(false)
                    runOnUiThread {
                        setStatus("USB read error: ${e.message ?: "reconnect USB"}")
                        updateButtons()
                    }
                    break
                }
            }
            runOnUiThread { updateButtons() }
        }
    }

    private fun parseLine(value: String) {
        if (value == "JARVIS_MPU6050_READY") {
            setStatus("ESP32-C3 READY • MPU6050 stream active")
            return
        }
        if (value.startsWith("ERROR")) {
            setStatus("Sensor: $value")
            return
        }
        val parts = value.split(',')
        if (parts.size >= 3 && parts[0].trim() == "TILT") {
            val x = parts[1].trim().toFloatOrNull() ?: return
            val y = parts[2].trim().toFloatOrNull() ?: return
            runOnUiThread {
                web.evaluateJavascript("window.setRobotTilt($x,$y);", null)
                status.text = "LIVE MPU6050 • X: %.1f° • Y: %.1f°".format(x, y)
            }
        }
    }

    private fun stopReading() {
        reading.set(false)
        updateButtons()
    }

    private fun closePort() {
        stopReading()
        try { port?.close() } catch (_: Exception) {}
        port = null
        connected = false
        updateButtons()
    }

    private fun setStatus(message: String) {
        runOnUiThread { status.text = message }
    }

    private fun updateButtons() {
        if (!::startButton.isInitialized) return
        startButton.isEnabled = connected && !reading.get()
        stopButton.isEnabled = connected && reading.get()
        connectButton.isEnabled = !connected
    }

    override fun onDestroy() {
        closePort()
        try { unregisterReceiver(usbReceiver) } catch (_: Exception) {}
        web.destroy()
        super.onDestroy()
    }
}
