package com.example.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.domain.model.ArduinoConnectionType
import com.example.domain.model.ArduinoStatus
import com.example.domain.model.HardwareDeviceItem
import com.example.domain.model.SerialLogEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.UUID

/**
 * Plug-and-play Arduino Hardware Link supporting:
 * 1. USB OTG Serial (9600 baud, 8N1, \n line-delimited) via Android UsbManager (CDC-ACM / CH340 / FTDI / CP210x)
 * 2. Bluetooth Classic SPP (HC-05 / HC-06)
 * 3. Bluetooth Low Energy UART (HM-10 FFE0/FFE1 & Nordic UART 6E400001)
 *
 * Outbound commands: NORMAL\n, CAMERA_OFF\n, WARNING\n, ALARM\n
 * Inbound command:   RESET\n (from Arduino Pin 2 physical RESET_BUTTON)
 */
class ArduinoLinkManager(
    private val context: Context,
    private val onResetReceived: () -> Unit,
    private val onConnectedPersisted: (ArduinoConnectionType, String, String) -> Unit
) {
    companion object {
        private const val ACTION_USB_PERMISSION = "com.aistudio.wakemate.USB_PERMISSION"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private val HM10_SERVICE_UUID: UUID = UUID.fromString("0000FFE0-0000-1000-8000-00805F9B34FB")
        private val HM10_CHAR_UUID: UUID = UUID.fromString("0000FFE1-0000-1000-8000-00805F9B34FB")
        private val NUS_SERVICE_UUID: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
        private val NUS_TX_CHAR_UUID: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
        private val NUS_RX_CHAR_UUID: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
        private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val usbManager: UsbManager? = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val bluetoothAdapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val _status = MutableStateFlow(ArduinoStatus())
    val status: StateFlow<ArduinoStatus> = _status.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<HardwareDeviceItem>>(emptyList())
    val discoveredDevices: StateFlow<List<HardwareDeviceItem>> = _discoveredDevices.asStateFlow()

    private val _serialLogs = MutableStateFlow<List<SerialLogEntry>>(emptyList())
    val serialLogs: StateFlow<List<SerialLogEntry>> = _serialLogs.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    // USB OTG active resources
    private var usbConnection: UsbDeviceConnection? = null
    private var usbInterface: UsbInterface? = null
    private var usbOutEndpoint: UsbEndpoint? = null
    private var usbInEndpoint: UsbEndpoint? = null
    private var usbReaderJob: Job? = null
    private var pendingUsbDevice: UsbDevice? = null

    // Bluetooth Classic active resources
    private var btSocket: BluetoothSocket? = null
    private var btOutputStream: OutputStream? = null
    private var btReaderJob: Job? = null

    // BLE active resources
    private var bleGatt: BluetoothGatt? = null
    private var bleWriteCharacteristic: BluetoothGattCharacteristic? = null
    private var bleScanCallback: ScanCallback? = null
    private val bleLineBuffer = StringBuilder()

    private var receiverRegistered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    } ?: pendingUsbDevice

                    if (granted && device != null) {
                        openUsbSerialConnection(device)
                    } else {
                        appendLog("SYS", "USB permission denied")
                        _status.value = _status.value.copy(
                            isConnecting = false,
                            statusDetail = "USB permission denied"
                        )
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    refreshAvailableDevices()
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    if (device != null && !_status.value.isConnected) {
                        connectUsbDevice(device)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (_status.value.type == ArduinoConnectionType.USB_OTG) {
                        disconnect("USB device detached")
                    }
                    refreshAvailableDevices()
                }
            }
        }
    }

    init {
        registerUsbReceiver()
    }

    private fun registerUsbReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            context,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    fun hasBluetoothPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /**
     * Attempts auto-connect during splash or on resume:
     * 1. Checks attached USB OTG serial devices first.
     * 2. Falls back to last saved Bluetooth Classic / BLE MAC address if permissions granted.
     */
    fun autoConnectLastDevice(
        lastType: ArduinoConnectionType,
        lastAddress: String,
        lastName: String
    ): Boolean {
        refreshAvailableDevices()
        val usbList = usbManager?.deviceList?.values.orEmpty()
        if (usbList.isNotEmpty()) {
            connectUsbDevice(usbList.first())
            return true
        }
        if (lastAddress.isNotBlank() && hasBluetoothPermissions() && bluetoothAdapter?.isEnabled == true) {
            when (lastType) {
                ArduinoConnectionType.BLUETOOTH_CLASSIC -> {
                    connectBluetoothClassic(lastAddress, lastName.ifBlank { "HC-05 Arduino" })
                    return true
                }
                ArduinoConnectionType.BLE -> {
                    connectBle(lastAddress, lastName.ifBlank { "BLE Arduino" })
                    return true
                }
                else -> Unit
            }
        }
        return false
    }

    @SuppressLint("MissingPermission")
    fun refreshAvailableDevices() {
        val items = mutableListOf<HardwareDeviceItem>()

        // 1. USB OTG devices
        usbManager?.deviceList?.values?.forEach { dev ->
            val label = dev.productName ?: "Arduino USB Serial"
            items.add(
                HardwareDeviceItem(
                    id = dev.deviceName,
                    name = label,
                    subtitle = "USB OTG · VID:${dev.vendorId} PID:${dev.productId} · 9600 8N1",
                    type = ArduinoConnectionType.USB_OTG
                )
            )
        }

        // 2. Paired Bluetooth Classic devices (e.g., HC-05 / HC-06)
        if (hasBluetoothPermissions() && bluetoothAdapter?.isEnabled == true) {
            runCatching {
                bluetoothAdapter?.bondedDevices.orEmpty().forEach { btDev ->
                    val btName = btDev.name ?: "Bluetooth Serial"
                    val isBleOnly = btDev.type == BluetoothDevice.DEVICE_TYPE_LE
                    items.add(
                        HardwareDeviceItem(
                            id = btDev.address,
                            name = btName,
                            subtitle = if (isBleOnly) "Paired BLE · ${btDev.address}" else "Paired Classic (HC-05/SPP) · ${btDev.address}",
                            type = if (isBleOnly) ArduinoConnectionType.BLE else ArduinoConnectionType.BLUETOOTH_CLASSIC
                        )
                    )
                }
            }
        }

        _discoveredDevices.value = items.distinctBy { "${it.type}_${it.id}" }
    }

    @SuppressLint("MissingPermission")
    fun startBleScan() {
        refreshAvailableDevices()
        if (!hasBluetoothPermissions() || bluetoothAdapter?.isEnabled != true) {
            appendLog("SYS", "Bluetooth unavailable or permission missing")
            return
        }
        val scanner = bluetoothAdapter.bluetoothLeScanner ?: return
        stopBleScan()
        _isScanning.value = true
        appendLog("SYS", "Scanning BLE UART / HM-10 peripherals...")

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val name = device.name ?: result.scanRecord?.deviceName ?: return
                val item = HardwareDeviceItem(
                    id = device.address,
                    name = name,
                    subtitle = "BLE Peripheral · RSSI ${result.rssi} dBm · ${device.address}",
                    type = ArduinoConnectionType.BLE
                )
                val current = _discoveredDevices.value
                if (current.none { it.id == item.id && it.type == ArduinoConnectionType.BLE }) {
                    _discoveredDevices.value = current + item
                }
            }
        }
        bleScanCallback = callback
        runCatching { scanner.startScan(callback) }
        scope.launch {
            delay(8000L)
            stopBleScan()
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBleScan() {
        val cb = bleScanCallback ?: return
        bleScanCallback = null
        _isScanning.value = false
        if (hasBluetoothPermissions()) {
            runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb) }
        }
    }

    fun connect(device: HardwareDeviceItem) {
        when (device.type) {
            ArduinoConnectionType.USB_OTG -> {
                val usbDev = usbManager?.deviceList?.values?.firstOrNull { it.deviceName == device.id }
                if (usbDev != null) connectUsbDevice(usbDev)
            }
            ArduinoConnectionType.BLUETOOTH_CLASSIC -> connectBluetoothClassic(device.id, device.name)
            ArduinoConnectionType.BLE -> connectBle(device.id, device.name)
            ArduinoConnectionType.DISCONNECTED -> disconnect("Disconnected by user")
        }
    }

    private fun connectUsbDevice(device: UsbDevice) {
        val manager = usbManager ?: return
        disconnect("Switching to USB OTG")
        _status.value = ArduinoStatus(
            type = ArduinoConnectionType.DISCONNECTED,
            deviceName = device.productName ?: "Arduino USB",
            isConnecting = true,
            statusDetail = "Requesting USB OTG access..."
        )
        if (manager.hasPermission(device)) {
            openUsbSerialConnection(device)
        } else {
            pendingUsbDevice = device
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            val pi = PendingIntent.getBroadcast(context, 0, Intent(ACTION_USB_PERMISSION), flags)
            manager.requestPermission(device, pi)
        }
    }

    private fun openUsbSerialConnection(device: UsbDevice) {
        scope.launch {
            val manager = usbManager ?: return@launch
            val conn = manager.openDevice(device)
            if (conn == null) {
                appendLog("SYS", "Failed to open USB device")
                _status.value = ArduinoStatus(statusDetail = "Could not open USB port")
                return@launch
            }

            var targetInterface: UsbInterface? = null
            var inEp: UsbEndpoint? = null
            var outEp: UsbEndpoint? = null

            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                var candidateIn: UsbEndpoint? = null
                var candidateOut: UsbEndpoint? = null
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_IN) candidateIn = ep
                        if (ep.direction == UsbConstants.USB_DIR_OUT) candidateOut = ep
                    }
                }
                if (candidateIn != null && candidateOut != null) {
                    targetInterface = intf
                    inEp = candidateIn
                    outEp = candidateOut
                    break
                }
            }

            if (targetInterface == null || inEp == null || outEp == null) {
                conn.close()
                appendLog("SYS", "No bulk serial endpoints found on USB device")
                _status.value = ArduinoStatus(statusDetail = "Incompatible USB interface")
                return@launch
            }

            conn.claimInterface(targetInterface, true)
            // Configure CDC-ACM 9600 baud, 8N1 (little-endian 9600 = 0x00002580)
            val lineCoding = byteArrayOf(
                0x80.toByte(), 0x25, 0x00, 0x00, // 9600 baud
                0x00, // 1 stop bit
                0x00, // no parity
                0x08  // 8 data bits
            )
            // SET_LINE_CODING (0x20) + SET_CONTROL_LINE_STATE DTR/RTS (0x22)
            conn.controlTransfer(0x21, 0x20, 0, 0, lineCoding, lineCoding.size, 500)
            conn.controlTransfer(0x21, 0x22, 0x03, 0, null, 0, 500)

            usbConnection = conn
            usbInterface = targetInterface
            usbInEndpoint = inEp
            usbOutEndpoint = outEp

            val name = device.productName ?: "Arduino USB"
            _status.value = ArduinoStatus(
                type = ArduinoConnectionType.USB_OTG,
                deviceName = name,
                deviceAddress = device.deviceName,
                isConnecting = false,
                statusDetail = "USB OTG · 9600 8N1 active"
            )
            onConnectedPersisted(ArduinoConnectionType.USB_OTG, device.deviceName, name)
            appendLog("SYS", "Connected USB OTG ($name @ 9600 8N1)")

            // Start continuous inbound USB line reader listening for RESET\n
            usbReaderJob = scope.launch {
                val buf = ByteArray(128)
                val lineBuf = StringBuilder()
                while (isActive && usbConnection != null) {
                    val read = conn.bulkTransfer(inEp, buf, buf.size, 300)
                    if (read > 0) {
                        val chunk = String(buf, 0, read, Charsets.UTF_8)
                        processIncomingSerialChunk(chunk, lineBuf)
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectBluetoothClassic(address: String, displayName: String) {
        if (!hasBluetoothPermissions() || bluetoothAdapter == null) {
            appendLog("SYS", "Bluetooth permission required")
            return
        }
        disconnect("Switching to Bluetooth Classic")
        _status.value = ArduinoStatus(
            deviceName = displayName,
            deviceAddress = address,
            isConnecting = true,
            statusDetail = "Connecting HC-05 / SPP..."
        )
        scope.launch {
            runCatching {
                val device = bluetoothAdapter.getRemoteDevice(address)
                val socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                bluetoothAdapter.cancelDiscovery()
                socket.connect()
                btSocket = socket
                btOutputStream = socket.outputStream

                _status.value = ArduinoStatus(
                    type = ArduinoConnectionType.BLUETOOTH_CLASSIC,
                    deviceName = displayName,
                    deviceAddress = address,
                    isConnecting = false,
                    statusDetail = "Classic SPP · 9600 baud active"
                )
                onConnectedPersisted(ArduinoConnectionType.BLUETOOTH_CLASSIC, address, displayName)
                appendLog("SYS", "Connected Bluetooth Classic ($displayName)")

                btReaderJob = scope.launch {
                    val reader = BufferedReader(InputStreamReader(socket.inputStream))
                    while (isActive) {
                        val line = reader.readLine() ?: break
                        handleIncomingLine(line)
                    }
                    if (_status.value.type == ArduinoConnectionType.BLUETOOTH_CLASSIC) {
                        disconnect("Bluetooth link closed")
                    }
                }
            }.onFailure { err ->
                appendLog("SYS", "BT Classic failed: ${err.message ?: "unreachable"}")
                _status.value = ArduinoStatus(
                    statusDetail = "Connection failed (${err.message?.take(28) ?: "error"})"
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectBle(address: String, displayName: String) {
        if (!hasBluetoothPermissions() || bluetoothAdapter == null) {
            appendLog("SYS", "Bluetooth permission required")
            return
        }
        stopBleScan()
        disconnect("Switching to BLE")
        _status.value = ArduinoStatus(
            deviceName = displayName,
            deviceAddress = address,
            isConnecting = true,
            statusDetail = "Connecting BLE GATT..."
        )
        val device = runCatching { bluetoothAdapter?.getRemoteDevice(address) }.getOrNull() ?: return
        bleGatt = device.connectGatt(context, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    appendLog("SYS", "BLE connected, discovering UART service...")
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    if (_status.value.type == ArduinoConnectionType.BLE || _status.value.isConnecting) {
                        disconnect("BLE disconnected")
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val hm10Service = gatt.getService(HM10_SERVICE_UUID)
                val nusService = gatt.getService(NUS_SERVICE_UUID)
                val txChar = hm10Service?.getCharacteristic(HM10_CHAR_UUID)
                    ?: nusService?.getCharacteristic(NUS_TX_CHAR_UUID)
                val rxChar = hm10Service?.getCharacteristic(HM10_CHAR_UUID)
                    ?: nusService?.getCharacteristic(NUS_RX_CHAR_UUID)

                bleWriteCharacteristic = txChar
                if (rxChar != null) {
                    gatt.setCharacteristicNotification(rxChar, true)
                    val descriptor = rxChar.getDescriptor(CCCD_UUID)
                    if (descriptor != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                        } else {
                            @Suppress("DEPRECATION")
                            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            @Suppress("DEPRECATION")
                            gatt.writeDescriptor(descriptor)
                        }
                    }
                }

                _status.value = ArduinoStatus(
                    type = ArduinoConnectionType.BLE,
                    deviceName = displayName,
                    deviceAddress = address,
                    isConnecting = false,
                    statusDetail = if (txChar != null) "BLE UART active" else "BLE connected (no UART char)"
                )
                onConnectedPersisted(ArduinoConnectionType.BLE, address, displayName)
                appendLog("SYS", "Connected BLE ($displayName)")
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                processIncomingSerialChunk(String(value, Charsets.UTF_8), bleLineBuffer)
            }

            @Suppress("DEPRECATION")
            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                val bytes = characteristic.value ?: return
                processIncomingSerialChunk(String(bytes, Charsets.UTF_8), bleLineBuffer)
            }
        })
    }

    /**
     * Sends a newline-delimited wire protocol command (e.g. NORMAL\n, WARNING\n, ALARM\n, CAMERA_OFF\n)
     * to the active Arduino link.
     */
    @SuppressLint("MissingPermission")
    fun sendCommand(rawCommand: String) {
        val wire = if (rawCommand.endsWith("\n")) rawCommand else "$rawCommand\n"
        val cleanLabel = wire.trim()
        val current = _status.value

        if (!current.isConnected) {
            // Still record intended protocol telemetry for diagnostics when user inspects the hardware sheet
            _status.value = current.copy(lastCommandSent = cleanLabel)
            return
        }

        scope.launch {
            val bytes = wire.toByteArray(Charsets.UTF_8)
            var sent = false
            when (current.type) {
                ArduinoConnectionType.USB_OTG -> {
                    val conn = usbConnection
                    val ep = usbOutEndpoint
                    if (conn != null && ep != null) {
                        sent = conn.bulkTransfer(ep, bytes, bytes.size, 400) >= 0
                    }
                }
                ArduinoConnectionType.BLUETOOTH_CLASSIC -> {
                    runCatching {
                        btOutputStream?.write(bytes)
                        btOutputStream?.flush()
                        sent = true
                    }
                }
                ArduinoConnectionType.BLE -> {
                    val gatt = bleGatt
                    val ch = bleWriteCharacteristic
                    if (gatt != null && ch != null && hasBluetoothPermissions()) {
                        runCatching {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                gatt.writeCharacteristic(
                                    ch,
                                    bytes,
                                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                                )
                            } else {
                                @Suppress("DEPRECATION")
                                ch.value = bytes
                                @Suppress("DEPRECATION")
                                gatt.writeCharacteristic(ch)
                            }
                            sent = true
                        }
                    }
                }
                ArduinoConnectionType.DISCONNECTED -> Unit
            }

            if (sent) {
                _status.value = _status.value.copy(lastCommandSent = cleanLabel)
                appendLog("TX", cleanLabel)
            } else {
                appendLog("SYS", "TX failed for $cleanLabel")
            }
        }
    }

    private fun processIncomingSerialChunk(chunk: String, lineBuf: StringBuilder) {
        lineBuf.append(chunk)
        var newlineIdx = lineBuf.indexOf('\n')
        while (newlineIdx >= 0) {
            val line = lineBuf.substring(0, newlineIdx).trim()
            lineBuf.delete(0, newlineIdx + 1)
            if (line.isNotEmpty()) {
                handleIncomingLine(line)
            }
            newlineIdx = lineBuf.indexOf('\n')
        }
    }

    private fun handleIncomingLine(rawLine: String) {
        val trimmed = rawLine.trim().uppercase()
        appendLog("RX", trimmed)
        _status.value = _status.value.copy(lastMessageReceived = trimmed)
        if (trimmed == "RESET") {
            onResetReceived()
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect(reason: String = "Disconnected") {
        usbReaderJob?.cancel()
        usbReaderJob = null
        runCatching {
            usbInterface?.let { usbConnection?.releaseInterface(it) }
            usbConnection?.close()
        }
        usbConnection = null
        usbInterface = null
        usbInEndpoint = null
        usbOutEndpoint = null

        btReaderJob?.cancel()
        btReaderJob = null
        runCatching { btSocket?.close() }
        btSocket = null
        btOutputStream = null

        runCatching {
            if (hasBluetoothPermissions()) {
                bleGatt?.disconnect()
                bleGatt?.close()
            }
        }
        bleGatt = null
        bleWriteCharacteristic = null

        _status.value = ArduinoStatus(
            type = ArduinoConnectionType.DISCONNECTED,
            statusDetail = reason
        )
    }

    private fun appendLog(direction: String, message: String) {
        val entry = SerialLogEntry(System.currentTimeMillis(), direction, message)
        _serialLogs.value = (_serialLogs.value + entry).takeLast(40)
    }

    fun release() {
        stopBleScan()
        disconnect("Closed")
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(usbReceiver) }
            receiverRegistered = false
        }
        scope.cancel()
    }
}
