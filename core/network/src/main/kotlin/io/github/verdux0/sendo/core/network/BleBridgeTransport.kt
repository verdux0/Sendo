package io.github.verdux0.sendo.core.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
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
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Puente por Bluetooth LE con canales L2CAP (C5-09), API pública desde Android 10. El anfitrión
 * abre un canal, anuncia su id y el número del canal (PSM) en un anuncio BLE sin nombre, y el otro
 * lo busca por id y se conecta. Los canales son «inseguros» a propósito: sin emparejar, porque el
 * cifrado lo pone [BridgeChannel] con la clave del QR. Alcance típico: unos 10–30 m.
 *
 * La app pide antes los permisos (BLUETOOTH_SCAN/ADVERTISE/CONNECT desde Android 12; ubicación en
 * 10 y 11). Sin ellos, las llamadas fallan con SecurityException y la sesión lo enseña como error.
 */
class BleBridgeTransport(context: Context) : BridgeTransport {
    private val app = context.applicationContext
    private val adapter: BluetoothAdapter? = app.getSystemService(BluetoothManager::class.java)?.adapter

    override val supported: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            adapter != null &&
            app.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    @SuppressLint("MissingPermission", "NewApi")
    override fun host(id: String): Flow<BridgeSocket> {
        if (!supported) return emptyFlow()
        val bt = adapter ?: return emptyFlow()
        return callbackFlow {
            if (!bt.isEnabled) throw IOException("Activa el Bluetooth")
            val server: BluetoothServerSocket = bt.listenUsingInsecureL2capChannel()
            val advertiser = bt.bluetoothLeAdvertiser ?: run {
                server.close()
                throw IOException("Este móvil no puede anunciarse por Bluetooth")
            }
            val callback = object : AdvertiseCallback() {
                override fun onStartFailure(errorCode: Int) {
                    close(IOException("No se pudo anunciar el puente ($errorCode)"))
                }
            }
            advertiser.startAdvertising(
                AdvertiseSettings.Builder()
                    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                    .setConnectable(true)
                    .build(),
                AdvertiseData.Builder()
                    .setIncludeDeviceName(false)
                    .setIncludeTxPowerLevel(false)
                    .addServiceData(SERVICE, serviceData(id, server.psm))
                    .build(),
                callback,
            )
            launch(Dispatchers.IO) {
                try {
                    while (true) {
                        val socket = runInterruptible { server.accept() }
                        send(BridgeSocket(socket.inputStream, socket.outputStream) { socket.close() })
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

    @SuppressLint("MissingPermission", "NewApi")
    override suspend fun connect(id: String): BridgeSocket {
        val bt = adapter?.takeIf { supported } ?: throw IOException("Sin Bluetooth LE en este móvil")
        if (!bt.isEnabled) throw IOException("Activa el Bluetooth")
        val scanner = bt.bluetoothLeScanner ?: throw IOException("Activa el Bluetooth")
        val found = withTimeoutOrNull(SCAN_MILLIS) {
            suspendCancellableCoroutine<Pair<BluetoothDevice, Int>?> { cont ->
                val callback = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult) {
                        val psm = psmFor(id, result.scanRecord?.getServiceData(SERVICE)) ?: return
                        runCatching { scanner.stopScan(this) }
                        if (cont.isActive) cont.resume(result.device to psm)
                    }

                    override fun onScanFailed(errorCode: Int) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
                scanner.startScan(
                    listOf(ScanFilter.Builder().setServiceData(SERVICE, idBytes(id), ID_MASK).build()),
                    ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                    callback,
                )
                cont.invokeOnCancellation { runCatching { scanner.stopScan(callback) } }
            }
        } ?: throw IOException("No se encontró el puente cerca")
        val (device, psm) = found
        val socket = device.createInsecureL2capChannel(psm)
        try {
            runInterruptible(Dispatchers.IO) { socket.connect() }
        } catch (e: IOException) {
            runCatching { socket.close() }
            throw e
        }
        return BridgeSocket(socket.inputStream, socket.outputStream) { socket.close() }
    }

    companion object {
        /** UUID propio del puente de Sendo, al azar; no es de ningún servicio estándar. */
        val SERVICE: ParcelUuid = ParcelUuid(UUID.fromString("5e0d0b1a-7c3e-4f6a-9b2d-53454e444f31"))
        private const val SCAN_MILLIS = 20_000L
        private val ID_MASK = byteArrayOf(-1, -1, -1, -1, 0, 0)

        /** id del QR (8 cifras hex = 4 bytes) seguido del PSM (2 bytes). */
        fun serviceData(id: String, psm: Int): ByteArray =
            ByteBuffer.allocate(6).put(idBytes(id), 0, 4).putShort(psm.toShort()).array()

        private fun idBytes(id: String): ByteArray {
            val value = id.toLong(16).toInt()
            return ByteBuffer.allocate(6).putInt(value).array()
        }

        /** El PSM anunciado si el anuncio es del puente [id]; null si es de otro. */
        fun psmFor(id: String, data: ByteArray?): Int? {
            if (data == null || data.size != 6) return null
            val buffer = ByteBuffer.wrap(data)
            if (buffer.int != id.toLong(16).toInt()) return null
            return buffer.short.toInt() and 0xffff
        }
    }
}
