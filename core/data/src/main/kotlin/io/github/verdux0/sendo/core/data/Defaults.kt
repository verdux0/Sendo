package io.github.verdux0.sendo.core.data

/** Valores por defecto acordados en el plan. Pasarán a DataStore en la tarea S6-04. */
object Defaults {
    /**
     * La sesión (y su enlace) se cierra tras 10 minutos sin actividad o al pulsar «Detener».
     * Ya no hay caducidad fija de 15 minutos: con una biblioteca se quedaba corta.
     */
    const val IDLE_SHUTDOWN_MINUTES = 10

    const val PORT = 8080
}
