package com.marc.gymplan100.wear.presentation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable

/**
 * Mantiene [WearState] sincronizado con lo que publica el móvil en la Data Layer.
 *
 * Al entrar, lee el estado actual (por si la sesión ya estaba en marcha) y se suscribe a los
 * cambios; al salir, se da de baja. El móvil es la fuente de verdad: el reloj solo refleja.
 */
@Composable
fun DisposableDataLayer(onState: (WearState) -> Unit) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val dataClient = Wearable.getDataClient(context)

        val listener = DataClient.OnDataChangedListener { events ->
            for (event in events) {
                val item = event.dataItem
                if (item.uri.path == PATH_STATE) {
                    onState(parseState(DataMapItem.fromDataItem(item).dataMap))
                }
            }
        }
        dataClient.addListener(listener)

        // Carga el estado actual ya presente en la Data Layer (sesión en curso al abrir el reloj).
        dataClient.dataItems.addOnSuccessListener { buffer ->
            try {
                // Puede haber más de un estado: al cambiar de móvil, Wear OS conserva en el
                // reloj el que publicó el móvil anterior, con la misma ruta. Aplicándolos todos
                // ganaba el último de la lista, que podía ser ese resto viejo («sin entreno»)
                // aunque el móvil de ahora tuviera una sesión en marcha. Vale el más reciente.
                buffer.filter { it.uri.path == PATH_STATE }
                    .map { DataMapItem.fromDataItem(it).dataMap }
                    .maxByOrNull { it.getLong("ts", 0L) }
                    ?.let { onState(parseState(it)) }
            } finally {
                buffer.release()
            }
        }

        onDispose { dataClient.removeListener(listener) }
    }
}

/** Traduce el DataMap del móvil a [WearState]. Lo usan la pantalla y [StateListenerService]. */
internal fun parseState(map: DataMap): WearState {
    if (!map.getBoolean("active", false)) {
        return WearState(active = false, nextDay = map.getInt("next_day", 0))
    }
    return WearState(
        active = true,
        phase = map.getString("phase", ""),
        exercise = map.getString("exercise", ""),
        setNumber = map.getInt("set", 0),
        totalSets = map.getInt("total", 0),
        primaryLabel = map.getString("primary", ""),
        canSwap = map.getBoolean("can_swap", false),
        swapLabel = map.getString("swap_label", ""),
        paused = map.getBoolean("paused", false),
        endTime = map.getLong("end_time", 0L),
        startTime = map.getLong("start_time", 0L),
        // Solo las manda un móvil que sabe apuntar el recuento; con uno viejo no se cuenta.
        countReps = map.getBoolean("count_reps", false),
        planReps = map.getInt("plan_reps", 0),
        setToken = map.getString("set_token", "")
    )
}

/** Envía una orden a TODOS los nodos conectados (el móvil emparejado). */
fun sendCommand(context: Context, command: String) {
    val messageClient = Wearable.getMessageClient(context)
    Wearable.getNodeClient(context).connectedNodes.addOnSuccessListener { nodes ->
        for (node in nodes) {
            messageClient.sendMessage(node.id, PATH_COMMAND, command.toByteArray())
        }
    }
}
