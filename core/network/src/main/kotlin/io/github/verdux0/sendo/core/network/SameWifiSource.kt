package io.github.verdux0.sendo.core.network

/**
 * Modo C (tarea S7-02): servir en la red en la que ya está el móvil. También vale si el
 * usuario ha encendido el hotspot del sistema a mano; entonces el modo es [NetMode.TETHERING].
 * Solo hace falta el QR del enlace: no hay red que crear ni clave que enseñar.
 */
class SameWifiSource(private val candidates: () -> List<InterfaceAddress> = InterfaceResolver::systemCandidates) :
    NetworkSource {
    override val mode: NetMode = NetMode.SAME_WIFI

    override suspend fun acquire(): LocalNetwork {
        val all = candidates()
        val wifiNames = InterfaceResolver.WIFI_NAMES
        val hotspotNames = InterfaceResolver.HOTSPOT_NAMES
        val wifi = InterfaceResolver.pick(all.filter { it.name in wifiNames }, wifiNames)
        val hotspot = InterfaceResolver.pick(all.filter { it.name in hotspotNames }, hotspotNames)
        val (ip, mode) = when {
            wifi != null -> wifi to NetMode.SAME_WIFI
            hotspot != null -> hotspot to NetMode.TETHERING
            else -> (InterfaceResolver.pick(all, emptyList()) ?: throw NetError.NoNetwork()) to NetMode.SAME_WIFI
        }
        return LocalNetwork(mode = mode, ssid = null, passphrase = null, ipv4 = ip, close = {})
    }
}
