package com.marc.gymplan100.wear.reps

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * El contador con señales inventadas. No sustituyen a una serie de verdad en la muñeca: fijan
 * lo que el algoritmo promete (cuenta un vaivén lento, no cuenta estar quieto ni un golpe
 * suelto) para que afinarlo con datos reales no rompa lo básico sin que se note.
 */
class RepCounterTest {

    private companion object {
        const val G = 9.81
    }

    /** Una señal: se le van añadiendo tramos y luego se le pasa entera al contador. */
    private class Signal(private val hz: Double = 25.0, seed: Long = 7, private val noise: Double = 0.08) {
        private val random = Random(seed)
        val samples = ArrayList<DoubleArray>()
        private var t = 0.0

        private fun put(x: Double, y: Double, z: Double) {
            samples.add(
                doubleArrayOf(
                    t,
                    x + random.nextGaussian() * noise,
                    y + random.nextGaussian() * noise,
                    z + random.nextGaussian() * noise
                )
            )
            t += 1.0 / hz
        }

        /** Muñeca quieta, con la gravedad inclinada [tilt] grados entre z y x. */
        fun still(seconds: Double, tilt: Double = 0.0) = apply {
            val a = tilt * PI / 180
            repeat((seconds * hz).toInt()) { put(G * sin(a), 0.0, G * cos(a)) }
        }

        /** Curl: la muñeca gira, y la gravedad pasa de un eje a otro en cada repetición. */
        fun curls(reps: Int, period: Double, swing: Double = 40.0, center: Double = 45.0) = apply {
            val n = (reps * period * hz).toInt()
            for (i in 0 until n) {
                val phase = 2 * PI * (i / hz) / period
                // Empieza y acaba abajo: (1 - cos) va de 0 a 2 y vuelve.
                val angle = (center - swing + swing * (1 - cos(phase))) * PI / 180
                put(G * sin(angle), 0.0, G * cos(angle))
            }
        }

        /** Press: la muñeca no gira; sube y baja, y lo que se ve es el empuje en un eje. */
        fun presses(reps: Int, period: Double, amplitude: Double = 1.5) = apply {
            val n = (reps * period * hz).toInt()
            for (i in 0 until n) {
                val phase = 2 * PI * (i / hz) / period
                put(0.3, amplitude * sin(phase), G)
            }
        }

        /**
         * Press con su forma de verdad: sube [up] s, aguanta [hold] s arriba, baja [down] s y
         * aguanta [rest] s abajo. [travel] son los metros de recorrido. La aceleración sale de
         * derivar dos veces una subida suave, así que no es una senoide: son dos empujones
         * cortos por tramo, con ratos de nada entre medias.
         */
        fun tempoPresses(reps: Int, up: Double, hold: Double, down: Double, rest: Double, travel: Double = 0.45) = apply {
            // Perfil de mínima sacudida: p(u) = 10u³ − 15u⁴ + 6u⁵, y su segunda derivada.
            fun accel(u: Double, seconds: Double) = travel * (60 * u - 180 * u * u + 120 * u * u * u) / (seconds * seconds)
            repeat(reps) {
                for (i in 0 until (up * hz).toInt()) put(0.3, accel(i / (up * hz), up), G)
                repeat((hold * hz).toInt()) { put(0.3, 0.0, G) }
                for (i in 0 until (down * hz).toInt()) put(0.3, -accel(i / (down * hz), down), G)
                repeat((rest * hz).toInt()) { put(0.3, 0.0, G) }
            }
        }

        /** Un golpe seco: dejar la barra, chocar la mano. */
        fun jolt(strength: Double = 18.0) = apply {
            repeat((0.08 * hz).toInt().coerceAtLeast(1)) { put(strength, strength * 0.5, G) }
        }

        /** Temblor rápido del esfuerzo encima de lo que haya (ya añadido). */
        fun withTremor(amplitude: Double = 0.8, frequency: Double = 9.0) = apply {
            for (s in samples) s[2] += amplitude * sin(2 * PI * frequency * s[0])
        }
    }

    private fun count(signal: Signal, counter: RepCounter = RepCounter()): Int {
        for (s in signal.samples) {
            counter.add((s[0] * 1e9).toLong(), s[1].toFloat(), s[2].toFloat(), s[3].toFloat())
        }
        return counter.count
    }

    private fun assertNear(expected: Int, actual: Int, tolerance: Int = 1) {
        assertTrue("esperaba $expected ± $tolerance y contó $actual", abs(expected - actual) <= tolerance)
    }

    @Test
    fun quieto_no_cuenta_nada() {
        assertEquals(0, count(Signal().still(90.0, tilt = 20.0)))
    }

    @Test
    fun cuenta_diez_curls_lentos() {
        assertEquals(10, count(Signal().still(3.0).curls(10, 2.5).still(4.0)))
    }

    @Test
    fun cuenta_doce_presses_con_ruido() {
        assertEquals(12, count(Signal(noise = 0.12).still(3.0).presses(12, 2.0).still(4.0)))
    }

    @Test
    fun cuenta_a_ritmos_distintos() {
        for (period in listOf(1.2, 2.0, 3.0, 4.0)) {
            val curls = count(Signal().still(3.0, tilt = 5.0).curls(8, period).still(4.0, tilt = 5.0))
            assertEquals("curls de $period s", 8, curls)
            val presses = count(Signal().still(3.0).presses(8, period, amplitude = 2.0).still(4.0))
            assertEquals("presses de $period s", 8, presses)
        }
    }

    @Test
    fun un_press_lento_y_corto_se_cuenta_con_margen() {
        // 4 s por repetición y poco recorrido: la aceleración apenas asoma. Es el caso límite.
        assertNear(8, count(Signal().still(3.0).presses(8, 4.0, amplitude = 0.7).still(4.0)))
    }

    @Test
    fun cuenta_presses_con_pausa_arriba_y_bajada_lenta() {
        // Subir en 1 s, aguantar 1 s, bajar en 2 s: los empujones van sueltos, no en senoide.
        assertEquals(10, count(Signal().still(3.0).tempoPresses(10, 1.0, 1.0, 2.0, 0.5).still(4.0)))
        // Bajada de 3 s: su aceleración no llega al umbral y cada repetición son solo los dos
        // empujones de la subida, con cinco segundos hasta la siguiente.
        assertEquals(10, count(Signal().still(3.0).tempoPresses(10, 1.5, 0.5, 3.0, 1.0).still(4.0)))
    }

    @Test
    fun las_repeticiones_de_un_segundo_pierden_como_mucho_una() {
        // El límite por abajo: a un segundo por repetición la primera vuelta se queda corta
        // (los filtros aún están arrancando) y se cuenta una de menos.
        assertNear(10, count(Signal().still(3.0).curls(10, 1.0).still(4.0)))
    }

    @Test
    fun golpes_sueltos_no_cuentan() {
        val signal = Signal().still(5.0)
        repeat(4) { signal.jolt().still(10.0) }
        assertEquals(0, count(signal))
    }

    @Test
    fun levantar_la_muñeca_para_mirar_el_reloj_no_cuenta() {
        // Dos cambios de postura que se quedan donde acaban: mirar el reloj y bajar el brazo.
        val signal = Signal().still(6.0, tilt = 0.0).still(6.0, tilt = 70.0).still(6.0, tilt = 0.0)
        assertEquals(0, count(signal))
    }

    @Test
    fun una_pausa_a_mitad_de_serie_no_pierde_lo_contado() {
        val signal = Signal().still(3.0).curls(5, 2.5).still(9.0).curls(5, 2.5).still(4.0)
        assertEquals(10, count(signal))
    }

    @Test
    fun coger_la_barra_y_soltarla_no_suma_mas_de_una() {
        // Brazo colgando, se coloca (cambio de postura), ocho repeticiones, golpe al dejar la
        // barra y muñeca arriba para mirar el reloj.
        val signal = Signal()
            .still(4.0, tilt = 80.0)
            .still(5.0, tilt = 5.0)
            .curls(8, 2.5)
            .jolt()
            .still(1.5, tilt = 5.0)
            .still(5.0, tilt = 60.0)
        assertNear(8, count(signal))
    }

    @Test
    fun el_temblor_del_esfuerzo_no_añade_repeticiones() {
        assertEquals(10, count(Signal().still(3.0).presses(10, 2.5, amplitude = 2.0).still(4.0).withTremor()))
    }

    @Test
    fun da_igual_a_cuantas_muestras_por_segundo_llegue() {
        for (hz in listOf(12.5, 25.0, 50.0, 100.0)) {
            assertEquals("a $hz Hz", 9, count(Signal(hz = hz).still(3.0).curls(9, 2.2).still(4.0)))
        }
    }

    @Test
    fun un_hueco_del_sensor_conserva_lo_contado() {
        val counter = RepCounter()
        val antes = Signal().still(3.0).curls(6, 2.5).still(2.0)
        assertEquals(6, count(antes, counter))
        // Medio minuto sin muestras (el sensor se soltó) y vuelve con cuatro más.
        val despues = Signal(seed = 11).still(2.0).curls(4, 2.5).still(4.0)
        for (s in despues.samples) {
            counter.add(((s[0] + 60.0) * 1e9).toLong(), s[1].toFloat(), s[2].toFloat(), s[3].toFloat())
        }
        assertEquals(10, counter.count)
    }

    @Test
    fun reset_vuelve_a_cero() {
        val counter = RepCounter()
        count(Signal().still(3.0).curls(5, 2.5).still(3.0), counter)
        assertTrue(counter.count > 0)
        counter.reset()
        assertEquals(0, counter.count)
        assertEquals(4, count(Signal().still(3.0).curls(4, 2.5).still(3.0), counter))
    }

    @Test
    fun el_recuento_nunca_baja() {
        val counter = RepCounter()
        val signal = Signal().still(3.0).curls(6, 2.0).jolt().still(8.0).presses(5, 2.5).still(3.0)
        var anterior = 0
        for (s in signal.samples) {
            val ahora = counter.add((s[0] * 1e9).toLong(), s[1].toFloat(), s[2].toFloat(), s[3].toFloat())
            assertTrue("bajó de $anterior a $ahora", ahora >= anterior)
            anterior = ahora
        }
    }

    @Test
    fun una_sola_repeticion_no_basta_para_contar() {
        // A propósito: un vaivén suelto no se distingue de un gesto. La serie de una sola
        // repetición se apunta con lo del plan.
        assertEquals(0, count(Signal().still(3.0).curls(1, 2.5).still(6.0)))
    }
}
