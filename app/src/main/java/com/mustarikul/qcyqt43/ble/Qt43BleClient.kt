package com.mustarikul.qcyqt43.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import com.mustarikul.qcyqt43.protocol.EqPreset
import com.mustarikul.qcyqt43.protocol.Qt43Protocol
import com.mustarikul.qcyqt43.protocol.Qt43State
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

@SuppressLint("MissingPermission")
class Qt43BleClient(private val context: Context) {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val _state = MutableStateFlow(Qt43State())
    val state: StateFlow<Qt43State> = _state.asStateFlow()

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager.adapter

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private val reassembler = Qt43Protocol.FrameReassembler()
    private val writeQueue = ConcurrentLinkedQueue<ByteArray>()
    private var writing = false
    private var pollJob: Job? = null
    private var scanJob: Job? = null

    private val cccdUuid = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private val serviceCandidates = listOf(
        UUID.fromString("0000ae00-0000-1000-8000-00805f9b34fb") to
            (UUID.fromString("0000ae01-0000-1000-8000-00805f9b34fb") to UUID.fromString("0000ae02-0000-1000-8000-00805f9b34fb")),
        UUID.fromString("0000a002-0000-1000-8000-00805f9b34fb") to
            (UUID.fromString("00000001-0000-1000-8000-00805f9b34fb") to UUID.fromString("00000002-0000-1000-8000-00805f9b34fb"))
    )

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device ?: return
            val name = result.scanRecord?.deviceName ?: dev.name ?: ""
            val isTarget = name.contains("QCY", ignoreCase = true) ||
                name.contains("Mustarikul", ignoreCase = true) ||
                dev.address.equals("84:AC:60:07:D2:01", ignoreCase = true)
            if (isTarget) {
                stopScan()
                connectDevice(dev)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            _state.update { it.copy(statusText = "Scan failed ($errorCode)") }
        }
    }

    fun startScanAndConnect() {
        val bt = adapter ?: run {
            _state.update { it.copy(statusText = "Bluetooth unavailable") }
            return
        }
        if (!bt.isEnabled) {
            _state.update { it.copy(statusText = "Turn on Bluetooth") }
            return
        }
        disconnect()
        _state.update { it.copy(connected = false, statusText = "Scanning for QCY QT43...") }
        val scanner = bt.bluetoothLeScanner ?: return
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
        scanJob?.cancel()
        scanJob = scope.launch {
            delay(12_000)
            stopScan()
            if (!_state.value.connected) {
                _state.update { it.copy(statusText = "QT43 not found. Make sure buds are out of case.") }
            }
        }
    }

    private fun stopScan() {
        scanJob?.cancel()
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    private fun connectDevice(device: BluetoothDevice) {
        _state.update { it.copy(statusText = "Connecting...") }
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        stopScan()
        pollJob?.cancel()
        writeQueue.clear()
        writing = false
        gatt?.close()
        gatt = null
        writeChar = null
        notifyChar = null
        _state.update { it.copy(connected = false, statusText = "Disconnected") }
    }

    fun selectPreset(preset: EqPreset) {
        _state.update { it.copy(eqPresetId = preset.id) }
        enqueue(Qt43Protocol.buildSetEqPreset(preset.id))
    }

    fun setCustomEq(gains: List<Int>) {
        val clamped = gains.map { it.coerceIn(-6, 6) }
        _state.update { it.copy(eqPresetId = 0xFF, eqGains = clamped) }
        enqueue(Qt43Protocol.buildSetCustomEq(clamped))
    }

    fun setBalance(value: Int) {
        val v = value.coerceIn(0, 100)
        _state.update { it.copy(balance = v) }
        enqueue(Qt43Protocol.buildSetBalance(v))
    }

    fun setGameMode(enabled: Boolean) {
        _state.update { it.copy(gameMode = enabled) }
        enqueue(Qt43Protocol.buildSetGameMode(enabled))
    }

    fun setSleepMode(enabled: Boolean) {
        _state.update { it.copy(sleepMode = enabled) }
        enqueue(Qt43Protocol.buildSetSleepMode(enabled))
    }

    fun setGesture(side: Int, gesture: Int, action: Int) {
        _state.update { s -> s.copy(gestures = s.gestures + ((side to gesture) to action)) }
        enqueue(Qt43Protocol.buildSetGesture(side, gesture, action))
    }

    fun setPromptVolume(volume: Int) {
        val v = volume.coerceIn(0, 16)
        _state.update { it.copy(promptVolume = v) }
        enqueue(Qt43Protocol.buildSetPromptVolume(v))
    }

    fun setAutoPowerOff(minutes: Int) {
        _state.update { it.copy(autoPowerOffMinutes = minutes) }
        enqueue(Qt43Protocol.buildSetAutoPowerOff(minutes))
    }

    fun powerOff() {
        enqueue(Qt43Protocol.buildPowerOff())
    }

    private fun enqueue(packet: ByteArray) {
        writeQueue.add(packet)
        drainQueue()
    }

    private fun drainQueue() {
        if (writing) return
        val g = gatt ?: return
        val ch = writeChar ?: return
        val next = writeQueue.poll() ?: return
        writing = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, next, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
        } else {
            @Suppress("DEPRECATION")
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            @Suppress("DEPRECATION")
            ch.value = next
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                _state.update { it.copy(statusText = "Discovering services...") }
                g.requestMtu(247)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                pollJob?.cancel()
                _state.update { it.copy(connected = false, statusText = "Disconnected") }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            for ((svcUuid, chars) in serviceCandidates) {
                val svc = g.getService(svcUuid) ?: continue
                val w = svc.getCharacteristic(chars.first)
                val n = svc.getCharacteristic(chars.second)
                if (w != null && n != null) {
                    writeChar = w
                    notifyChar = n
                    g.setCharacteristicNotification(n, true)
                    val desc = n.getDescriptor(cccdUuid)
                    if (desc != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            g.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                        } else {
                            @Suppress("DEPRECATION")
                            desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            @Suppress("DEPRECATION")
                            g.writeDescriptor(desc)
                        }
                    }
                    return
                }
            }
            _state.update { it.copy(statusText = "QT43 control service not found") }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            _state.update { it.copy(connected = true, statusText = "Connected") }
            Qt43Protocol.buildInitCommands().forEach(::enqueue)
            pollJob?.cancel()
            pollJob = scope.launch {
                while (_state.value.connected) {
                    delay(15_000)
                    enqueue(Qt43Protocol.buildPollBattery())
                }
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            writing = false
            drainQueue()
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            handleNotify(characteristic.value ?: return)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            handleNotify(value)
        }

        private fun handleNotify(bytes: ByteArray) {
            val frames = reassembler.feed(bytes)
            for (f in frames) {
                _state.update { s -> Qt43Protocol.applyFrame(f, s) }
            }
        }
    }
}
