package com.marc.gymplan100

import com.marc.gymplan100.data.Achievements
import com.marc.gymplan100.data.ExerciseLog
import com.marc.gymplan100.data.PlanData
import com.marc.gymplan100.data.ProgressState
import com.marc.gymplan100.data.SessionRecord
import com.marc.gymplan100.data.Statistics
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Volver a empezar el reto a medias (tras un viaje o un parón): el reto vuelve al día 1, pero
 * lo hecho no se pierde. Es el caso de 63 días hechos, un mes fuera y ganas de arrancar de cero.
 */
class StartOverTest {

    private val dia = 24L * 60 * 60 * 1000
    private val utc = TimeZone.UTC

    private val a63 = ProgressState(
        completedDays = (1..63).toSet(),
        logs = mapOf("1-0" to ExerciseLog(weight = "40", done = true)),
        exerciseWeights = mapOf("Prensa de piernas" to "80"),
        startedAt = 1_000L
    )

    @Test fun `el reto vuelve al dia 1 y los dias hechos se guardan como intento`() {
        val nuevo = a63.startedOver(now = 90 * dia)
        assertTrue(nuevo.completedDays.isEmpty())
        assertTrue(nuevo.logs.isEmpty())
        assertEquals(90 * dia, nuevo.startedAt)
        assertEquals(1, nuevo.pastAttempts.size)
        val intento = nuevo.pastAttempts.single()
        assertEquals((1..63).toSet(), intento.completedDays)
        assertEquals("40", intento.logs["1-0"]?.weight)
        assertEquals(1_000L, intento.startedAt)
        assertEquals(90 * dia, intento.endedAt)
        assertFalse(intento.finished)
    }

    @Test fun `reiniciar a medias no cuenta como vuelta terminada`() {
        val nuevo = a63.startedOver(now = 90 * dia)
        assertEquals(0, nuevo.rounds)
        assertFalse(nuevo.everFinished)
        assertTrue(nuevo.hasSeveralAttempts)
    }

    @Test fun `los pesos aprendidos se quedan`() {
        assertEquals(mapOf("Prensa de piernas" to "80"), a63.startedOver(90 * dia).exerciseWeights)
    }

    @Test fun `reiniciar sin dias hechos no deja un intento vacio`() {
        val nuevo = ProgressState(startedAt = 5L).startedOver(now = 10L)
        assertTrue(nuevo.pastAttempts.isEmpty())
        assertFalse(nuevo.hasSeveralAttempts)
    }

    @Test fun `repetir un plan terminado tambien guarda el intento`() {
        val terminado = ProgressState(completedDays = (1..12).toSet(), startedAt = 1L, finishedAt = 9L)
        val nuevo = terminado.restartedFromScratch(now = 20L)
        assertTrue(nuevo.pastAttempts.single().finished)
    }

    @Test fun `con un solo reto no hay dias de gimnasio aparte`() {
        assertFalse(a63.hasSeveralAttempts)
    }

    @Test fun `los logros ganados no se pierden al volver a empezar`() {
        val antes = Achievements.unlockedIds(a63)
        val despues = Achievements.unlockedIds(a63.startedOver(90 * dia))
        assertEquals(antes, despues)
        assertTrue("first" in despues)
    }

    @Test fun `un logro ya ganado no se vuelve a celebrar en el intento nuevo`() {
        val nuevo = a63.startedOver(90 * dia)
        val conDia1 = nuevo.copy(completedDays = setOf(1))
        assertTrue(Achievements.newlyUnlocked(nuevo, conDia1).none { it.id == "first" })
    }

    @Test fun `los dias de gimnasio suman todos los intentos`() {
        // 63 días marcados a mano en el primer intento (sin entreno guardado) y, tras volver a
        // empezar, 2 días guiados y un extra en otra fecha.
        val nuevo = a63.startedOver(now = 100 * dia).copy(completedDays = setOf(1, 2))
        val history = listOf(
            sesion(dayNumber = 1, en = 101 * dia),
            sesion(dayNumber = 2, en = 102 * dia),
            sesion(dayNumber = 3, en = 103 * dia, extra = true)
        )
        assertEquals(63 + 3, Statistics.gymDays(nuevo, history, utc))
    }

    @Test fun `un entreno del intento anterior no cuenta dos veces`() {
        // El día 1 del primer intento se hizo guiado: cuenta por su fecha, no además a mano.
        val nuevo = ProgressState(completedDays = setOf(1), startedAt = 1L)
            .startedOver(now = 50 * dia)
        val history = listOf(sesion(dayNumber = 1, en = 2 * dia))
        assertEquals(1, Statistics.gymDays(nuevo, history, utc))
    }

    @Test fun `dias desde el ultimo entreno`() {
        val history = listOf(sesion(1, en = 0L), sesion(2, en = 10 * dia))
        val hoy = LocalDate(1970, 1, 31)
        assertEquals(20, Statistics.daysSinceLastWorkout(history, utc, hoy))
        assertNull(Statistics.daysSinceLastWorkout(emptyList(), utc, hoy))
    }

    private fun sesion(dayNumber: Int, en: Long, extra: Boolean = false) = SessionRecord(
        dayNumber = dayNumber,
        startMillis = en - 3_600_000L,
        endMillis = en,
        totalSets = 10,
        totalRestSeconds = 600,
        extra = extra
    )

    init {
        // El plan de serie (100 días): los logros y los días válidos se miden sobre él.
        assertEquals(100, PlanData.TOTAL_DAYS)
    }
}
