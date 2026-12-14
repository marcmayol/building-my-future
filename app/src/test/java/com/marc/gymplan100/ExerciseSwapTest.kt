package com.marc.gymplan100

import com.marc.gymplan100.data.ActiveSession
import com.marc.gymplan100.data.CatalogEntry
import com.marc.gymplan100.data.CompletedSet
import com.marc.gymplan100.data.ExerciseCatalog
import com.marc.gymplan100.data.ExerciseGuides
import com.marc.gymplan100.data.ExerciseImages
import com.marc.gymplan100.data.MuscleTargets
import com.marc.gymplan100.data.PlanData
import com.marc.gymplan100.data.ProgressState
import com.marc.gymplan100.data.Progression
import com.marc.gymplan100.data.SessionEngine
import com.marc.gymplan100.data.SessionPhase
import com.marc.gymplan100.data.Statistics
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * Hacer otro ejercicio en lugar del del plan, y que quede apuntado como lo que fue.
 *
 * Primera crítica de un usuario (21-oct-2026): «no tengo pec deck en casa, tengo un banco; he
 * hecho aperturas planas, pero no lo he podido dejar reflejado. Me ha pasado lo mismo con las
 * dominadas con goma». La ficha le decía qué hacer, y luego la serie se apuntaba como pec deck.
 */
class ExerciseSwapTest {

    companion object {
        @BeforeClass @JvmStatic
        fun catalogo() {
            ExerciseCatalog.set(
                Json { ignoreUnknownKeys = true }.decodeFromString<List<CatalogEntry>>(
                    File("src/main/assets/catalogo.json").readText()
                )
            )
        }
    }

    // --- Las alternativas de las fichas, enlazadas al catálogo

    private fun match(texto: String) = ExerciseCatalog.matchAlternative(texto)?.nombre

    @Test fun `las del usuario, enlazadas a su ejercicio`() {
        assertEquals("Aperturas con mancuernas", match("Aperturas con mancuernas en banco."))
        assertEquals("Dominadas", match("Dominada asistida en máquina o con goma."))
        assertEquals("Aperturas en máquina (pec deck)", match("Pec deck o aperturas en máquina."))
    }

    @Test fun `la mas concreta gana a la generica`() {
        assertEquals("Press de banca con mancuernas", match("Press con mancuernas en banco plano."))
        assertEquals("Cruce de poleas", match("Cruce de poleas (cable crossover)."))
    }

    @Test fun `un consejo no es un ejercicio`() {
        assertNull(match("Hazlas sentado para más estabilidad."))
        assertNull(match("Más cerca de la pared si hoy cuesta."))
        assertNull(match(""))
    }

    @Test fun `todo el catalogo tiene dibujo y musculos`() {
        val sinMusculos = ExerciseCatalog.all.filter { MuscleTargets.forName(it.nombre) == null }.map { it.nombre }
        assertTrue("Sin músculos: $sinMusculos", sinMusculos.isEmpty())
        val sinDibujo = ExerciseCatalog.all.filterNot { e ->
            listOf("m", "f").all { g ->
                listOf("jpg", "webp").any { ext ->
                    File("../shared/src/commonMain/composeResources/drawable/ex_${e.slug.replace('-', '_')}_$g.$ext").exists()
                }
            }
        }.map { it.slug }
        assertTrue("Sin dibujo: $sinDibujo", sinDibujo.isEmpty())
        assertTrue(ExerciseImages.hasVisual("Aperturas con mancuernas"))
    }

    // --- La sesión y el registro

    /** Día del plan integrado con pec deck (el primero que lo tenga). */
    private val dia = PlanData.days.first { d -> d.template.exercises.any { it.name.startsWith("Pec deck") } }
    private val pecDeck = dia.template.exercises.indexOfFirst { it.name.startsWith("Pec deck") }
    private val nombrePlan = dia.template.exercises[pecDeck].name

    private fun sesion(swaps: Map<Int, String>) = ActiveSession(
        dayNumber = dia.number, startMillis = 0L, exerciseIndex = pecDeck,
        phase = SessionPhase.WORKING, order = dia.template.exercises.indices.toList(), swaps = swaps
    )

    @Test fun `la sesion trabaja con el ejercicio cambiado`() {
        val s = sesion(mapOf(pecDeck to "Aperturas con mancuernas"))
        assertEquals("Aperturas con mancuernas", s.exerciseAt(pecDeck)?.name)
        assertEquals(nombrePlan, s.planNameAt(pecDeck))
        // Sus kilos, no los de la máquina.
        val pesos = mapOf(nombrePlan to "45", "Aperturas con mancuernas" to "10")
        assertEquals("10", SessionEngine.weightForSet(s, pesos))
    }

    @Test fun `al cerrar el dia se apunta lo que fue y sus kilos van a su nombre`() {
        val sets = listOf(
            CompletedSet(pecDeck, 1, "10", reps = "12"),
            CompletedSet(pecDeck, 2, "12", reps = "10")
        )
        val antes = ProgressState(exerciseWeights = mapOf(nombrePlan to "45"))
        val despues = antes.withFinishedDay(dia.number, sets, mapOf(pecDeck to "Aperturas con mancuernas"))
        val log = despues.logs["${dia.number}-$pecDeck"]
        assertNotNull(log)
        assertEquals("Aperturas con mancuernas", log!!.doneAs)
        assertEquals("12", despues.exerciseWeights["Aperturas con mancuernas"])
        // El pec deck no se toca: no se ha subido a la máquina.
        assertEquals("45", despues.exerciseWeights[nombrePlan])
        // Y la historia y las gráficas lo leen como lo que fue.
        assertEquals(1, Progression.historyOf(despues, "Aperturas con mancuernas").size)
        assertTrue(Progression.historyOf(despues, nombrePlan).isEmpty())
        assertTrue("Aperturas con mancuernas" in Statistics.weightProgression(despues).keys)
    }

    @Test fun `sin cambio todo sigue como siempre`() {
        val sets = listOf(CompletedSet(pecDeck, 1, "40", reps = "12"))
        val despues = ProgressState().withFinishedDay(dia.number, sets)
        assertEquals("", despues.logs["${dia.number}-$pecDeck"]!!.doneAs)
        assertEquals("40", despues.exerciseWeights[nombrePlan])
    }

    @Test fun `un cambio recordado arranca puesto`() {
        val s = SessionEngine.startSession(dia.number, 0L, swaps = mapOf(pecDeck to "Aperturas con mancuernas"))
        assertEquals("Aperturas con mancuernas", s.exerciseAt(pecDeck)?.name)
    }

    // --- «Ejercicio alternativo»: lo que ofrece la hoja

    @Test fun `la hoja ofrece las alternativas de la ficha, sin repetidas ni la que ya haces`() {
        val deLaFicha = ExerciseGuides.forNameConCatalogo(nombrePlan)!!.alternatives
        val opciones = ExerciseCatalog.swapOptions(deLaFicha, nombrePlan)
        val conBoton = opciones.mapNotNull { it.second?.nombre }
        assertTrue("El pec deck no tiene ninguna alternativa que se pueda hacer", conBoton.isNotEmpty())
        assertEquals(conBoton.distinct(), conBoton)
        // Haciendo ya una de ellas, esa no se vuelve a ofrecer.
        val yaHecha = conBoton.first()
        assertFalse(yaHecha in ExerciseCatalog.swapOptions(deLaFicha, yaHecha).mapNotNull { it.second?.nombre })
    }

    @Test fun `un consejo se ofrece para leer, sin ejercicio detras`() {
        val opciones = ExerciseCatalog.swapOptions(
            listOf("Hazlas sentado para más estabilidad.", "Aperturas con mancuernas en banco.", "Aperturas con mancuernas."),
            "Otro"
        )
        assertEquals(listOf(null, "Aperturas con mancuernas"), opciones.map { it.second?.nombre })
    }

    // --- El cambio desde la ficha del día, antes de entrenar («no tengo esa máquina»)

    /** Otro día del plan que también lleva ese ejercicio. */
    private val otroDia = PlanData.days.first { d ->
        d.number != dia.number && d.template.exercises.any { it.name == nombrePlan }
    }
    private val pecDeckOtroDia = otroDia.template.exercises.indexOfFirst { it.name == nombrePlan }

    @Test fun `el cambio de un dia vale para la sesion de ese dia y no para los demas`() {
        val p = ProgressState().withDaySwap(dia.number, pecDeck, "Aperturas con mancuernas", remember = false)
        assertEquals(mapOf(pecDeck to "Aperturas con mancuernas"), p.swapsForDay(dia.number))
        assertTrue(p.swapsForDay(otroDia.number).isEmpty())
        assertTrue(p.exerciseSwaps.isEmpty())
        val s = SessionEngine.startSession(dia.number, 0L, swaps = p.swapsForDay(dia.number))
        assertEquals("Aperturas con mancuernas", s.exerciseAt(pecDeck)?.name)
        assertEquals(nombrePlan, s.planNameAt(pecDeck))
    }

    @Test fun `con recordarlo vale para todos los dias que lleven ese ejercicio`() {
        val p = ProgressState().withDaySwap(dia.number, pecDeck, "Aperturas con mancuernas", remember = true)
        assertEquals("Aperturas con mancuernas", p.swapsForDay(dia.number)[pecDeck])
        assertEquals("Aperturas con mancuernas", p.swapsForDay(otroDia.number)[pecDeckOtroDia])
        // Recordado: no hace falta, además, el apunte suelto de ese día.
        assertTrue(p.daySwaps.isEmpty())
    }

    @Test fun `el de un dia manda sobre el recordado, solo ese dia`() {
        val p = ProgressState(exerciseSwaps = mapOf(nombrePlan to "Aperturas con mancuernas"))
            .withDaySwap(dia.number, pecDeck, "Cruce de poleas", remember = false)
        assertEquals("Cruce de poleas", p.swapsForDay(dia.number)[pecDeck])
        assertEquals("Aperturas con mancuernas", p.swapsForDay(otroDia.number)[pecDeckOtroDia])
    }

    @Test fun `volver al del plan desde el dia quita el cambio y el recordado`() {
        val p = ProgressState(exerciseSwaps = mapOf(nombrePlan to "Aperturas con mancuernas"))
            .withDaySwap(dia.number, pecDeck, "Cruce de poleas", remember = false)
            .withDaySwap(dia.number, pecDeck, null, remember = false)
        assertTrue(p.swapsForDay(dia.number).isEmpty())
        assertTrue(p.swapsForDay(otroDia.number).isEmpty())
        // Elegir el propio ejercicio del plan es lo mismo que volver.
        val q = ProgressState().withDaySwap(dia.number, pecDeck, "Cruce de poleas", remember = true)
            .withDaySwap(dia.number, pecDeck, nombrePlan, remember = true)
        assertTrue(q.swapsForDay(dia.number).isEmpty())
        assertTrue(q.exerciseSwaps.isEmpty())
    }

    @Test fun `un indice que no existe no cambia nada`() {
        val p = ProgressState()
        assertTrue(p === p.withDaySwap(dia.number, 99, "Cruce de poleas", remember = true))
        assertTrue(p.swapsForDay(9999).isEmpty())
    }

    @Test fun `al cerrar el dia su cambio se apunta y deja de estar pendiente`() {
        val p = ProgressState()
            .withDaySwap(dia.number, pecDeck, "Aperturas con mancuernas", remember = false)
            .withDaySwap(otroDia.number, pecDeckOtroDia, "Cruce de poleas", remember = false)
        val s = SessionEngine.startSession(dia.number, 0L, swaps = p.swapsForDay(dia.number))
        val despues = p.withFinishedDay(dia.number, listOf(CompletedSet(pecDeck, 1, "10", reps = "12")), s.swaps)
        assertEquals("Aperturas con mancuernas", despues.logs["${dia.number}-$pecDeck"]!!.doneAs)
        assertEquals("10", despues.exerciseWeights["Aperturas con mancuernas"])
        assertTrue(despues.swapsForDay(dia.number).isEmpty())
        // El del otro día sigue esperando a su sesión.
        assertEquals("Cruce de poleas", despues.swapsForDay(otroDia.number)[pecDeckOtroDia])
    }

    @Test fun `volver a empezar el reto no arrastra los cambios de un dia, pero si los recordados`() {
        val p = ProgressState(completedDays = setOf(1), exerciseSwaps = mapOf(nombrePlan to "Cruce de poleas"))
            .withDaySwap(dia.number, pecDeck, "Aperturas con mancuernas", remember = false)
        val nuevo = p.startedOver(1L)
        assertTrue(nuevo.daySwaps.isEmpty())
        assertEquals("Cruce de poleas", nuevo.swapsForDay(dia.number)[pecDeck])
        assertTrue(p.restartedFromScratch(1L).daySwaps.isEmpty())
        assertTrue(p.restartedDays(setOf(dia.number), 1L).daySwaps.isEmpty())
    }

    @Test fun `el progreso guardado antes de esto se sigue leyendo`() {
        val json = Json { ignoreUnknownKeys = true }
        val viejo = json.decodeFromString<ProgressState>("""{"exerciseSwaps":{"$nombrePlan":"Cruce de poleas"}}""")
        assertTrue(viejo.daySwaps.isEmpty())
        assertEquals("Cruce de poleas", viejo.swapsForDay(dia.number)[pecDeck])
        val ida = viejo.withDaySwap(dia.number, pecDeck, "Aperturas con mancuernas", remember = false)
        assertEquals(ida, json.decodeFromString<ProgressState>(json.encodeToString(ProgressState.serializer(), ida)))
    }

    // --- Apuntar a mano en la ficha del día con un cambio puesto

    @Test fun `lo apuntado a mano con un cambio puesto es de ese ejercicio`() {
        val p = ProgressState().withDaySwap(dia.number, pecDeck, "Aperturas con mancuernas", remember = false)
        val log = p.logForHandEntry(dia.number, pecDeck)
        assertEquals("Aperturas con mancuernas", log.doneAs)
        assertEquals("Aperturas con mancuernas", log.nameFor(nombrePlan))
        // Sin cambio, el del plan, como siempre.
        assertEquals(nombrePlan, ProgressState().logForHandEntry(dia.number, pecDeck).nameFor(nombrePlan))
        // Y el recordado cuenta igual que el de un día.
        val q = ProgressState(exerciseSwaps = mapOf(nombrePlan to "Cruce de poleas"))
        assertEquals("Cruce de poleas", q.logForHandEntry(otroDia.number, pecDeckOtroDia).doneAs)
    }

    @Test fun `lo que ya estaba apuntado no cambia de ejercicio por poner un cambio despues`() {
        val clave = "${dia.number}-$pecDeck"
        val hecho = ProgressState(logs = mapOf(clave to com.marc.gymplan100.data.ExerciseLog(weight = "45", done = true)))
            .withDaySwap(dia.number, pecDeck, "Aperturas con mancuernas", remember = false)
        assertEquals("", hecho.logForHandEntry(dia.number, pecDeck).doneAs)
        // Un registro vacío (se escribió y se borró) sí sigue al cambio que haya ahora.
        val vacio = ProgressState(logs = mapOf(clave to com.marc.gymplan100.data.ExerciseLog(doneAs = "Cruce de poleas")))
        assertEquals("", vacio.logForHandEntry(dia.number, pecDeck).doneAs)
    }

    // --- El cambio en la sesión en marcha

    @Test fun `cambiar a uno de peso corporal deja de pedir kilos, y al reves`() {
        val s = sesion(mapOf(pecDeck to "Flexiones"))
        assertTrue(s.exerciseAt(pecDeck)!!.withoutWeight)
        assertEquals("", SessionEngine.weightForSet(s, mapOf("Flexiones" to "20", nombrePlan to "45")))
        // Uno con carga sigue pidiéndolos, y uno que la app no conoce se queda como el del plan.
        assertFalse(sesion(mapOf(pecDeck to "Aperturas con mancuernas")).exerciseAt(pecDeck)!!.withoutWeight)
        assertFalse(sesion(mapOf(pecDeck to "Un invento mío")).exerciseAt(pecDeck)!!.withoutWeight)
        // Al revés: uno de peso corporal del plan cambiado por una máquina.
        val conCuerpo = PlanData.days.firstNotNullOfOrNull { d ->
            d.template.exercises.indexOfFirst {
                it.kind == com.marc.gymplan100.data.ExerciseKind.BODYWEIGHT &&
                    !com.marc.gymplan100.data.isBodyweightScheme(it.scheme)
            }.takeIf { it >= 0 }?.let { d to it }
        }
        assertNotNull(conCuerpo)
        val (d, i) = conCuerpo!!
        val t = ActiveSession(dayNumber = d.number, startMillis = 0L, exerciseIndex = i,
            phase = SessionPhase.WORKING, swaps = mapOf(i to "Aperturas en máquina (pec deck)"))
        assertTrue(d.template.exercises[i].withoutWeight)
        assertFalse(t.exerciseAt(i)!!.withoutWeight)
    }

    @Test fun `cambiar en la sesion limpia lo preparado para la otra maquina`() {
        val s = sesion(emptyMap()).copy(plannedWeight = "45", currentReps = "12")
            .withSwap(pecDeck, " Aperturas con mancuernas ")
        assertEquals("Aperturas con mancuernas", s.exerciseAt(pecDeck)?.name)
        assertEquals("", s.plannedWeight)
        assertEquals("", s.currentReps)
        // De vuelta al del plan, con null o con su propio nombre.
        assertTrue(s.withSwap(pecDeck, null).swaps.isEmpty())
        assertTrue(s.withSwap(pecDeck, nombrePlan).swaps.isEmpty())
        assertTrue(s === s.withSwap(99, "Cruce de poleas"))
    }
}
