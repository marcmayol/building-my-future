package com.marc.gymplan100.wear.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable

/**
 * Escribe en la Data Layer el estado que publicaría el móvil, con lo que llegue por adb.
 *
 * Vive en `src/debug`: no existe en la app firmada. Sirve para probar el reloj en un emulador
 * sin móvil emparejado; el estado entra por el mismo camino que el de verdad (los listeners
 * de la Data Layer también reciben lo que escribe el propio reloj).
 *
 *     adb shell am broadcast -n com.marc.gymplan100/com.marc.gymplan100.wear.debug.DebugStateReceiver \
 *         --ez active true --es phase WORKING --es exercise "Curl" --ei set 1 --ei total 3 \
 *         --es primary "Serie hecha" --ez count_reps true --ei plan_reps 10 --es set_token "0.1.0.1"
 *
 * Sin `--ez active true` publica «sin entrenamiento».
 */
class DebugStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val request = PutDataMapRequest.create("/gym/state")
        val map = request.dataMap
        map.putLong("ts", System.currentTimeMillis())
        val active = intent.getBooleanExtra("active", false)
        map.putBoolean("active", active)
        if (active) {
            map.putString("phase", intent.getStringExtra("phase") ?: "WORKING")
            map.putString("exercise", intent.getStringExtra("exercise") ?: "Curl de bíceps")
            map.putInt("set", intent.getIntExtra("set", 1))
            map.putInt("total", intent.getIntExtra("total", 3))
            map.putString("primary", intent.getStringExtra("primary") ?: "Serie hecha")
            map.putBoolean("can_swap", intent.getBooleanExtra("can_swap", false))
            map.putString("swap_label", intent.getStringExtra("swap_label").orEmpty())
            map.putLong("end_time", intent.getLongExtra("end_time", 0L))
            if (intent.getBooleanExtra("count_reps", false)) {
                map.putBoolean("count_reps", true)
                map.putInt("plan_reps", intent.getIntExtra("plan_reps", 0))
                map.putString("set_token", intent.getStringExtra("set_token") ?: "0.1.0.0")
            }
        } else {
            map.putInt("next_day", intent.getIntExtra("next_day", 1))
        }
        val pending = goAsync()
        Wearable.getDataClient(context).putDataItem(request.asPutDataRequest().setUrgent())
            .addOnCompleteListener {
                Log.d("DebugState", "estado escrito: ok=${it.isSuccessful} ${it.exception ?: ""}")
                pending.finish()
            }
    }
}
