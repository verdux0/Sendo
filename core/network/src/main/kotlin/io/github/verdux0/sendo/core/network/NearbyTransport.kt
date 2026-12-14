package io.github.verdux0.sendo.core.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/** Una baliza vista ahora, con su intensidad (dBm). */
data class SeenBeacon(val beacon: NearbyBeacon, val rssi: Int)

/** Servidores cercanos por Bluetooth LE (v2, fase 5a); en las pruebas, [None]. */
interface NearbyTransport {
    val supported: Boolean

    /** Anuncia [beaconId] y contesta a cada uno con [info] hasta que se cancele. */
    fun advertise(beaconId: String, visitors: Boolean, info: () -> NearbyInfo): Flow<Unit>

    /** Las balizas que se ven ahora (se olvidan a los pocos segundos de dejar de verse). */
    fun scan(): Flow<List<SeenBeacon>>

    /** Los detalles de [beacon]; null si no contesta a tiempo. */
    suspend fun ask(beacon: NearbyBeacon): NearbyInfo?

    object None : NearbyTransport {
        override val supported = false

        override fun advertise(beaconId: String, visitors: Boolean, info: () -> NearbyInfo): Flow<Unit> = emptyFlow()

        override fun scan(): Flow<List<SeenBeacon>> = emptyFlow()

        override suspend fun ask(beacon: NearbyBeacon): NearbyInfo? = null
    }
}

/**
 * Las balizas van como datos de servicio con un UUID propio, distinto del puente. Los detalles
 * viajan por un canal L2CAP sin emparejar y sin cifrar: el nombre y la gente son públicos y la
 * Wi-Fi solo se da si el dueño admite visitantes (es la misma que enseña su QR).
 */
class BleNearbyTransport(context: Context) : NearbyTransport {
    private val app = context.applicationContext
    private val adapter: BluetoothAdapter? = app.getSystemService(BluetoothManager::class.java)?.adapter

    /** El último dispositivo visto de cada baliza, para conectarse a él. */
    private val devices = ConcurrentHashMap<String, BluetoothDevice>()

    override val supported: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            adapter != null &&
            app.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    @SuppressLint("MissingPermission", "NewApi")
    override fun advertise(beaconId: String, visitors: Boolean, info: () -> NearbyInfo): Flow<Unit> {
        val bt = adapter?.takeIf { supported && it.isEnabled } ?: return emptyFlow()
        return callbackFlow {
            val server = bt.listenUsingInsecureL2capChannel()
            val advertiser = bt.bluetoothLeAdvertiser ?: run {
                server.close()
                throw IOException("Este móvil no puede anunciarse por Bluetooth")
            }
            val callback = object : AdvertiseCallback() {
                override fun onStartFailure(errorCode: Int) {
                    close(IOException("No se pudo anunciar el servidor ($errorCode)"))
                }
            }
            advertiser.startAdvertising(
                AdvertiseSettings.Builder()
                    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
                    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                    .setConnectable(true)
                    .build(),
                AdvertiseData.Builder()
                    .setIncludeDeviceName(false)
                    .setIncludeTxPowerLevel(false)
                    .addServiceData(SERVICE, NearbyWire.beacon(NearbyBeacon(beaconId, server.psm, visitors)))
                    .build(),
                callback,
            )
            launch(Dispatchers.IO) {
                try {
                    while (true) {
                        val socket = runInterruptible { server.accept() }
                        launch(Dispatchers.IO) {
                            runCatching {
                                val bytes = NearbyWire.info(info())
                                DataOutputStream(socket.outputStream).apply {
                                    writeShort(bytes.size)
                                    write(bytes)
                                    flush()
                                }
                                // Un momento para que llegue antes de cerrar el canal.
                                delay(CLOSE_DELAY_MILLIS)
                            }
                            runCatching { socket.close() }
                        }
                    }
                } catch (e: IOException) {
                    close(e)
                }
            }
            awaitClose {
                runCatching { advertiser.stopAdvertising(callback) }
                runCatching { server.close() }
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun scan(): Flow<List<SeenBeacon>> {
        val bt = adapter?.takeIf { supported } ?: return emptyFlow()
        return callbackFlow {
            if (!bt.isEnabled) throw IOException("Activa el Bluetooth")
            val scanner = bt.bluetoothLeScanner ?: throw IOException("Activa el Bluetooth")
            val seen = ConcurrentHashMap<String, Pair<SeenBeacon, Long>>()
            fun publish() {
                val now = System.currentTimeMillis()
                seen.entries.removeIf { now - it.value.second > FORGET_MILLIS }
                trySend(seen.values.map { it.first }.sortedByDescending { it.rssi })
            }
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val beacon = NearbyWire.beacon(result.scanRecord?.getServiceData(SERVICE)) ?: return
                    devices[beacon.id] = result.device
                    seen[beacon.id] = SeenBeacon(beacon, result.rssi) to System.currentTimeMillis()
                    publish()
                }

                override fun onScanFailed(errorCode: Int) {
                    close(IOException("No se pudo buscar por Bluetooth ($errorCode)"))
                }
            }
            scanner.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(null).setServiceData(SERVICE, ByteArray(0)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(),
                callback,
            )
            launch {
                while (true) {
                    delay(FORGET_MILLIS / 2)
                    publish()
                }
            }
            awaitClose { runCatching { scanner.stopScan(callback) } }
        }
    }

    @SuppressLint("MissingPermission", "NewApi")
    override suspend fun ask(beacon: NearbyBeacon): NearbyInfo? {
        val device = devices[beacon.id] ?: return null
        return withTimeoutOrNull(ASK_MILLIS) {
            val socket =
                runCatching { device.createInsecureL2capChannel(beacon.psm) }.getOrNull()
                    ?: return@withTimeoutOrNull null
            try {
                runInterruptible(Dispatchers.IO) {
                    socket.connect()
                    val input = DataInputStream(socket.inputStream)
                    val size = input.readUnsignedShort()
                    if (size > MAX_INFO) throw IOException("demasiado")
                    val bytes = ByteArray(size).also(input::readFully)
                    NearbyWire.info(bytes)
                }
            } catch (e: IOException) {
                null
            } finally {
                runCatching { socket.close() }
            }
        }
    }

    companion object {
        /** UUID propio de las balizas de servidor; al azar, no es de ningún servicio estándar. */
        val SERVICE: ParcelUuid = ParcelUuid(UUID.fromString("5e0d0b1a-7c3e-4f6a-9b2d-53454e444f32"))
        private const val FORGET_MILLIS = 15_000L
        private const val ASK_MILLIS = 8_000L
        private const val CLOSE_DELAY_MILLIS = 500L
        private const val MAX_INFO = 4_096
    }
}
