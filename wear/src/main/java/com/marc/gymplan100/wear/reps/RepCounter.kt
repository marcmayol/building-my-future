package com.marc.gymplan100.wear.reps

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Cuenta repeticiones de fuerza a partir del acelerómetro de la muñeca.
 *
 * No sabe nada de Android: recibe muestras (instante y los tres ejes en m/s², con la gravedad
 * dentro, tal como las da `TYPE_ACCELEROMETER`) y lleva la cuenta. Así se prueba en la JVM con
 * señales inventadas y con series grabadas de verdad.
 *
 * Cómo cuenta:
 *
 * 1. **Paso bajo** ([Config.lowPassSeconds]): quita el temblor del esfuerzo y los golpes. Una
 *    repetición de fuerza dura entre uno y varios segundos; lo que va más rápido no lo es.
 * 2. **Línea base** ([Config.baselineSeconds]): a cada eje se le resta su media lenta. No se
 *    «quita la gravedad» a propósito: en un curl la muñeca gira y lo que más se mueve es
 *    justo la gravedad repartiéndose entre los ejes. Restar la media lenta deja pasar tanto
 *    ese giro como el empuje de un press, y convierte un cambio de postura (coger la barra,
 *    levantar la muñeca para mirar el reloj) en un solo lóbulo que se apaga, sin rebote.
 * 3. **Componente dominante** ([Config.axisSeconds]): los tres ejes se proyectan sobre la
 *    dirección en la que más se mueve la muñeca (la primera componente principal, estimada
 *    sobre la marcha). El reloj puede ir girado de cualquier forma.
 * 4. **Lóbulos con histéresis**: la señal tiene que pasar de un umbral a un lado y luego del
 *    mismo umbral al otro. Cada repetición son dos lóbulos (ida y vuelta).
 * 5. **Trenes**: los lóbulos seguidos forman un tren. Solo cuenta el tren que llega a
 *    [Config.minLobes] lóbulos parecidos entre sí, así que un gesto suelto no suma. Una pausa
 *    a mitad de serie cierra el tren y abre otro; lo ya contado se conserva.
 *
 * Es una primera versión afinada con señales sintéticas. Los números de [Config] son los que
 * hay que mover cuando se pruebe con series reales.
 */
class RepCounter(private val cfg: Config = Config()) {

    /** Todo lo que se puede afinar. Tiempos en segundos, aceleraciones en m/s². */
    data class Config(
        /** Constante del paso bajo (dos polos iguales). Más alta: más suave y más retraso. */
        val lowPassSeconds: Double = 0.12,
        /** Constante de la línea base. Más alta: aguanta repeticiones más lentas, tarda más en olvidar un cambio de postura. */
        val baselineSeconds: Double = 1.5,
        /** Memoria con la que se estima la dirección dominante del movimiento. */
        val axisSeconds: Double = 3.0,
        /** Umbral mínimo de la histéresis. Por debajo, el movimiento se toma por ruido. */
        val minAmplitude: Double = 0.35,
        /** El umbral sube hasta esta fracción de la amplitud típica del tren en curso. */
        val relativeThreshold: Double = 0.25,
        /** Un lóbulo más corto que esto es una sacudida, no media repetición. */
        val minHalfSeconds: Double = 0.18,
        /** Más tiempo que este entre dos lóbulos y el tren se da por terminado. */
        val maxHalfSeconds: Double = 6.0,
        /** Lóbulos que necesita un tren para empezar a contar (4 = dos repeticiones). */
        val minLobes: Int = 4,
        /** Un lóbulo cuenta si su pico está entre estas dos fracciones del pico mediano del tren. */
        val similarLow: Double = 0.3,
        val similarHigh: Double = 3.0,
        /** Un hueco mayor entre muestras reinicia los filtros (el sensor estuvo parado). */
        val gapSeconds: Double = 1.0
    )

    private class Lobe(val start: Double, val sign: Int, var peak: Double)

    /** Repeticiones contadas hasta ahora. Nunca baja. */
    var count: Int = 0
        private set

    private var started = false
    private var lastT = 0.0
    private val lp1 = DoubleArray(3)
    private val lp2 = DoubleArray(3)
    private val base = DoubleArray(3)

    // Covarianza de la señal filtrada (xx, xy, xz, yy, yz, zz) y su dirección principal.
    private val cov = DoubleArray(6)
    private val dir = DoubleArray(3)
    private var hasDir = false

    private var sign = 0
    private val train = ArrayList<Lobe>()
    private var closed = 0
    private var trainBest = 0
    private var reference = 0.0

    /** Vuelve a cero: serie nueva. */
    fun reset() {
        count = 0
        closed = 0
        restartFilters()
    }

    /**
     * Añade una muestra y devuelve el recuento. [tNanos] es el reloj del sensor
     * (`SensorEvent.timestamp`); solo importa la diferencia entre muestras.
     */
    fun add(tNanos: Long, x: Float, y: Float, z: Float): Int {
        val t = tNanos / 1e9
        val v = doubleArrayOf(x.toDouble(), y.toDouble(), z.toDouble())
        if (!started) {
            begin(t, v)
            return count
        }
        val dt = t - lastT
        if (dt <= 0.0) return count
        if (dt > cfg.gapSeconds) {
            // El sensor estuvo parado: lo contado se queda, los filtros empiezan de nuevo.
            closeTrain()
            restartFilters()
            begin(t, v)
            return count
        }
        lastT = t

        val aLow = 1.0 - exp(-dt / cfg.lowPassSeconds)
        val aBase = 1.0 - exp(-dt / cfg.baselineSeconds)
        val aAxis = 1.0 - exp(-dt / cfg.axisSeconds)
        val b = DoubleArray(3)
        for (i in 0..2) {
            lp1[i] += aLow * (v[i] - lp1[i])
            lp2[i] += aLow * (lp1[i] - lp2[i])
            base[i] += aBase * (lp2[i] - base[i])
            b[i] = lp2[i] - base[i]
        }

        cov[0] += aAxis * (b[0] * b[0] - cov[0])
        cov[1] += aAxis * (b[0] * b[1] - cov[1])
        cov[2] += aAxis * (b[0] * b[2] - cov[2])
        cov[3] += aAxis * (b[1] * b[1] - cov[3])
        cov[4] += aAxis * (b[1] * b[2] - cov[4])
        cov[5] += aAxis * (b[2] * b[2] - cov[5])
        updateDirection(b)

        step(t, b[0] * dir[0] + b[1] * dir[1] + b[2] * dir[2])
        return count
    }

    private fun begin(t: Double, v: DoubleArray) {
        started = true
        lastT = t
        for (i in 0..2) {
            lp1[i] = v[i]
            lp2[i] = v[i]
            base[i] = v[i]
        }
    }

    private fun restartFilters() {
        started = false
        hasDir = false
        cov.fill(0.0)
        dir.fill(0.0)
        sign = 0
        train.clear()
        trainBest = 0
        reference = 0.0
    }

    /**
     * Un paso de iteración de potencias por muestra: la dirección sigue a la de mayor varianza
     * sin dar saltos ni cambiar de signo (la covarianza nunca le da la vuelta a un vector).
     */
    private fun updateDirection(b: DoubleArray) {
        if (!hasDir) {
            val n = sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2])
            if (n < 1e-6) return
            for (i in 0..2) dir[i] = b[i] / n
            hasDir = true
            return
        }
        val x = cov[0] * dir[0] + cov[1] * dir[1] + cov[2] * dir[2]
        val y = cov[1] * dir[0] + cov[3] * dir[1] + cov[4] * dir[2]
        val z = cov[2] * dir[0] + cov[4] * dir[1] + cov[5] * dir[2]
        val n = sqrt(x * x + y * y + z * z)
        if (n < 1e-9) return
        dir[0] = x / n
        dir[1] = y / n
        dir[2] = z / n
    }

    /** La histéresis: [s] es la señal ya filtrada y proyectada en el instante [t]. */
    private fun step(t: Double, s: Double) {
        val threshold = max(cfg.minAmplitude, cfg.relativeThreshold * reference)
        val last = train.lastOrNull()

        if (sign != 0 && last != null) {
            if (s * sign > last.peak) {
                // El lóbulo en curso sigue creciendo: se vuelve a mirar, porque al nacer es
                // tan pequeño como el umbral y aún no se parece a los demás.
                last.peak = s * sign
                evaluate()
            }
            // Mucho rato en el mismo lado y ya de vuelta en la zona muerta: se suelta, para
            // que lo siguiente pueda empezar por cualquiera de los dos lados.
            if (abs(s) < threshold && t - last.start > cfg.maxHalfSeconds) sign = 0
        }

        val next = when {
            s > threshold && sign <= 0 -> 1
            s < -threshold && sign >= 0 -> -1
            else -> return
        }
        if (last != null && t - last.start > cfg.maxHalfSeconds) closeTrain()
        sign = next
        train.add(Lobe(t, next, abs(s)))
        evaluate()
    }

    private fun closeTrain() {
        evaluate()
        closed += trainBest
        trainBest = 0
        train.clear()
        reference = 0.0
        count = closed
    }

    /** Recalcula cuántas repeticiones lleva el tren en curso con todos sus lóbulos. */
    private fun evaluate() {
        if (train.isEmpty()) return
        // 1. Fuera las sacudidas: lóbulos que duraron demasiado poco (el último aún no ha
        //    terminado, así que no se le puede medir).
        var lobes = ArrayList<Lobe>(train.size)
        for (i in train.indices) {
            val lobe = train[i]
            val end = train.getOrNull(i + 1)?.start
            if (end == null || end - lobe.start >= cfg.minHalfSeconds) lobes.add(lobe)
        }
        lobes = merge(lobes)
        if (lobes.isEmpty()) return

        // 2. Fuera los que no se parecen al resto: el gesto de coger la barra suele ser mucho
        //    mayor o mucho menor que las repeticiones que vienen detrás.
        val median = median(lobes.map { it.peak })
        // El umbral solo se sube con tres lóbulos o más. La serie arranca desde un extremo del
        // recorrido (abajo o arriba), así que el primer lóbulo sale el doble de grande que los
        // demás; si mandara él solo, la primera vuelta no llegaría al umbral y se perdería.
        reference = if (lobes.size >= 3) median else 0.0
        val similar = ArrayList<Lobe>(lobes.size)
        for (lobe in lobes) {
            if (lobe.peak >= cfg.similarLow * median && lobe.peak <= cfg.similarHigh * median) similar.add(lobe)
        }
        val valid = merge(similar).size

        val reps = if (valid >= cfg.minLobes) valid / 2 else 0
        if (reps > trainBest) trainBest = reps
        count = closed + trainBest
    }

    /** Al quitar un lóbulo, los dos vecinos del mismo signo eran en realidad uno solo. */
    private fun merge(lobes: List<Lobe>): ArrayList<Lobe> {
        val out = ArrayList<Lobe>(lobes.size)
        for (lobe in lobes) {
            val previous = out.lastOrNull()
            if (previous != null && previous.sign == lobe.sign) {
                if (lobe.peak > previous.peak) {
                    out[out.lastIndex] = Lobe(previous.start, previous.sign, lobe.peak)
                }
            } else {
                out.add(lobe)
            }
        }
        return out
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }
}
