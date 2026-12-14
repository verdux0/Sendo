package io.github.verdux0.sendo

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import java.net.Inet4Address

/**
 * Puerta de enlace y servidor DHCP de las Wi-Fi a las que está conectado el móvil (v2). En la red
 * que crea un móvil, los dos son ese móvil: el servidor de Sendo. Se miran todas las redes, no
 * solo la activa, porque una Wi-Fi sin internet no suele ser la activa (lo son los datos).
 */
object WifiHints {
    @Suppress("DEPRECATION")
    fun gateways(context: Context): List<String> = runCatching {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        connectivity.allNetworks
            .filter {
                connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
            .mapNotNull { connectivity.getLinkProperties(it) }
            .flatMap { props ->
                val dhcp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) props.dhcpServerAddress else null
                props.routes.mapNotNull { it.gateway } + listOfNotNull(dhcp)
            }
            .filterIsInstance<Inet4Address>()
            .filterNot { it.isAnyLocalAddress }
            .mapNotNull { it.hostAddress }
            .distinct()
    }.getOrDefault(emptyList())
}
