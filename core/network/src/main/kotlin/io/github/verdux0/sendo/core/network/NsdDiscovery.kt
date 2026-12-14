package io.github.verdux0.sendo.core.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Anuncio y descubrimiento por mDNS/DNS-SD con [NsdManager] (C5-18), el mismo mecanismo con el
 * que se encuentran impresoras en una Wi-Fi. Solo viaja por la red local. Con targetSdk 36 basta
 * el permiso INTERNET; al pasar a 37 hará falta ACCESS_LOCAL_NETWORK (también para el servidor).
 */
class NsdDiscovery(context: Context) : ServerDiscovery {
    private val nsd: NsdManager? = context.applicationContext.getSystemService(NsdManager::class.java)
    private val wifi: WifiManager? = context.applicationContext.getSystemService(WifiManager::class.java)

    override fun announce(announcement: Announcement): AutoCloseable {
        val manager = nsd ?: return AutoCloseable {}
        val info = NsdServiceInfo().apply {
            serviceName = "Sendo-" + announcement.since.toString(RADIX).takeLast(SUFFIX)
            serviceType = DiscoveryRules.SERVICE_TYPE
            port = announcement.port
            setAttribute(DiscoveryRules.KEY_NAME, announcement.name)
            setAttribute(DiscoveryRules.KEY_PATH, announcement.path)
            setAttribute(DiscoveryRules.KEY_SINCE, announcement.since.toString())
            setAttribute(DiscoveryRules.KEY_ADDR, announcement.ipv4)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit

            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit

            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        val registered = runCatching { manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.isSuccess
        return AutoCloseable { if (registered) runCatching { manager.unregisterService(listener) } }
    }

    override fun announceHost(host: String, ip: Inet4Address): AutoCloseable {
        val responder = LocalNameResponder(host, ip)
        // Sin el permiso de multidifusión, muchos móviles no dejan pasar las preguntas mDNS.
        val lock = runCatching {
            wifi?.createMulticastLock("sendo-local")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        val starting = thread(name = "sendo-local-inicio", isDaemon = true) { responder.start() }
        return AutoCloseable {
            thread(name = "sendo-local-fin", isDaemon = true) {
                runCatching { starting.join(START_JOIN_MILLIS) }
                responder.close()
                runCatching { lock?.release() }
            }
        }
    }

    override fun browse(): Flow<List<FoundServer>> = callbackFlow {
        val manager = nsd
        if (manager == null) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val found = ConcurrentHashMap<String, FoundServer>()
        val pending = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        fun publish() = trySend(found.values.toList())
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                publish()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(info: NsdServiceInfo) {
                pending.trySend(info)
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                if (found.remove(info.serviceName) != null) publish()
            }
        }
        // De uno en uno: las versiones antiguas de Android solo resuelven un servicio a la vez.
        launch {
            for (info in pending) {
                val server = resolve(manager, info)?.let(::toServer) ?: continue
                found[info.serviceName] = server
                publish()
            }
        }
        publish()
        // v2: sin este candado, muchos móviles anteriores al NSD actualizable tiran las respuestas
        // mDNS (multidifusión) y el descubrimiento tarda o no llega. Solo mientras se busca.
        val lock = runCatching {
            wifi?.createMulticastLock("sendo-mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        val started = runCatching {
            manager.discoverServices(DiscoveryRules.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.isSuccess
        awaitClose {
            pending.close()
            if (started) runCatching { manager.stopServiceDiscovery(listener) }
            runCatching { lock?.release() }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(manager: NsdManager, info: NsdServiceInfo): NsdServiceInfo? =
        withTimeoutOrNull(RESOLVE_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine { cont ->
                val ok = runCatching {
                    manager.resolveService(
                        info,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                                if (cont.isActive) cont.resume(null)
                            }

                            override fun onServiceResolved(info: NsdServiceInfo) {
                                if (cont.isActive) cont.resume(info)
                            }
                        },
                    )
                }.isSuccess
                if (!ok && cont.isActive) cont.resume(null)
            }
        }

    @Suppress("DEPRECATION")
    private fun toServer(info: NsdServiceInfo): FoundServer? {
        val attrs = info.attributes
        fun attr(key: String) = attrs[key]?.toString(Charsets.UTF_8)
        val path = attr(DiscoveryRules.KEY_PATH)
        // Primero la IP que dice el propio servidor (R7-04); si no vale, la que resolvió mDNS.
        val announced = attr(DiscoveryRules.KEY_ADDR)?.let { DiscoveryRules.link(it, info.port, path) }
        val resolved = (info.host as? Inet4Address)?.let {
            DiscoveryRules.link(it.hostAddress.orEmpty(), info.port, path)
        }
        val link = announced ?: resolved ?: return null
        val since = attr(DiscoveryRules.KEY_SINCE)?.toLongOrNull() ?: Long.MAX_VALUE
        return FoundServer(DiscoveryRules.name(attr(DiscoveryRules.KEY_NAME)), link, since)
    }

    private companion object {
        private const val START_JOIN_MILLIS = 2_000L
        const val RADIX = 36
        const val SUFFIX = 6
        const val RESOLVE_TIMEOUT_MILLIS = 5_000L
    }
}
