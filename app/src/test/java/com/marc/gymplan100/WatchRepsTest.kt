package com.marc.gymplan100

import com.marc.gymplan100.data.ActiveSession
import com.marc.gymplan100.data.PlanData
import com.marc.gymplan100.data.SessionEngine
import com.marc.gymplan100.data.SessionPhase
import com.marc.gymplan100.data.defaultRepsFromScheme
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Las repeticiones que cuenta el reloj.
 *
 * El recuento viaja con la serie para la que era. Llega cuando quiere (un mensaje suelto, a
 * veces tarde), así que lo que hay que garantizar es que nunca se cuela en otra serie y que
 * quien no lo recibe (un reloj viejo, un ejercicio sin repeticiones) sigue como estaba.
 */
class WatchRepsTest {

    private val dia = PlanData.days.first { d ->
        d.template.exercises.any { it.name == "Prensa de piernas" }
    }
    private val prensa = dia.template.exercises.indexOfFirst { it.name == "Prensa de piernas" }
    private val plancha = dia.template.exercises.indexOfFirst { it.name == "Plancha" }

    private fun sesion(exerciseIndex: Int = prensa, currentReps: String = "") = ActiveSession(
        dayNumber = dia.number,
        startMillis = 0L,
        exerciseIndex = exerciseIndex,
        phase = SessionPhase.WORKING,
        currentReps = currentReps,
        order = dia.template.exercises.indices.toList()
    )

    @Test
    fun `lo contado en esta serie es lo que se apunta`() {
        val s = sesion(currentReps = "10")
        val contada = SessionEngine.applyWatchReps(s, 9, s.setToken)
        assertEquals("9", contada.countedReps)
        assertEquals("9", SessionEngine.repsForSet(contada, emptyMap()))
        // Y sin el recuento, lo de antes.
        assertEquals("10", SessionEngine.repsForSet(contada.withoutCountedReps(), emptyMap()))
    }

    @Test
    fun `un recuento de otra serie no se apunta`() {
        val s = sesion()
        assertSame(s, SessionEngine.applyWatchReps(s, 9, "otra.serie"))
    }

    @Test
    fun `el recuento no pasa a la serie siguiente`() {
        val s = sesion()
        val contada = SessionEngine.applyWatchReps(s, 9, s.setToken)
        val descanso = SessionEngine.completeSet(contada, "40", 1_000L, "9")
        val siguiente = SessionEngine.endRest(descanso, 2_000L)
        assertEquals(SessionPhase.WORKING, siguiente.phase)
        assertNotEquals(s.setToken, siguiente.setToken)
        assertEquals("", siguiente.countedReps)
        // Lo que sí pasa es lo que se hizo en la anterior, por la cascada de siempre.
        assertEquals("9", SessionEngine.repsForSet(siguiente, emptyMap()))
    }

    @Test
    fun `un cero retira el recuento y vuelve a mandar el plan`() {
        val s = sesion()
        val contada = SessionEngine.applyWatchReps(s, 9, s.setToken)
        val retirada = SessionEngine.applyWatchReps(contada, 0, s.setToken)
        assertEquals("", retirada.countedReps)
        val exercise = s.exerciseAt(prensa)!!
        assertEquals(defaultRepsFromScheme(exercise.scheme), SessionEngine.repsForSet(retirada, emptyMap()))
    }

    @Test
    fun `un numero disparatado no se cree`() {
        val s = sesion()
        assertEquals("", SessionEngine.applyWatchReps(s, 500, s.setToken).countedReps)
        assertEquals("", SessionEngine.applyWatchReps(s, -3, s.setToken).countedReps)
    }

    @Test
    fun `fuera de la serie no se apunta nada`() {
        val descansando = sesion().copy(phase = SessionPhase.RESTING)
        assertSame(descansando, SessionEngine.applyWatchReps(descansando, 9, descansando.setToken))
        // Una plancha va por segundos: ahí no hay repeticiones que contar.
        val enPlancha = sesion(exerciseIndex = plancha)
        assertSame(enPlancha, SessionEngine.applyWatchReps(enPlancha, 9, enPlancha.setToken))
    }

    @Test
    fun `repetir el mismo recuento no cambia la sesion`() {
        val s = sesion()
        val contada = SessionEngine.applyWatchReps(s, 9, s.setToken)
        assertSame(contada, SessionEngine.applyWatchReps(contada, 9, s.setToken))
    }

    @Test
    fun `cambiar el ejercicio a media serie deja atras el recuento`() {
        val s = sesion()
        val contada = SessionEngine.applyWatchReps(s, 9, s.setToken)
        val cambiada = contada.copy(swaps = mapOf(prensa to "Sentadilla búlgara"))
        assertEquals("", cambiada.countedReps)
    }

    @Test
    fun `una sesion guardada antes de esta version se lee igual`() {
        val json = Json { ignoreUnknownKeys = true }
        val vieja = json.decodeFromString<ActiveSession>("""{"dayNumber":${dia.number},"startMillis":0}""")
        assertEquals("", vieja.watchReps)
        assertEquals("", vieja.countedReps)
    }
}
