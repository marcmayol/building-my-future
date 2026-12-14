package com.marc.gymplan100.wear.presentation

import android.content.Context
import android.content.pm.ApplicationInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.content.edit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.wearable.Wearable
import com.marc.gymplan100.wear.reps.RepChoice
import com.marc.gymplan100.wear.reps.RepCounter

/** Lo que la pantalla enseña del recuento. Con [visible] a false no se pinta nada. */
data class RepUi(
    val visible: Boolean = false,
    /** El número que se apuntará al dar «Serie hecha» (0 = no hay número). */
    val value: Int = 0,
    val source: RepChoice.Source = RepChoice.Source.PLAN,
    /** Lo que ha contado el sensor, se use o no. */
    val counted: Int = 0
)

/**
 * Lleva el recuento de repeticiones de la serie en curso: enciende el acelerómetro cuando el
 * móvil dice que hay una serie con repeticiones en marcha y lo suelta en cuanto deja de haberla.
 *
 * **Sin servicio en primer plano, a propósito.** La app del reloj es always-on: con la muñeca
 * bajada la actividad sigue viva en ambiente, y lo único que se para es la CPU. Para eso basta
 * un wake lock parcial mientras dura la serie (el permiso ya estaba en el manifiesto). Un
 * servicio en primer plano de tipo `health` obligaría a declarar tres permisos más y a
 * justificarlo en Play; solo haría falta para seguir contando con la app cerrada o en la
 * esfera, que no es como se usa. Si la prueba en la muñeca dice otra cosa, es lo siguiente.
 *
 * **Batería.** El sensor va a 25 Hz y entrega en lotes; el wake lock tiene tope
 * ([MAX_SET_MS]) por si el móvil no llega a avisar de que la serie acabó. Se suelta todo al
 * cerrar la serie, al cambiar de fase, al tocar − / + (el número ya es del usuario) y al
 * destruirse la actividad.
 *
 * Todo corre en el hilo principal: son 25 muestras por segundo y unas pocas sumas por muestra.
 */
object RepTracker : SensorEventListener {

    private const val TAG = "RepTracker"
    private const val PREFS = "reps"
    private const val KEY_ENABLED = "contar"

    /** 25 Hz: de sobra para movimientos de más de un segundo, y lejos del consumo de 50 o 100. */
    private const val SAMPLING_US = 40_000

    /** El sensor puede guardarse hasta medio segundo de muestras antes de despertar a la app. */
    private const val MAX_LATENCY_US = 500_000

    /** Tope de una serie. Ninguna dura más; pasado esto se suelta el sensor y el recuento se queda. */
    private const val MAX_SET_MS = 5 * 60_000L

    /** El recuento se manda al móvil cuando lleva este rato sin cambiar, no en cada repetición. */
    private const val SEND_AFTER_MS = 2_000L

    /** Lo que pinta la pantalla. Solo se toca desde el hilo principal. */
    var ui by mutableStateOf(RepUi())
        private set

    /** El interruptor del reloj («Recuento»). */
    var enabled by mutableStateOf(true)
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val counter = RepCounter()
    private var appContext: Context? = null
    private var prefsLoaded = false

    private var token = ""
    private var plan = 0
    private var manual: Int? = null
    private var listening = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastSent = 0
    private var timedOut = false
    private var recorder: RepRecorder? = null

    private val timeout = Runnable {
        Log.d(TAG, "tope de serie alcanzado: se suelta el sensor")
        timedOut = true
        stopSensor()
    }
    private val send = Runnable { sendNow() }

    /** Lee el interruptor guardado. Barato y repetible. */
    fun load(context: Context) {
        appContext = context.applicationContext
        if (prefsLoaded) return
        prefsLoaded = true
        enabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)
    }

    fun setEnabled(context: Context, value: Boolean, state: WearState) {
        load(context)
        enabled = value
        // Al apagarlo, el móvil olvida lo que se le hubiera mandado de esta serie.
        if (!value && lastSent > 0) deliver(0)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY_ENABLED, value) }
        sync(context, state, mayStart = true)
    }

    /**
     * Pone el recuento de acuerdo con el [state] que acaba de llegar del móvil.
     *
     * Solo la pantalla arranca el sensor ([mayStart]); el listener de segundo plano se limita
     * a soltarlo cuando la serie ya no es la que se estaba contando, para que no se quede
     * encendido si la actividad no está para verlo.
     */
    fun sync(context: Context, state: WearState, mayStart: Boolean) {
        load(context)
        val wanted = enabled && state.active && state.countReps && state.setToken.isNotEmpty()
        if (!wanted) {
            end()
            return
        }
        if (state.setToken != token) {
            end()
            if (!mayStart) return
            token = state.setToken
            plan = state.planReps
            manual = null
            lastSent = 0
            timedOut = false
            counter.reset()
            recorder = RepRecorder.createIfDebug(context, state)
            startSensor(context)
        } else {
            plan = state.planReps
            // Misma serie y la pantalla ha vuelto (se había destruido la actividad): se sigue.
            if (mayStart && !listening && manual == null && !timedOut) startSensor(context)
        }
        refresh()
    }

    /** − / + en la pantalla: a partir de aquí el número es el del usuario y el sensor sobra. */
    fun adjust(delta: Int) {
        if (!ui.visible) return
        val from = if (ui.value > 0) ui.value else 0
        manual = (from + delta).coerceIn(1, RepChoice.MAX)
        stopSensor()
        refresh()
        scheduleSend()
    }

    /**
     * La orden de «Serie hecha» con lo que se ve en pantalla: `primary:12:<serie>`, o
     * `primary:0:<serie>` si lo que se ve es el plan. Sin recuento en marcha, `primary` a secas.
     */
    fun primaryCommand(): String {
        if (!ui.visible || token.isEmpty()) return CMD_PRIMARY
        handler.removeCallbacks(send)
        val shown = RepChoice.Shown(ui.value, ui.source)
        val value = RepChoice.toSend(shown)
        recorder?.logged = if (value > 0) value else plan
        Log.d(TAG, "orden: $CMD_PRIMARY:$value:$token")
        return "$CMD_PRIMARY:$value:$token"
    }

    /** La actividad se destruye: fuera sensor y wake lock. El recuento se queda por si vuelve. */
    fun release() {
        stopSensor()
    }

    /** La serie que se contaba ya no está en marcha: se suelta todo y se olvida. */
    private fun end() {
        stopSensor()
        handler.removeCallbacks(send)
        recorder?.let { it.finish(counter.count, plan) }
        recorder = null
        if (token.isNotEmpty()) Log.d(TAG, "serie $token: contadas=${counter.count} plan=$plan a mano=$manual")
        token = ""
        manual = null
        lastSent = 0
        if (ui.visible) ui = RepUi()
    }

    private fun startSensor(context: Context) {
        if (listening) return
        val app = context.applicationContext
        val manager = app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        listening = manager.registerListener(this, accelerometer, SAMPLING_US, MAX_LATENCY_US, handler)
        if (!listening) return
        // Con la muñeca bajada el reloj entra en ambiente y duerme la CPU: sin esto el sensor
        // dejaría de entregar justo mientras se hacen las repeticiones. Con tope, siempre.
        runCatching {
            val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gymplan:reps").apply {
                setReferenceCounted(false)
                acquire(MAX_SET_MS)
            }
        }
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, MAX_SET_MS)
    }

    private fun stopSensor() {
        handler.removeCallbacks(timeout)
        if (listening) {
            listening = false
            runCatching {
                (appContext?.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)?.unregisterListener(this)
            }
        }
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!listening || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        recorder?.add(event.timestamp, x, y, z)
        val before = counter.count
        if (counter.add(event.timestamp, x, y, z) != before) {
            refresh()
            scheduleSend()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun refresh() {
        val shown = RepChoice.resolve(counter.count, plan, manual)
        val next = RepUi(visible = true, value = shown.value, source = shown.source, counted = counter.count)
        if (next != ui) ui = next
    }

    private fun scheduleSend() {
        handler.removeCallbacks(send)
        handler.postDelayed(send, SEND_AFTER_MS)
    }

    /**
     * Manda al móvil lo que se ve, para que el campo de repeticiones de su pantalla lo lleve
     * si la serie se marca allí. Solo si ha cambiado desde lo último que se mandó.
     */
    private fun sendNow() {
        if (token.isEmpty() || !ui.visible) return
        val value = RepChoice.toSend(RepChoice.Shown(ui.value, ui.source))
        if (value == lastSent) return
        deliver(value)
    }

    private fun deliver(value: Int) {
        val context = appContext ?: return
        if (token.isEmpty()) return
        lastSent = value
        val payload = "$value:$token".toByteArray()
        runCatching {
            val messages = Wearable.getMessageClient(context)
            Wearable.getNodeClient(context).connectedNodes.addOnSuccessListener { nodes ->
                for (node in nodes) messages.sendMessage(node.id, PATH_REPS, payload)
            }
        }
    }

    internal fun isDebuggable(context: Context): Boolean =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
}
