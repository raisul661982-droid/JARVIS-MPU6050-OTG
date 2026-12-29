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
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> setUsb("DETECTED")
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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 14, 14, 8)
            setBackgroundColor(0xFF071426.toInt())
        }
        val title = TextView(this).apply {
            text = "JARVIS • USB / MPU6050 MODULE TEST"
            textSize = 18f
            setTextColor(0xFF38D9FF.toInt())
            setPadding(4, 10, 4, 14)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(10, 10, 10, 10)
            setBackgroundColor(0xFF10283D.toInt())
        }
        fun line(label: String) = TextView(this).apply {
            text = label + ": NOT CHECKED"
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(4, 7, 4, 7)
        }
        usbStatus = line("USB DEVICE")
        permissionStatus = line("USB PERMISSION")
        serialStatus = line("SERIAL PORT")
        espStatus = line("ESP32-C3")
        sensorStatus = line("MPU6050 DATA")
        listOf(usbStatus, permissionStatus, serialStatus, espStatus, sensorStatus).forEach { panel.addView(it) }

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val checkButton = Button(this).apply {
            text = "USB CHECK"
            isAllCaps = false
            setOnClickListener { checkUsb() }
        }
        testButton = Button(this).apply {
            text = "TEST MPU6050"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { startReading() }
        }
        stopButton = Button(this).apply {
            text = "STOP TEST"
            isAllCaps = false
            isEnabled = false
            setOnClickListener {
                stopReading()
                setSensor(if (sensorSeen) "DATA RECEIVED (STOPPED)" else "STOPPED • NO DATA")
            }
        }
        buttons.addView(checkButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(testButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(stopButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            webViewClient = WebViewClient()
            loadUrl("file:///android_asset/index.html")
        }
        root.addView(title)
        root.addView(panel)
        root.addView(buttons)
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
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
            sensorSeen = true
            if (!espReady) setEsp("SERIAL DATA RECEIVED")
            setSensor("RECEIVING LIVE DATA")
            runOnUiThread { web.evaluateJavascript("window.updateSensorData(" + x + "," + y + ");", null) }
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
    private fun setSerial(value: String) = setLine(serialStatus, "SERIAL PORT", value)
    private fun setEsp(value: String) = setLine(espStatus, "ESP32-C3", value)
    private fun setSensor(value: String) = setLine(sensorStatus, "MPU6050 DATA", value)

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
