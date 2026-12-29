
package com.jarvis.mpu6050test

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.os.Build
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.app.Activity
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.driver.ProbeTable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class MainActivity : Activity() {

    companion object {
        const val ACTION_USB_PERMISSION =
            "com.jarvis.mpu6050test.USB_PERMISSION"
    }

    private lateinit var usbManager: UsbManager
    private lateinit var status: TextView
    private lateinit var web: WebView

    private var port: UsbSerialPort? = null
    private val reading = AtomicBoolean(false)

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {

            if (intent.action == ACTION_USB_PERMISSION) {

                val device =
                    intent.getParcelableExtra<UsbDevice>(
                        UsbManager.EXTRA_DEVICE
                    )

                if (
                    intent.getBooleanExtra(
                        UsbManager.EXTRA_PERMISSION_GRANTED,
                        false
                    ) && device != null
                ) {
                    openDevice(device)
                } else {
                    setStatus("USB permission denied")
                }

            } else if (
                intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED
            ) {
                setStatus("USB device connected — tap CONNECT")

            } else if (
                intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED
            ) {
                stopSerial()
                setStatus("USB disconnected")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        usbManager =
            getSystemService(Context.USB_SERVICE) as UsbManager

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 12)
            setBackgroundColor(0xFF071426.toInt())
        }

        status = TextView(this).apply {
            text = "Connect ESP32-C3 with USB OTG"
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(4, 8, 4, 12)
        }

        val connect = Button(this).apply {
            text = "CONNECT MPU6050"
            setOnClickListener {
                findUsbDevice()
            }
        }

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            loadUrl("file:///android_asset/index.html")
        }

        layout.addView(
            status,
            LinearLayout.LayoutParams(-1, -2)
        )

        layout.addView(
            connect,
            LinearLayout.LayoutParams(-1, -2)
        )

        layout.addView(
            web,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        setContentView(layout)

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(usbReceiver, filter)
        }
    }

    private fun findUsbDevice() {

        val table = ProbeTable()

        table.addProduct(
            0x303A,
            0x1001,
            CdcAcmSerialDriver::class.java
        )

        val prober = UsbSerialProber(table)
        val drivers = prober.findAllDrivers(usbManager)

        if (drivers.isEmpty()) {
            setStatus(
                "No supported USB serial device found. Check OTG cable and ESP32."
            )
            return
        }

        val driver = drivers.first()
        val device = driver.device

        if (!usbManager.hasPermission(device)) {

            val pi = PendingIntent.getBroadcast(
                this,
                0,
                Intent(ACTION_USB_PERMISSION),
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_MUTABLE
            )

            usbManager.requestPermission(device, pi)

        } else {
            openDevice(device)
        }
    }

    private fun openDevice(device: UsbDevice) {

        try {

            val table = ProbeTable().apply {
                addProduct(
                    0x303A,
                    0x1001,
                    CdcAcmSerialDriver::class.java
                )
            }

            val driver =
                UsbSerialProber(table)
                    .findAllDrivers(usbManager)
                    .firstOrNull {
                        it.device.deviceId == device.deviceId
                    }
                    ?: UsbSerialProber.getDefaultProber()
                        .findAllDrivers(usbManager)
                        .firstOrNull {
                            it.device.deviceId == device.deviceId
                        }
                    ?: throw IllegalStateException(
                        "USB serial driver not found"
                    )

            val connection = usbManager.openDevice(device)
                ?: throw IllegalStateException(
                    "Could not open USB device"
                )

            val serialPort = driver.ports.first()

            serialPort.open(connection)

            serialPort.setParameters(
                115200,
                8,
                UsbSerialPort.STOPBITS_1,
                UsbSerialPort.PARITY_NONE
            )

            port = serialPort
            reading.set(true)

            setStatus(
                "Connected • 115200 baud • Move MPU6050"
            )

            startReadLoop(serialPort)

        } catch (e: Exception) {
            setStatus("USB error: ${e.message}")
        }
    }

    private fun startReadLoop(serialPort: UsbSerialPort) {

        thread(name = "JARVIS-USB-Reader") {

            val buffer = ByteArray(256)
            val line = StringBuilder()

            while (reading.get()) {

                try {

                    val count = serialPort.read(buffer, 100)

                    for (i in 0 until count) {

                        val ch = buffer[i].toInt().toChar()

                        if (ch == '\n') {

                            parseLine(line.toString().trim())
                            line.setLength(0)

                        } else if (
                            ch != '\r' && line.length < 160
                        ) {
                            line.append(ch)
                        }
                    }

                } catch (_: Exception) {

                    reading.set(false)

                    runOnUiThread {
                        setStatus("USB read stopped — reconnect")
                    }
                }
            }
        }
    }

    private fun parseLine(value: String) {

        val p = value.split(',')

        if (p.size >= 3 && p[0].trim() == "TILT") {

            val x = p[1].trim().toFloatOrNull() ?: return
            val y = p[2].trim().toFloatOrNull() ?: return

            runOnUiThread {

                web.evaluateJavascript(
                    "window.setRobotTilt(${x},${y});",
                    null
                )

                status.text =
                    "LIVE  •  X: %.1f°   Y: %.1f°".format(x, y)
            }
        }
    }

    private fun setStatus(message: String) {
        runOnUiThread {
            status.text = message
        }
    }

    private fun stopSerial() {

        reading.set(false)

        try {
            port?.close()
        } catch (_: Exception) {
        }

        port = null
    }

    override fun onDestroy() {

        stopSerial()

        try {
            unregisterReceiver(usbReceiver)
        } catch (_: Exception) {
        }

        web.destroy()

        super.onDestroy()
    }
}
