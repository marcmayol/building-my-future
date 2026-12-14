package com.marc.gymplan100.wear.reps

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pasa por el contador las series grabadas con el reloj de verdad.
 *
 * La app de depuración del reloj deja un CSV por serie (ver `RepRecorder`). Se copian a
 * `wear/src/test/resources/grabaciones/` y este test dice cuánto cuenta el algoritmo en cada
 * una. Si a la primera línea se le añade `real=12` (las que se hicieron de verdad, contadas a
 * ojo), además falla cuando el contador se desvía más de una. Sin grabaciones no hace nada.
 */
class RepRecordingsTest {

    @Test
    fun las_series_grabadas_se_cuentan_bien() {
        val carpeta = File("src/test/resources/grabaciones")
        val archivos = carpeta.listFiles { f -> f.extension == "csv" }?.sortedBy { it.name }.orEmpty()
        val fallos = ArrayList<String>()
        for (archivo in archivos) {
            val counter = RepCounter()
            var real: Int? = null
            archivo.forEachLine { linea ->
                if (linea.startsWith("#")) {
                    Regex("""real=(\d+)""").find(linea)?.let { real = it.groupValues[1].toInt() }
                    return@forEachLine
                }
                val campos = linea.split(',')
                val t = campos.getOrNull(0)?.toLongOrNull() ?: return@forEachLine
                if (campos.size < 4) return@forEachLine
                counter.add(t, campos[1].toFloat(), campos[2].toFloat(), campos[3].toFloat())
            }
            println("${archivo.name}: contadas=${counter.count} real=${real ?: "?"}")
            val esperado = real
            if (esperado != null && kotlin.math.abs(esperado - counter.count) > 1) {
                fallos.add("${archivo.name}: contó ${counter.count} y eran $esperado")
            }
        }
        assertTrue(fallos.joinToString("\n"), fallos.isEmpty())
    }
}
