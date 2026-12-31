package io.github.verdux0.sendo

import io.github.verdux0.sendo.core.network.NearbyBeacon
import io.github.verdux0.sendo.core.network.NearbyInfo

/** Un servidor Sendo cercano visto por Bluetooth (v2, fase 5a), con lo que contó de sí. */
data class NearbyServer(val beacon: NearbyBeacon, val info: NearbyInfo, val rssi: Int)
