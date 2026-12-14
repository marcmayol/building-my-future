package com.marc.gymplan100.wear

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.marc.gymplan100.data.Contenido
import com.marc.gymplan100.data.ActiveSession
import com.marc.gymplan100.data.PlanData
import com.marc.gymplan100.data.ProgressRepository
import com.marc.gymplan100.R
import com.marc.gymplan100.data.SessionEngine
import com.marc.gymplan100.data.SessionPhase
import com.marc.gymplan100.data.parseReps
import com.marc.gymplan100.data.repsRangeFromScheme
import com.marc.gymplan100.ui.theme.AppLanguage
import com.marc.gymplan100.ui.theme.wrap
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Puente con el reloj (Wear OS / Google Pixel Watch).
 *
 * El móvil es el "cerebro": mantiene la lógica de la sesión, los temporizadores y las
 * notificaciones. El reloj es un "mando": muestra el ejercicio/serie actual y envía órdenes.
 *
 * - Móvil -> reloj: [publishState] escribe en la Data Layer un resumen de la sesión en curso
 *   (ya cocinado: nombre del ejercicio, nº de serie, etiqueta del botón, fin de la cuenta atrás).
 *   El reloj solo tiene que pintarlo, sin conocer el plan ni la lógica.
 * - Reloj -> móvil: el reloj envía un mensaje a [PATH_COMMAND] con uno de los [CMD_*]. Lo recibe
 *   [WearCommandListenerService], que aplica la transición con SessionEngine (igual que el botón
 *   "Saltar" de la notificación), aunque la app esté cerrada.
 *
 * Las constantes de paths/keys están duplicadas en el módulo :wear a propósito (no comparten
 * código). Si cambian aquí, hay que cambiarlas también allí.
 */
object WearBridge {

    const val PATH_STATE = "/gym/state"
    const val PATH_COMMAND = "/gym/command"
    /** Móvil -> reloj: "esta fase ha terminado", para que vibre en la muñeca. */
    const val PATH_ALERT = "/gym/alert"
    /**
     * Reloj -> móvil: lo que lleva contado en la serie en curso, como `repeticiones:serie`
     * (la serie es el [KEY_SET_TOKEN] que se le mandó). El reloj lo envía cuando el recuento
     * se para un par de segundos, no en cada repetición.
     */
    const val PATH_REPS = "/gym/reps"

    // --- Comandos que el reloj puede enviar ---
    /**
     * Acción principal contextual: terminar calentamiento / serie hecha / saltar descanso.
     *
     * Un reloj que cuenta repeticiones le añade lo que enseña en pantalla y para qué serie:
     * `primary:12:<serie>`. Con 0 dice «no me fío de lo contado, apunta lo del plan». Solo lo
     * manda a un móvil que publica [KEY_COUNT_REPS]; el de siempre, `primary` a secas, sigue
     * valiendo, y así un reloj viejo y un móvil nuevo (o al revés) se entienden igual.
     */
    const val CMD_PRIMARY = "primary"
    /** Cambiar de ejercicio (máquina ocupada): pospone el actual al final de la cola. */
    const val CMD_SWAP = "swap"
    /** Empezar el entrenamiento del siguiente día pendiente (cuando no hay sesión en curso). */
    const val CMD_START = "start"

    // --- Claves del estado publicado ---
    const val KEY_ACTIVE = "active"          // Boolean: hay una sesión en curso
    const val KEY_PHASE = "phase"            // String: nombre de SessionPhase
    const val KEY_EXERCISE = "exercise"      // String: nombre del ejercicio actual
    const val KEY_SET_NUMBER = "set"         // Int: nº de serie actual
    const val KEY_TOTAL_SETS = "total"       // Int: series totales del ejercicio
    const val KEY_PRIMARY_LABEL = "primary"  // String: etiqueta del botón principal ("" si no hay)
    const val KEY_CAN_SWAP = "can_swap"      // Boolean: se puede cambiar de ejercicio ahora
    const val KEY_SWAP_LABEL = "swap_label"  // String: etiqueta del botón de cambio de ejercicio
    const val KEY_END_TIME = "end_time"      // Long: fin de la cuenta atrás (epoch ms), 0 si no aplica
    const val KEY_START_TIME = "start_time"  // Long: inicio de la sesión (epoch ms), para el cronómetro libre
    const val KEY_PAUSED = "paused"          // Boolean: temporizador en pausa
    const val KEY_DAY = "day"                // Int: día del plan
    const val KEY_NEXT_DAY = "next_day"      // Int: siguiente día pendiente (para el botón "Empezar" sin sesión)
    // Las tres de abajo solo viajan cuando el reloj puede contar repeticiones. Un reloj viejo
    // no las lee; un reloj nuevo que no las recibe (móvil viejo) no cuenta y manda lo de siempre.
    const val KEY_COUNT_REPS = "count_reps"  // Boolean: serie con repeticiones en marcha, el reloj puede contarlas
    const val KEY_PLAN_REPS = "plan_reps"    // Int: las que apuntaría el móvil sin recuento (0 si no hay número)
    const val KEY_SET_TOKEN = "set_token"    // String: la serie en curso (ActiveSession.setToken)
    const val KEY_TS = "ts"                  // Long: marca de tiempo, fuerza la actualización del DataItem

    /**
     * Etiqueta del botón principal del reloj para cada fase (vacía si no hay acción). Es texto
     * que el reloj solo pinta, así que va en el idioma de la app ([textos] ya envuelto).
     */
    fun primaryLabel(textos: Context, phase: SessionPhase): String = when (phase) {
        SessionPhase.WARMUP -> textos.getString(R.string.ini_action_start_now)
        SessionPhase.WORKING -> textos.getString(R.string.ini_action_set_done)
        SessionPhase.TIMED_SET -> textos.getString(R.string.ini_action_set_done)
        SessionPhase.RESTING -> textos.getString(R.string.ini_action_skip_rest)
        else -> ""
    }

    /**
     * Publica el estado actual de la sesión en la Data Layer para que lo lea el reloj.
     * Si [session] es null, marca que no hay sesión activa (el reloj muestra "sin entreno").
     */
    fun publishState(context: Context, session: ActiveSession?, nextDay: Int = 0) {
        val app = context.applicationContext
        // En una cola de un solo hilo: para decirle al reloj cuántas repeticiones se apuntarían
        // sin recuento hay que leer el progreso, y eso no se hace en el hilo de la pantalla.
        // Un solo hilo mantiene el orden, que aquí importa: el último estado es el que vale.
        cola.execute { runCatching { publicar(app, session, nextDay) } }
    }

    private val cola = Executors.newSingleThreadExecutor()

    /** La serie en curso se cuenta por repeticiones y el reloj puede llevar la cuenta. */
    fun countsReps(session: ActiveSession): Boolean {
        if (session.phase != SessionPhase.WORKING || session.isRoutine) return false
        val exercise = session.exerciseAt(session.exerciseIndex) ?: return false
        return repsRangeFromScheme(exercise.scheme) != null
    }

    private fun publicar(context: Context, session: ActiveSession?, nextDay: Int) {
        val req = PutDataMapRequest.create(PATH_STATE)
        val map = req.dataMap
        map.putLong(KEY_TS, System.currentTimeMillis())

        if (session == null || session.phase == SessionPhase.FINISHED) {
            map.putBoolean(KEY_ACTIVE, false)
            // Sin sesión: el reloj muestra un botón para empezar el siguiente día pendiente.
            map.putInt(KEY_NEXT_DAY, nextDay)
        } else {
            val now = System.currentTimeMillis()
            // El reloj enseña estos textos tal cual: se mandan en el idioma elegido en la app.
            val textos = AppLanguage.wrap(context)
            // El ejercicio de hoy: si se cambió por otro, el reloj enseña el que se hace.
            val exercise = session.exerciseAt(session.exerciseIndex)
            // En cronómetro libre no se sigue el plan: el ejercicio y las series del día no
            // dicen nada (el reloj llegó a anunciar "Prensa de piernas · Serie 1 de 3" durante
            // un entreno libre). Ahí lo honesto es el nombre de la sesión y el tiempo corriendo.
            val libre = session.phase == SessionPhase.FREE
            val total = if (libre) 0 else exercise?.let { session.setsFor(it) } ?: 0

            map.putBoolean(KEY_ACTIVE, true)
            map.putString(KEY_PHASE, session.phase.name)
            map.putString(
                KEY_EXERCISE,
                if (libre) tituloLibre(textos, session)
                else exercise?.name?.let(Contenido::t) ?: textos.getString(R.string.ini_wear_workout)
            )
            map.putInt(KEY_SET_NUMBER, if (libre) 0 else session.setNumber)
            map.putInt(KEY_TOTAL_SETS, total)
            map.putLong(KEY_START_TIME, if (libre) session.startMillis else 0L)
            map.putString(KEY_PRIMARY_LABEL, primaryLabel(textos, session.phase))
            map.putInt(KEY_DAY, session.dayNumber)
            map.putBoolean(KEY_CAN_SWAP, canSwap(session))
            map.putString(KEY_SWAP_LABEL, swapLabel(textos, session))
            map.putBoolean(KEY_PAUSED, isPaused(session))
            map.putLong(KEY_END_TIME, endTimeMillis(session, now))
            if (countsReps(session)) {
                val conocidas = runCatching {
                    runBlocking { ProgressRepository(context).progress.first().exerciseReps }
                }.getOrDefault(emptyMap())
                map.putBoolean(KEY_COUNT_REPS, true)
                map.putInt(
                    KEY_PLAN_REPS,
                    parseReps(SessionEngine.repsForSet(session.withoutCountedReps(), conocidas)) ?: 0
                )
                map.putString(KEY_SET_TOKEN, session.setToken)
            }
        }

        runCatching {
            Wearable.getDataClient(context).putDataItem(req.asPutDataRequest().setUrgent())
        }
    }

    /**
     * Avisa al reloj de que la cuenta atrás ha terminado para que vibre en la muñeca.
     *
     * Va por mensaje y no por la Data Layer a propósito: un aviso es un evento puntual, no un
     * estado, y así llega aunque la app del reloj esté cerrada (la despierta su listener).
     * [kind] es uno de los `RestReminder.KIND_*`, para que el reloj elija el patrón.
     */
    fun sendAlert(context: Context, kind: Int) {
        val messageClient = Wearable.getMessageClient(context)
        val payload = byteArrayOf(kind.toByte())
        runCatching {
            Wearable.getNodeClient(context).connectedNodes.addOnSuccessListener { nodes ->
                for (node in nodes) {
                    messageClient.sendMessage(node.id, PATH_ALERT, payload)
                }
            }
        }
    }

    /** Cómo se llama en el reloj una sesión de cronómetro libre. */
    private fun tituloLibre(textos: Context, s: ActiveSession): String = textos.getString(
        when {
            s.extra -> R.string.ini_wear_free
            s.special -> R.string.ini_wear_special
            else -> R.string.ini_wear_workout
        }
    )

    /** Etiqueta del botón de cambio: tras un salto avisa de que se puede seguir saltando. */
    private fun swapLabel(textos: Context, s: ActiveSession): String = textos.getString(
        if (s.occupiedSkips > 0) R.string.ini_wear_busy_too else R.string.ini_wear_busy
    )

    private fun canSwap(s: ActiveSession): Boolean {
        if (s.phase != SessionPhase.WORKING) return false
        val order = s.order.ifEmpty {
            PlanData.dayByNumber(s.dayNumber)?.template?.exercises?.indices?.toList() ?: listOf(0)
        }
        val pos = order.indexOf(s.exerciseIndex)
        return pos in 0 until order.lastIndex
    }

    private fun isPaused(s: ActiveSession): Boolean = when (s.phase) {
        SessionPhase.WARMUP -> s.warmupPaused
        SessionPhase.TIMED_SET -> s.timedPaused
        else -> false
    }

    /** Instante (epoch ms) en que termina la cuenta atrás de la fase actual, o 0 si no aplica. */
    private fun endTimeMillis(s: ActiveSession, now: Long): Long = when (s.phase) {
        SessionPhase.WARMUP ->
            if (s.warmupPaused) 0L
            else now + (s.warmupTargetSeconds - s.warmupElapsed(now)).coerceAtLeast(0) * 1000L
        SessionPhase.TIMED_SET ->
            if (s.timedPaused) 0L
            else now + (s.timedTargetSeconds - s.timedElapsed(now)).coerceAtLeast(0) * 1000L
        SessionPhase.RESTING -> s.restStartMillis + s.restTargetSeconds * 1000L
        else -> 0L
    }
}
