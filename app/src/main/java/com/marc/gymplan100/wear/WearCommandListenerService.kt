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

/**
 * Recibe las órdenes que el reloj (Pixel Watch) envía a [WearBridge.PATH_COMMAND] y las aplica
 * sobre la sesión en curso, aunque la app del móvil esté cerrada (el sistema arranca este
 * servicio al llegar el mensaje).
 *
 * Replica el patrón de SkipActionReceiver: lee la sesión activa del repositorio, aplica la
 * transición pura de SessionEngine, la guarda y reprograma la alarma/notificación. Después
 * vuelve a publicar el estado para que el reloj se refresque.
 */
class WearCommandListenerService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WearBridge.PATH_COMMAND) return
        val command = String(event.data)
        val appContext = applicationContext

        CoroutineScope(Dispatchers.IO).launch {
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
                    // Las repeticiones se resuelven igual: desde la muñeca no se pueden
                    // escribir, así que se apunta lo que el móvil tenía preparado para la serie.
                    SessionPhase.WORKING -> {
                        val progreso = repo.progress.first()
                        SessionEngine.completeSet(
                            session,
                            SessionEngine.weightForSet(session, progreso.exerciseWeights),
                            now,
                            SessionEngine.repsForSet(session, progreso.exerciseReps),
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
        }
    }
}
