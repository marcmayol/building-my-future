package com.marc.gymplan100.wear

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.marc.gymplan100.data.FreeSessionEngine
import com.marc.gymplan100.data.FreeStep
import com.marc.gymplan100.data.ProgressRepository
import com.marc.gymplan100.data.SessionEngine
import com.marc.gymplan100.data.SessionPhase
import com.marc.gymplan100.notify.RestReminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Recibe las órdenes que el reloj (Pixel Watch) envía a [WearBridge.PATH_COMMAND] y las aplica
 * sobre la sesión en curso, aunque la app del móvil esté cerrada (el sistema arranca este
 * servicio al llegar el mensaje).
 *
 * Replica el patrón de SkipActionReceiver: lee la sesión activa del repositorio, aplica la
 * transición pura de SessionEngine, la guarda y reprograma la alarma/notificación. Después
 * vuelve a publicar el estado para que el reloj se refresque.
 *
 * También recibe en [WearBridge.PATH_REPS] lo que el reloj va contando en la serie, y lo deja
 * apuntado en la sesión para que, si la serie se marca en el móvil, lleve ese número.
 */
class WearCommandListenerService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        val appContext = applicationContext
        if (event.path == WearBridge.PATH_REPS) {
            val (reps, serie) = parseReps(String(event.data)) ?: return
            CoroutineScope(Dispatchers.IO).launch {
                // Lee y escribe en una sola transacción: este mensaje llega cuando quiere, y
                // cruzado con un «Serie hecha» no puede devolver la sesión a como estaba.
                ProgressRepository(appContext).updateActiveSession {
                    SessionEngine.applyWatchReps(it, reps, serie)
                }
            }
            return
        }
        if (event.path != WearBridge.PATH_COMMAND) return
        // `primary`, o `primary:12:<serie>` si el reloj ha contado las repeticiones.
        val partes = String(event.data).split(':', limit = 3)
        val command = partes[0]
        val repsDelReloj = partes.getOrNull(1)?.toIntOrNull()
        val serieDelReloj = partes.getOrNull(2).orEmpty()

        CoroutineScope(Dispatchers.IO).launch { turno.withLock {
            val repo = ProgressRepository(appContext)
            val now = System.currentTimeMillis()

            // Empezar entreno desde el reloj: crea la sesión del siguiente día pendiente. Marca
            // watchControlled para que, al finalizar, el móvil no estime calorías (las pone el pulso).
            if (command == WearBridge.CMD_START) {
                if (repo.activeSession.first() != null) return@launch // ya hay una en curso
                val progreso = repo.progress.first()
                val day = SessionEngine.nextDay(progreso.completedDays)
                // Con los cambios de ejercicio ya puestos, igual que al empezar desde el móvil.
                val session = SessionEngine.startSession(
                    day, now, watchControlled = true, swaps = progreso.swapsForDay(day)
                )
                repo.saveActiveSession(session)
                RestReminder.syncForSession(appContext, session)
                WearBridge.publishState(appContext, session)
                return@launch
            }

            val session = repo.activeSession.first() ?: run {
                // Sin sesión: refresca el reloj con el siguiente día pendiente por si se desincronizó.
                WearBridge.publishState(
                    appContext, null,
                    nextDay = SessionEngine.nextDay(repo.progress.first().completedDays)
                )
                return@launch
            }

            val next = when (command) {
                WearBridge.CMD_PRIMARY -> when (session.phase) {
                    SessionPhase.WARMUP -> SessionEngine.endWarmup(session)
                    // La serie se apunta con el peso que el móvil tenía preparado para ella
                    // (el mismo que enseña su pantalla). Antes iba vacío, y marcar desde la
                    // muñeca borraba los kilos recién escritos: la serie quedaba sin peso, el
                    // día salía con un guion en Resultados y "Mis pesos" seguía con el de antes.
                    // Las repeticiones: las que el reloj enseñaba al pulsar, si ha contado y la
                    // orden es de esta serie; si dice 0 (no se fía de lo contado), lo que el
                    // móvil tenía preparado sin recuento; y un reloj que no cuenta, lo de siempre.
                    SessionPhase.WORKING -> {
                        val progreso = repo.progress.first()
                        val deEstaSerie = repsDelReloj != null && serieDelReloj == session.setToken &&
                            WearBridge.countsReps(session)
                        val reps = when {
                            deEstaSerie && (repsDelReloj ?: 0) in 1..SessionEngine.MAX_WATCH_REPS ->
                                (repsDelReloj ?: 0).toString()
                            deEstaSerie ->
                                SessionEngine.repsForSet(session.withoutCountedReps(), progreso.exerciseReps)
                            else -> SessionEngine.repsForSet(session, progreso.exerciseReps)
                        }
                        SessionEngine.completeSet(
                            session,
                            SessionEngine.weightForSet(session, progreso.exerciseWeights),
                            now,
                            reps,
                            yourRests = progreso.yourRests,
                            restBase = repo.profile.first().restBase
                        )
                    }
                    // Una serie por tiempo (planchas) no lleva kilos.
                    SessionPhase.TIMED_SET -> SessionEngine.completeSet(
                        session, "", now, yourRests = repo.progress.first().yourRests,
                        restBase = repo.profile.first().restBase
                    )
                    SessionPhase.RESTING -> SessionEngine.endRest(session, now)
                    // El libre guiado: lo mismo que su botón grande en el móvil. Qué ejercicio
                    // era se pregunta en el móvil, que es donde se puede escribir.
                    SessionPhase.FREE -> when (session.freeStep) {
                        FreeStep.WARMUP -> FreeSessionEngine.endWarmup(session)
                        FreeStep.REST -> FreeSessionEngine.endRest(session)
                        FreeStep.WORK -> {
                            val progreso = repo.progress.first()
                            FreeSessionEngine.setDone(
                                session, now, repo.profile.first().restBase, progreso.yourRests,
                                progreso.exerciseWeights, progreso.exerciseReps
                            )
                        }
                    }
                    else -> session
                }
                WearBridge.CMD_SWAP -> SessionEngine.skipExercise(session)
                else -> session
            }

            // Cualquier orden desde el reloj confirma que se está usando: marca la sesión para
            // que el cálculo de calorías al finalizar sea automático (sin estimación).
            val marked = if (next.watchControlled) next else next.copy(watchControlled = true)

            if (marked !== session) {
                repo.saveActiveSession(marked)
                RestReminder.syncForSession(appContext, marked)
            }
            // Refresca el reloj con el estado resultante (haya cambiado o no).
            WearBridge.publishState(appContext, marked)
        } }
    }

    /** `12:<serie>` -> (12, serie). Null si no se entiende. */
    private fun parseReps(texto: String): Pair<Int, String>? {
        val partes = texto.split(':', limit = 2)
        val reps = partes[0].toIntOrNull() ?: return null
        val serie = partes.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        return reps to serie
    }

    private companion object {
        /** Las órdenes del reloj, de una en una: cada una lee la sesión, la cambia y la guarda. */
        val turno = Mutex()
    }
}
