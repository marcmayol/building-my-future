package com.marc.gymplan100.wear.presentation

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Graba las muestras crudas de una serie para afinar el contador con datos de verdad.
 *
 * **Apagado salvo que se pida por adb.** La app de depuración graba siempre; la firmada (la
 * que de verdad lleva el reloj, porque una de depuración no se empareja con el móvil de
 * producción) solo si se le sube el nivel de log, sin recompilar nada:
 *
 *     adb -s <reloj> shell setprop log.tag.RepRecorder DEBUG     (dura hasta reiniciar el reloj)
 *
 * Deja un CSV por serie en la carpeta de la app, que se saca con
 * `adb -s <reloj> pull /sdcard/Android/data/<paquete>/files/reps`, y esos archivos se le dan
 * tal cual a `RepRecordingsTest`. Con el nivel en VERBOSE además vuelca las muestras a logcat
 * (líneas `R,t_ns,x,y,z`), por si el reloj no deja leer esa carpeta. Se guardan las últimas
 * [MAX_FILES] series y se borran las más viejas.
 */
class RepRecorder private constructor(
    private val folder: File,
    private val exercise: String,
    private val setNumber: Int
) {
    private var times = LongArray(4096)
    private var values = FloatArray(4096 * 3)
    private var size = 0

    /** Lo que se mandó apuntar al dar «Serie hecha» (0 si la serie se cerró desde el móvil). */
    var logged: Int = 0

    fun add(tNanos: Long, x: Float, y: Float, z: Float) {
        if (size >= MAX_SAMPLES) return
        if (size == times.size) {
            times = times.copyOf(size * 2)
            values = values.copyOf(size * 2 * 3)
        }
        times[size] = tNanos
        values[size * 3] = x
        values[size * 3 + 1] = y
        values[size * 3 + 2] = z
        size++
    }

    /** Escribe el archivo, en otro hilo: es disco y la serie ya ha terminado. */
    fun finish(counted: Int, plan: Int) {
        val n = size
        if (n < MIN_SAMPLES) return
        val t = times
        val v = values
        Thread {
            runCatching {
                folder.mkdirs()
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val slug = exercise.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40)
                val file = File(folder, "${stamp}_${slug}_s$setNumber.csv")
                file.bufferedWriter().use { out ->
                    out.write("# ejercicio=$exercise serie=$setNumber contadas=$counted apuntadas=$logged plan=$plan\n")
                    out.write("# t_ns,x,y,z\n")
                    for (i in 0 until n) {
                        out.write("${t[i]},${v[i * 3]},${v[i * 3 + 1]},${v[i * 3 + 2]}\n")
                    }
                }
                Log.d(TAG, "serie grabada: ${file.absolutePath} ($n muestras, contadas=$counted)")
                if (Log.isLoggable(TAG, Log.VERBOSE)) {
                    Log.v(TAG, "R,# ejercicio=$exercise serie=$setNumber contadas=$counted apuntadas=$logged plan=$plan")
                    for (i in 0 until n) Log.v(TAG, "R,${t[i]},${v[i * 3]},${v[i * 3 + 1]},${v[i * 3 + 2]}")
                }
                folder.listFiles { f -> f.extension == "csv" }
                    ?.sortedByDescending { it.name }
                    ?.drop(MAX_FILES)
                    ?.forEach { it.delete() }
            }.onFailure { Log.w(TAG, "no se pudo grabar la serie", it) }
        }.start()
    }

    companion object {
        private const val TAG = "RepRecorder"
        private const val MAX_FILES = 80

        /** Diez minutos a 50 Hz: más que el tope de una serie, por si el sensor entrega más rápido. */
        private const val MAX_SAMPLES = 30_000

        /** Menos de un par de segundos no es una serie: no merece archivo. */
        private const val MIN_SAMPLES = 50

        fun createIfDebug(context: Context, state: WearState): RepRecorder? {
            if (!RepTracker.isDebuggable(context) && !Log.isLoggable(TAG, Log.DEBUG)) return null
            val base = context.getExternalFilesDir(null) ?: context.filesDir
            return RepRecorder(File(base, "reps"), state.exercise, state.setNumber)
        }
    }
}
