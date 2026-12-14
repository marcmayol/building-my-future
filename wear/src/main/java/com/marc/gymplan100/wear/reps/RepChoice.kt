package com.marc.gymplan100.wear.reps

import kotlin.math.ceil
import kotlin.math.max

/**
 * Decide qué número se enseña y se apunta en una serie: lo contado, lo del plan o lo que se
 * haya puesto a mano. Sin Android dentro, para poder probarlo.
 *
 * La regla: el recuento solo vale si es creíble. En una prensa de piernas la muñeca no se
 * mueve y el sensor da 0 o un par de gestos sueltos; ahí se apunta lo del plan, como siempre.
 * Y lo que se toca a mano con − / + manda sobre todo lo demás.
 */
object RepChoice {

    /** Tope de lo que se puede apuntar desde el reloj. */
    const val MAX = 99

    /** Sin plan con el que comparar, se cree un recuento entre estos dos números. */
    private const val MIN_WITHOUT_PLAN = 2
    private const val MAX_WITHOUT_PLAN = 60

    /** Con plan, se cree desde esta fracción de lo previsto (10 previstas -> desde 4)... */
    private const val LOW_FRACTION = 0.4

    /** ...hasta este múltiplo más un par de margen (10 previstas -> hasta 22). */
    private const val HIGH_FACTOR = 2
    private const val HIGH_MARGIN = 2

    enum class Source { COUNTED, PLAN, MANUAL }

    /** Lo que sale en pantalla: [value] a 0 es «no hay número que enseñar». */
    data class Shown(val value: Int, val source: Source)

    /** [count] repeticiones contadas son creíbles para una serie de [plan] (0 = sin plan). */
    fun plausible(count: Int, plan: Int): Boolean {
        if (plan <= 0) return count in MIN_WITHOUT_PLAN..MAX_WITHOUT_PLAN
        val low = max(MIN_WITHOUT_PLAN, ceil(plan * LOW_FRACTION).toInt())
        return count in low..(plan * HIGH_FACTOR + HIGH_MARGIN)
    }

    fun resolve(count: Int, plan: Int, manual: Int?): Shown = when {
        manual != null -> Shown(manual.coerceIn(1, MAX), Source.MANUAL)
        plausible(count, plan) -> Shown(count.coerceAtMost(MAX), Source.COUNTED)
        else -> Shown(plan.coerceIn(0, MAX), Source.PLAN)
    }

    /**
     * Lo que se le manda al móvil: el número que se ve, o 0 cuando lo que se ve es el plan
     * («no he contado nada creíble, apunta lo que tuvieras»).
     */
    fun toSend(shown: Shown): Int = if (shown.source == Source.PLAN) 0 else shown.value
}
