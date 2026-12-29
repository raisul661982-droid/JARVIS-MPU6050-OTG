package com.jarvis.mpu6050test

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.ProbeTable
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class MainActivity : Activity() {
    companion object {
        private const val ACTION_USB_PERMISSION = "com.jarvis.mpu6050test.USB_PERMISSION"
        private const val BAUD_RATE = 115200
    }
    private lateinit var usbManager: UsbManager
    private lateinit var usbStatus: TextView
    private lateinit var permissionStatus: TextView
    private lateinit var serialStatus: TextView
    private lateinit var espStatus: TextView
    private lateinit var sensorStatus: TextView
    private lateinit var web: WebView
    private lateinit var testButton: Button
    private lateinit var stopButton: Button
    @Volatile private var port: UsbSerialPort? = null
    @Volatile private var connected = false
    private val reading = AtomicBoolean(false)
    private val opening = AtomicBoolean(false)
    @Volatile private var espReady = false
    @Volatile private var sensorSeen = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = if (Build.VERSION.SDK_INT >= 33)
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                        setPermission("GRANTED")
                        openDevice(device)
                    } else {
                        setPermission("DENIED")
                        setSerial("CLOSED")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    setUsb("DETECTED")
                    checkUsb() // Automatically request permission and reconnect after OTG attach.
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    stopReading()
                    closePort()
                    setUsb("NOT DETECTED")
                    setPermission("—")
                    setSerial("CLOSED")
                    setEsp("NOT CONFIRMED")
                    setSensor("NOT TESTED")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        // Android 15 enforces edge-to-edge for apps targeting SDK 35.
        // Apply the real system-bar insets to the root instead of guessing pixel heights.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = 0xFF071426.toInt()
        window.navigationBarColor = 0xFF000000.toInt()

        fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
        val sidePadding = dp(5)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sidePadding, 0, sidePadding, 0)
            setBackgroundColor(0xFF071426.toInt())
        }
        usbStatus = TextView(this).apply {
            text = "USB DEVICE: CHECKING"
            textSize = 11f
            setTextColor(0xFF38D9FF.toInt())
            setPadding(5, 2, 5, 3)
        }
        fun statusView() = TextView(this).apply {
            textSize = 11f
            setTextColor(0xFFEAF8FF.toInt())
            setPadding(5, 1, 5, 1)
        }
        permissionStatus = statusView()
        serialStatus = statusView()
        espStatus = statusView()
        sensorStatus = statusView()
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun smallButton(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            minHeight = dp(52)
            minimumHeight = dp(52)
            setPadding(dp(3), dp(5), dp(3), dp(5))
            setOnClickListener { action() }
        }
        val checkButton = smallButton("USB CHECK") { checkUsb() }
        testButton = smallButton("TEST MPU6050") { startReading() }.apply {
            isEnabled = false
        }
        stopButton = smallButton("STOP TEST") {
            stopReading()
            setSensor(if (sensorSeen) "DATA RECEIVED (STOPPED)" else "STOPPED • NO DATA")
        }.apply {
            isEnabled = false
        }
        fun buttonParams() = LinearLayout.LayoutParams(0, dp(56), 1f).apply {
            setMargins(dp(3), dp(2), dp(3), dp(2))
        }
        buttons.addView(checkButton, buttonParams())
        buttons.addView(testButton, buttonParams())
        buttons.addView(stopButton, buttonParams())

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            webViewClient = WebViewClient()
            loadUrl("file:///android_asset/index.html")
        }
        root.addView(usbStatus, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(permissionStatus, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(serialStatus, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(espStatus, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(sensorStatus, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(buttons, LinearLayout.LayoutParams(-1, dp(60)))
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        // Attach the insets listener only after the root is attached to the window.
        // Requesting insets before setContentView can leave the root with zero top inset.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                sidePadding + bars.left,
                bars.top + sidePadding,
                sidePadding + bars.right,
                bars.bottom + sidePadding
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(usbReceiver, filter)
        }
        checkUsb()
    }

    private fun prober(): UsbSerialProber {
        val table = ProbeTable().apply {
            addProduct(0x303A, 0x1001, CdcAcmSerialDriver::class.java)
            addProduct(0x303A, 0x0002, CdcAcmSerialDriver::class.java)
        }
        return UsbSerialProber(table)
    }

    private fun checkUsb() {
        val devices = usbManager.deviceList.values.toList()
        if (devices.isEmpty()) {
            setUsb("NOT DETECTED")
            setPermission("—")
            setSerial("CLOSED")
            setEsp("NOT CONFIRMED")
            setSensor("NOT TESTED")
            return
        }
        setUsb("DETECTED • " + devices.size + " device(s)")
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager) + prober().findAllDrivers(usbManager)
        val driver = drivers.distinctBy { it.device.deviceId }.firstOrNull()
        if (driver == null) {
            val ids = devices.joinToString { "VID:%04X PID:%04X".format(it.vendorId, it.productId) }
            setSerial("UNSUPPORTED • " + ids)
            setPermission("NOT REQUESTED")
            setEsp("NOT CONFIRMED")
            return
        }
        val device = driver.device
        if (usbManager.hasPermission(device)) {
            setPermission("GRANTED")
            openDevice(device)
        } else {
            setPermission("REQUESTING • TAP ALLOW")
            val pendingIntent = PendingIntent.getBroadcast(
                this, 0, Intent(ACTION_USB_PERMISSION).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            )
            usbManager.requestPermission(device, pendingIntent)
        }
    }

    // Open USB serial away from the UI thread so a slow or failing USB
    // device cannot freeze or terminate the screen.
    private fun openDevice(device: UsbDevice) {
        if (!opening.compareAndSet(false, true)) return
        setSerial("OPENING USB SERIAL…")
        thread(name = "JARVIS-USB-Open") {
            var openedPort: UsbSerialPort? = null
            try {
                if (!usbManager.hasPermission(device)) {
                    throw SecurityException("USB permission is no longer granted")
                }

                val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager) +
                    prober().findAllDrivers(usbManager)
                val driver = drivers.firstOrNull { it.device.deviceId == device.deviceId }
                    ?: throw IllegalStateException("Serial driver not found")

                val connection = usbManager.openDevice(device)
                    ?: throw IllegalStateException("USB open failed")

                try {
                    val serial = driver.ports.firstOrNull()
                        ?: throw IllegalStateException("No serial port")
                    openedPort = serial
                    serial.open(connection)
                    serial.setParameters(
                        BAUD_RATE, 8,
                        UsbSerialPort.STOPBITS_1,
                        UsbSerialPort.PARITY_NONE
                    )

                    port = serial
                    connected = true
                    espReady = false
                    sensorSeen = false
                    setSerial("OPEN • 115200 BAUD")
                    setEsp("WAITING FOR ESP32 MESSAGE")
                    setSensor("NOT TESTED • PRESS TEST")
                } catch (t: Throwable) {
                    try { openedPort?.close() } catch (_: Throwable) {}
                    try { connection.close() } catch (_: Throwable) {}
                    throw t
                }
            } catch (t: Throwable) {
                connected = false
                port = null
                val reason = t.message?.take(100) ?: t.javaClass.simpleName
                setSerial("ERROR • $reason")
                setEsp("NOT CONFIRMED")
                setSensor("NOT TESTED")
            } finally {
                opening.set(false)
                updateButtons()
            }
        }
    }

    private fun startReading() {
        val serial = port
        if (!connected || serial == null) {
            setSerial("CLOSED • RUN USB CHECK")
            return
        }
        if (!reading.compareAndSet(false, true)) return
        espReady = false
        sensorSeen = false
        setEsp("WAITING FOR READY MESSAGE")
        setSensor("WAITING FOR TILT DATA")
        updateButtons()
        thread(name = "JARVIS-MPU6050-Reader") {
            val buffer = ByteArray(256)
            val line = StringBuilder()
            while (reading.get()) {
                try {
                    val count = serial.read(buffer, 250)
                    for (i in 0 until count) {
                        val ch = (buffer[i].toInt() and 0xFF).toChar()
                        if (ch == '\n') {
                            parseLine(line.toString().trim())
                            line.setLength(0)
                        } else if (ch != '\r' && line.length < 160) line.append(ch)
                        else if (line.length >= 160) line.setLength(0)
                    }
                } catch (e: Exception) {
                    reading.set(false)
                    setSerial("READ ERROR • " + (e.message ?: "USB error"))
                    break
                }
            }
            updateButtons()
        }
    }

    private fun parseLine(value: String) {
        if (value == "JARVIS_MPU6050_READY") {
            espReady = true
            setEsp("READY • CONFIRMED")
            return
        }
        if (value.startsWith("ERROR")) {
            setSensor("ERROR • " + value)
            return
        }
        val parts = value.split(',')
        if (parts.size >= 3 && parts[0].trim() == "TILT") {
            val x = parts[1].trim().toFloatOrNull() ?: return
            val y = parts[2].trim().toFloatOrNull() ?: return
            // Keep compatibility with old X/Y firmware; new firmware can append Z.
            val z = if (parts.size >= 4) parts[3].trim().toFloatOrNull() ?: return else 0f
            sensorSeen = true
            if (!espReady) setEsp("SERIAL DATA RECEIVED")
            setSensor("LIVE • X/Y/Z DATA")
            runOnUiThread {
                web.evaluateJavascript("window.updateSensorData(" + x + "," + y + "," + z + ");", null)
            }
        }
    }

    private fun stopReading() {
        reading.set(false)
        updateButtons()
    }

    private fun closePort() {
        reading.set(false)
        try { port?.close() } catch (_: Exception) {}
        port = null
        connected = false
        updateButtons()
    }

    private fun setUsb(value: String) = setLine(usbStatus, "USB DEVICE", value)
    private fun setPermission(value: String) = setLine(permissionStatus, "USB PERMISSION", value)
    private fun setSerial(value: String) = setLine(serialStatus, "SERIAL", value)
    private fun setEsp(value: String) = setLine(espStatus, "ESP32", value)
    private fun setSensor(value: String) = setLine(sensorStatus, "MPU6050", value)

    private fun setLine(view: TextView, label: String, value: String) {
        runOnUiThread { view.text = label + ": " + value }
    }

    private fun updateButtons() {
        if (!::testButton.isInitialized) return
        runOnUiThread {
            testButton.isEnabled = connected && !reading.get()
            stopButton.isEnabled = connected && reading.get()
        }
    }

    override fun onDestroy() {
        closePort()
        try { unregisterReceiver(usbReceiver) } catch (_: Exception) {}
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }
}
