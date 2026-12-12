package io.github.verdux0.sendo.core.network

import java.net.Inet4Address
import java.net.NetworkInterface

/** Datos mínimos de una interfaz de red, separados de [NetworkInterface] para poder probarlos. */
data class InterfaceAddress(
    val name: String,
    val address: Inet4Address,
    val isUp: Boolean = true,
    val isLoopback: Boolean = false,
)

/**
 * Elige la IPv4 privada sobre la que escuchar. Nunca se fija una IP en el código:
 * desde Android 11 la subred del hotspot es aleatoria y el nombre de la interfaz
 * cambia según el fabricante.
 */
object InterfaceResolver {
    /** Nombres habituales de la interfaz del hotspot, por orden de preferencia. */
    val HOTSPOT_NAMES = listOf("swlan0", "ap0", "wlan1", "softap0", "wifi_ap0", "ap_br_wlan2")

    /** Nombres habituales de la Wi-Fi cliente. */
    val WIFI_NAMES = listOf("wlan0", "wlan1")

    fun pick(candidates: List<InterfaceAddress>, preferredNames: List<String>): Inet4Address? {
        val usable = candidates.filter { it.isUp && !it.isLoopback && isPrivate(it.address) }
        for (name in preferredNames) {
            usable.firstOrNull { it.name == name }?.let { return it.address }
        }
        // Interfaces móviles (rmnet, ccmni…) nunca son la red local que buscamos.
        return usable.firstOrNull { !isCellular(it.name) }?.address
    }

    fun pickForMode(candidates: List<InterfaceAddress>, mode: NetMode): Inet4Address? = when (mode) {
        NetMode.SAME_WIFI -> pick(candidates, WIFI_NAMES)
        NetMode.HOTSPOT_LOCAL, NetMode.TETHERING -> pick(candidates, HOTSPOT_NAMES)
    }

    /**
     * IP del hotspot recién creado: primero los nombres conocidos; si el fabricante usa otro,
     * cualquier privada que no sea la Wi-Fi cliente (`wlan0`).
     */
    fun pickHotspot(candidates: List<InterfaceAddress>): Inet4Address? =
        pick(candidates.filter { it.name != CLIENT_WIFI }, HOTSPOT_NAMES)

    /** Lee las interfaces reales del sistema. */
    fun systemCandidates(): List<InterfaceAddress> = NetworkInterface.getNetworkInterfaces()
        ?.toList()
        .orEmpty()
        .flatMap { nif ->
            nif.inetAddresses.toList().filterIsInstance<Inet4Address>().map { addr ->
                InterfaceAddress(
                    name = nif.name,
                    address = addr,
                    isUp = runCatching { nif.isUp }.getOrDefault(false),
                    isLoopback = runCatching { nif.isLoopback }.getOrDefault(false),
                )
            }
        }

    fun isPrivate(address: Inet4Address): Boolean {
        val b = address.address.map { it.toInt() and 0xFF }
        return b[0] == 10 ||
            (b[0] == 172 && b[1] in 16..31) ||
            (b[0] == 192 && b[1] == 168)
    }

    private fun isCellular(name: String): Boolean = CELLULAR_PREFIXES.any { name.startsWith(it) }

    private const val CLIENT_WIFI = "wlan0"

    private val CELLULAR_PREFIXES = listOf("rmnet", "ccmni", "pdp", "v4-rmnet", "dummy", "tun")
}
