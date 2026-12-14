package com.marc.gymplan100.wear.presentation

import android.os.Handler
import android.os.Looper
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

/**
 * Mantiene el chip de la esfera al día con lo que publica el móvil en la Data Layer.
 *
 * Va aparte de la pantalla a propósito (mismo motivo que [AlertListenerService]): el chip tiene
 * que aparecer y actualizarse aunque la app del reloj no esté abierta, y el sistema despierta un
 * WearableListenerService en cada cambio de estado.
 */
class StateListenerService : WearableListenerService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onDataChanged(events: DataEventBuffer) {
        try {
            for (event in events) {
                val item = event.dataItem
                if (item.uri.path != PATH_STATE) continue
                val state = parseState(DataMapItem.fromDataItem(item).dataMap)
                OngoingSession.update(this, state)
                // Si la serie que se estaba contando ya no está en marcha, fuera el sensor,
                // aunque la pantalla no esté para verlo. Arrancarlo es cosa de la pantalla.
                // Al hilo principal: estos avisos llegan en uno de segundo plano.
                val app = applicationContext
                mainHandler.post { RepTracker.sync(app, state, mayStart = false) }
            }
        } finally {
            events.release()
        }
    }
}
