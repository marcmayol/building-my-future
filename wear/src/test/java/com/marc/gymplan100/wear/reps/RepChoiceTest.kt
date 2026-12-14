package com.marc.gymplan100.wear.reps

import com.marc.gymplan100.wear.reps.RepChoice.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepChoiceTest {

    @Test
    fun sin_contar_nada_se_apunta_lo_del_plan() {
        val shown = RepChoice.resolve(count = 0, plan = 10, manual = null)
        assertEquals(RepChoice.Shown(10, Source.PLAN), shown)
        assertEquals(0, RepChoice.toSend(shown))
    }

    @Test
    fun un_par_de_gestos_sueltos_no_pisan_el_plan() {
        // Prensa de piernas: la muñeca no se mueve y el sensor ve dos cosas raras.
        assertEquals(Source.PLAN, RepChoice.resolve(count = 2, plan = 12, manual = null).source)
        assertEquals(Source.PLAN, RepChoice.resolve(count = 40, plan = 12, manual = null).source)
    }

    @Test
    fun un_recuento_creible_se_apunta_tal_cual() {
        val shown = RepChoice.resolve(count = 9, plan = 10, manual = null)
        assertEquals(RepChoice.Shown(9, Source.COUNTED), shown)
        assertEquals(9, RepChoice.toSend(shown))
        // Quedarse a medias y pasarse también son creíbles.
        assertTrue(RepChoice.plausible(4, 10))
        assertTrue(RepChoice.plausible(22, 10))
        assertFalse(RepChoice.plausible(3, 10))
        assertFalse(RepChoice.plausible(23, 10))
    }

    @Test
    fun lo_puesto_a_mano_manda_sobre_todo() {
        val shown = RepChoice.resolve(count = 9, plan = 10, manual = 11)
        assertEquals(RepChoice.Shown(11, Source.MANUAL), shown)
        assertEquals(11, RepChoice.toSend(shown))
        assertEquals(1, RepChoice.resolve(count = 0, plan = 10, manual = 0).value)
        assertEquals(RepChoice.MAX, RepChoice.resolve(count = 0, plan = 10, manual = 500).value)
    }

    @Test
    fun sin_plan_se_cree_un_recuento_razonable() {
        assertEquals(Source.COUNTED, RepChoice.resolve(count = 8, plan = 0, manual = null).source)
        // Y sin plan ni recuento no hay número que enseñar.
        assertEquals(RepChoice.Shown(0, Source.PLAN), RepChoice.resolve(count = 0, plan = 0, manual = null))
    }

    @Test
    fun series_cortas_de_fuerza() {
        assertTrue(RepChoice.plausible(2, 5))
        assertTrue(RepChoice.plausible(5, 5))
        assertFalse(RepChoice.plausible(1, 5))
    }
}
