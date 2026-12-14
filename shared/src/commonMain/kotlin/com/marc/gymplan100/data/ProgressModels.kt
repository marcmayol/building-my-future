package com.marc.gymplan100.data

import kotlinx.serialization.Serializable

/**
 * Una serie tal y como quedó apuntada: los kilos que se movieron y, si se anotaron, las
 * repeticiones que se hicieron de verdad.
 *
 * Existe porque las tres series de un ejercicio casi nunca son iguales —la primera con 10, la
 * segunda con 12 y la tercera con 11 es lo normal—, y hasta la v2.3 la app se quedaba solo con
 * la última y tiraba las otras dos al cerrar el día.
 */
@Serializable
data class SetLog(
    val weight: String = "",
    val reps: String = "",
    /**
     * Serie de aproximación, no de trabajo. Cuenta para saber qué hiciste, pero NO para los
     * kilos movidos, ni para la fuerza estimada, ni para decidir si toca subir peso: dos series
     * suaves antes de empezar no son entrenamiento, son ponerse a punto.
     */
    val warmup: Boolean = false,
    /**
     * Repeticiones que te habrías dejado en el depósito (RIR). "0" es fallo, "2" es «podría
     * haber hecho dos más». Vacío cuando no se apunta, que es casi siempre.
     */
    val rir: String = ""
) {
    val isEmpty: Boolean get() = weight.isBlank() && reps.isBlank()
}

/** Registro del usuario para un ejercicio concreto de un día. */
@Serializable
data class ExerciseLog(
    val weight: String = "",
    val reps: String = "",
    val done: Boolean = false,
    /**
     * Desglose serie a serie. Vacío en los días de siempre (y en los que se apuntan de un
     * plumazo): entonces [weight] y [reps] son todo lo que hay, y se leen igual que antes.
     *
     * [weight] no desaparece por esto: sigue siendo el peso de referencia del ejercicio ese
     * día —el MÁS ALTO de sus series—, que es lo que mira "Mis pesos" y lo que se sugiere la
     * próxima vez.
     */
    val sets: List<SetLog> = emptyList(),
    /**
     * Si ese día se hizo otro ejercicio en lugar del del plan (aperturas con mancuernas en vez
     * de pec deck), cuál. Vacío = el del plan. Los kilos de este registro son de ESTE
     * ejercicio, y así se leen en Mis pesos, la progresión y las estadísticas.
     */
    val doneAs: String = ""
) {
    /** Hay algo apuntado: está marcado como hecho o lleva kilos o repeticiones. */
    val hasContent: Boolean
        get() = done || weight.isNotBlank() || reps.isNotBlank() || sets.any { !it.isEmpty }

    /** El nombre de lo que se hizo de verdad, sabiendo que el plan lo llama [planName]. */
    fun nameFor(planName: String): String = doneAs.trim().ifBlank { planName }

    /** Series con algo apuntado; las de relleno (vacías del todo) no cuentan. */
    val filledSets: List<SetLog> get() = sets.filter { !it.isEmpty }

    /**
     * Las series que cuentan como entrenamiento: fuera las de calentamiento.
     *
     * Es lo que hay que mirar para los kilos movidos, la fuerza estimada y la progresión; si
     * las de aproximación entraran, bastaria con calentar mucho para «mejorar».
     */
    val workingSets: List<SetLog> get() = filledSets.filter { !it.warmup }
}

/**
 * El desglose de pesos en una línea: "10 · 12 · 11 kg" cuando cada serie llevó lo suyo, y
 * "12 kg ×3" cuando las tres fueron iguales (repetir el mismo número tres veces no dice nada).
 *
 * Una serie sin peso en medio se marca con un guion ("10 · — · 11 kg") para no desplazar a las
 * demás; las que se quedan sin apuntar al final se recortan. Devuelve "" si no hay ni un peso.
 */
fun weightsSummary(sets: List<SetLog>): String {
    val weights = sets.map { it.weight.trim() }.dropLastWhile { it.isBlank() }
    if (weights.none { it.isNotBlank() }) return ""
    val distinct = weights.filter { it.isNotBlank() }.distinct()
    if (distinct.size == 1 && weights.size > 1 && weights.all { it.isNotBlank() }) {
        return "${distinct.first()} kg ×${weights.size}"
    }
    return weights.joinToString(" · ") { it.ifBlank { "—" } } + " kg"
}

/**
 * Las series con kilos Y repeticiones, para lo que se apunta en el entreno libre:
 * "10 kg × 12 · 12 kg × 12 · 11 kg × 10". Si ninguna trae repeticiones, se lee como el
 * desglose de pesos de siempre. Las de calentamiento llevan "(cal.)" detrás: se apuntan,
 * pero no son las que cuentan. [warmupMark] es esa marca sin paréntesis, en el idioma de la
 * pantalla (`stringResource(R.string.mot_warmup_short)`).
 */
fun setsSummary(sets: List<SetLog>, warmupMark: String): String {
    val llenas = sets.filter { !it.isEmpty }
    if (llenas.isEmpty()) return ""
    if (llenas.none { it.reps.isNotBlank() }) return weightsSummary(llenas)
    // Sin kilos por ningún lado (unas dominadas, un ejercicio de peso corporal) las
    // repeticiones se leen solas: "× 12 · × 12" son dos aspas que no significan nada.
    if (llenas.none { it.weight.isNotBlank() }) {
        return llenas.joinToString(" · ") { it.reps.trim().ifBlank { "—" } + marcaCal(it, warmupMark) } + " reps"
    }
    return llenas.joinToString(" · ") { serie ->
        val kg = serie.weight.trim()
        val reps = serie.reps.trim()
        when {
            kg.isNotBlank() && reps.isNotBlank() -> "$kg kg × $reps"
            kg.isNotBlank() -> "$kg kg"
            else -> "× $reps"
        } + marcaCal(serie, warmupMark)
    }
}

private fun marcaCal(serie: SetLog, marca: String): String = if (serie.warmup) " ($marca)" else ""

/** Estado completo del progreso, persistido como JSON. */
@Serializable
data class ProgressState(
    val completedDays: Set<Int> = emptySet(),
    // Clave: "<numeroDia>-<indiceEjercicio>"
    val logs: Map<String, ExerciseLog> = emptyMap(),
    // El usuario ya cerró el aviso de optimización de batería.
    val batteryHintDismissed: Boolean = false,
    // Último peso usado por ejercicio (clave: nombre del ejercicio).
    val exerciseWeights: Map<String, String> = emptyMap(),
    /**
     * Repeticiones con las que se ARRANCÓ el ejercicio la última vez (clave: nombre).
     *
     * Se guarda la primera serie y no la última a propósito: dentro de una sesión las
     * repeticiones bajan con el cansancio —12, 11, 10—, y precargar el 10 del final haría
     * empezar la próxima vez por debajo de donde de verdad se está.
     */
    val exerciseReps: Map<String, String> = emptyMap(),
    /**
     * "Este ejercicio mio es como este del catalogo" (clave: el nombre del plan).
     *
     * Lo eliges tu desde la ficha cuando la app no conoce un ejercicio, y con eso hereda
     * dibujo, tecnica, musculos y sitio en el mapa. Vive en el progreso y no en el plan para
     * que reimportar el plan corregido no se lo lleve por delante.
     */
    val exerciseAliases: Map<String, String> = emptyMap(),
    /**
     * «Este ejercicio del plan yo lo hago así» (clave: el nombre del plan; valor: lo que haces).
     *
     * A diferencia de [exerciseAliases] —que dice a qué se PARECE un ejercicio que la app no
     * conoce—, esto es un cambio de ejercicio de verdad: quien no tiene pec deck en casa hace
     * aperturas con mancuernas, y sus kilos no son los de la máquina. Se recuerda para que no
     * haya que cambiarlo cada día, y se deshace desde el mismo sitio.
     */
    val exerciseSwaps: Map<String, String> = emptyMap(),
    /**
     * El cambio de ejercicio de UN día, elegido desde la ficha del día antes de entrenar
     * (clave: "<numeroDia>-<indiceEjercicio>", como [logs]; valor: lo que se va a hacer).
     *
     * Es el mismo cambio que [exerciseSwaps] pero sin «recordarlo»: vale para la sesión de ese
     * día cuando arranque y se borra al cerrarlo. Si hay los dos, manda este.
     */
    val daySwaps: Map<String, String> = emptyMap(),
    /**
     * El descanso entre series que dejaste puesto en cada ejercicio (segundos, por nombre).
     * Si una vez lo alargas a 3 minutos, la próxima ya empieza en 3 minutos.
     */
    val yourRests: Map<String, Int> = emptyMap(),
    // En Resultados, el día más reciente arriba (con 30+ días completados, bajar hasta
    // el último era un scroll interminable).
    val resultsNewestFirst: Boolean = true,
    /**
     * Cuándo se empezó este plan (0 = no se sabe, planes de antes de guardarlo).
     *
     * Se guarda al activarlo y, por si acaso, al marcar el primer día. Antes se deducía del
     * primer entreno del historial, pero eso solo funciona si se usa el entrenamiento guiado:
     * quien marca los días a mano se quedaba sin fecha.
     */
    val startedAt: Long = 0L,
    /**
     * Cuándo se terminó el plan por última vez (0 = nunca).
     *
     * La fecha **no se borra**: ni al cerrar el aviso ni al empezar otra vuelta. La portada y
     * la lista dicen "Terminado el 14 de agosto", y esa frase no puede depender de si se cerró
     * un aviso ni desaparecer por seguir entrenando. Lo que decide si el cierre sale solo es
     * [finishedSeen], no esto.
     */
    val finishedAt: Long = 0L,
    /** El cierre del plan ya se ha enseñado: no vuelve a salir solo. */
    val finishedSeen: Boolean = false,
    /**
     * Vueltas ya terminadas. Mantenimiento y Movilidad están pensados para darlas: al
     * empezar otra, los días se vacían pero esto sube y el historial de entrenos se queda.
     */
    val rounds: Int = 0,
    /**
     * Los intentos anteriores de este plan, del más antiguo al más nuevo.
     *
     * Volver a empezar (porque el plan se terminó o porque se para un mes y se arranca de nuevo)
     * vacía los días del reto, pero lo hecho no se tira: se guarda aquí con sus pesos día a día.
     * De aquí salen los logros ya ganados, los «días de gimnasio» y los intentos de Resultados.
     */
    val pastAttempts: List<PastAttempt> = emptyList(),
    /**
     * Cuándo se cerró el aviso de «llevas X días sin entrenar» (0 = nunca). El aviso vuelve a
     * salir solo tras otro parón: vale hasta el siguiente entreno.
     */
    val breakNoticeDismissedAt: Long = 0L
) {
    /** Hay más de un intento: entonces, y solo entonces, se enseñan los días de gimnasio. */
    val hasSeveralAttempts: Boolean get() = pastAttempts.isNotEmpty() || rounds > 0

    /** El intento actual, como uno más, para mirarlo junto con los anteriores. */
    private fun asAttempt(now: Long, finished: Boolean) = PastAttempt(
        startedAt = startedAt,
        endedAt = now,
        completedDays = completedDays,
        logs = logs,
        finished = finished
    )

    fun completedInPhase(phaseNumber: Int): Int =
        PlanData.daysOfPhase(phaseNumber).count { it.number in completedDays }

    /** El plan está acabado y todavía no se ha decidido qué hacer después. */
    val isFinished: Boolean get() = finishedAt > 0L && !finishedSeen

    /** Acabado alguna vez, se haya visto el cierre o no. */
    val everFinished: Boolean get() = finishedAt > 0L

    /**
     * Los cambios de ejercicio con los que arranca [dayNumber], por índice del ejercicio en el
     * día: los recordados ([exerciseSwaps]) y, por encima, los elegidos para ese día en
     * concreto ([daySwaps]).
     */
    fun swapsForDay(dayNumber: Int): Map<Int, String> {
        if (exerciseSwaps.isEmpty() && daySwaps.isEmpty()) return emptyMap()
        val ejercicios = PlanData.dayByNumber(dayNumber)?.template?.exercises ?: return emptyMap()
        return ejercicios.withIndex().mapNotNull { (i, ex) ->
            val otro = daySwaps["$dayNumber-$i"]?.trim().orEmpty()
                .ifEmpty { exerciseSwaps[ex.name]?.trim().orEmpty() }
            if (otro.isEmpty() || otro == ex.name) null else i to otro
        }.toMap()
    }

    /**
     * El registro del ejercicio [index] de [dayNumber] para apuntarlo a mano en la ficha del
     * día. Si todavía no lleva nada y ese día hay un cambio de ejercicio puesto, queda apuntado
     * como ese ([ExerciseLog.doneAs]): la ficha ya dice «Lo haces como aperturas», y sus kilos
     * no pueden ir a parar al pec deck. Con algo ya apuntado no se toca: es lo que se hizo.
     */
    fun logForHandEntry(dayNumber: Int, index: Int): ExerciseLog {
        val actual = logs["$dayNumber-$index"] ?: ExerciseLog()
        if (actual.hasContent) return actual
        return actual.copy(doneAs = swapsForDay(dayNumber)[index].orEmpty())
    }

    /**
     * Desde la ficha del día, antes de entrenar: el ejercicio [index] de [dayNumber] se hará
     * con [name], o se vuelve al del plan con null.
     *
     * Con [remember] queda para todos los días que lleven ese ejercicio, igual que al cambiarlo
     * en plena serie; sin él, solo para este día. Volver al del plan quita las dos cosas: si no,
     * el recordado reaparecería debajo y «volver» no volvería.
     */
    fun withDaySwap(dayNumber: Int, index: Int, name: String?, remember: Boolean): ProgressState {
        val delPlan = PlanData.dayByNumber(dayNumber)?.template?.exercises?.getOrNull(index)?.name
            ?: return this
        val clave = "$dayNumber-$index"
        val limpio = name?.trim().orEmpty().takeIf { it.isNotEmpty() && it != delPlan }
        return when {
            limpio == null -> copy(daySwaps = daySwaps - clave, exerciseSwaps = exerciseSwaps - delPlan)
            remember -> copy(daySwaps = daySwaps - clave, exerciseSwaps = exerciseSwaps + (delPlan to limpio))
            else -> copy(daySwaps = daySwaps + (clave to limpio))
        }
    }

    /**
     * Cierra un día del entrenamiento guiado: apunta en cada ejercicio el peso con el que se
     * quedó y lo deja también como peso de referencia en "Mis pesos".
     *
     * Los pesos se rehacen aquí, y no solo serie a serie, porque las series marcadas desde el
     * reloj no pasan por el ViewModel: al cerrar el día es donde se sabe de verdad qué se
     * levantó. Un ejercicio sin ninguna serie con peso (una plancha) no toca nada.
     *
     * Aquí queda también el desglose entero (10 · 12 · 11), que antes se perdía: de las tres
     * series solo sobrevivía la última, y con ella la idea falsa de que el ejercicio se hizo
     * con un único peso.
     */
    fun withFinishedDay(
        dayNumber: Int,
        completedSets: List<CompletedSet>,
        swaps: Map<Int, String> = emptyMap()
    ): ProgressState {
        val nuevosLogs = logs.toMutableMap()
        val nuevosPesos = exerciseWeights.toMutableMap()
        val nuevasReps = exerciseReps.toMutableMap()
        completedSets.groupBy { it.exerciseIndex }.forEach { (idx, seriesDelEjercicio) ->
            // El peso del ejercicio es el MÁS ALTO de sus series DE TRABAJO, no el de la
            // última: si hoy fueron 10, 12 y 11, lo que levantas son 12. Las de calentamiento
            // no entran: aproximar con la barra vacía no dice nada de lo que mueves.
            val pesoTope = heaviestWeight(
                seriesDelEjercicio.filter { !it.warmup }.map { it.weight }
            ).ifBlank { null }
            val clave = "$dayNumber-$idx"
            val previo = nuevosLogs[clave] ?: ExerciseLog()
            // En el orden en que se hicieron, que es el que se lee luego en el resumen.
            val desglose = seriesDelEjercicio
                .sortedBy { it.setNumber }
                .map {
                    SetLog(
                        weight = it.weight.trim(),
                        reps = it.reps.trim(),
                        warmup = it.warmup,
                        rir = it.rir.trim()
                    )
                }
            val otro = swaps[idx]?.trim().orEmpty()
            nuevosLogs[clave] = previo.copy(
                weight = pesoTope ?: previo.weight,
                done = true,
                sets = if (desglose.any { !it.isEmpty }) desglose else previo.sets,
                doneAs = otro
            )
            // Los kilos van a lo que se hizo: los de unas aperturas con mancuernas no son
            // los del pec deck, y mezclarlos le propondría a la máquina un peso imposible.
            val nombre = otro.ifBlank { null }
                ?: PlanData.dayByNumber(dayNumber)?.template?.exercises?.getOrNull(idx)?.name
            if (pesoTope != null && !nombre.isNullOrBlank()) nuevosPesos[nombre] = pesoTope
            val repsDeArranque = desglose.firstOrNull { !it.warmup && it.reps.isNotBlank() }?.reps
            if (repsDeArranque != null && !nombre.isNullOrBlank()) nuevasReps[nombre] = repsDeArranque
        }
        return copy(
            completedDays = completedDays + dayNumber,
            logs = nuevosLogs,
            exerciseWeights = nuevosPesos,
            exerciseReps = nuevasReps,
            // El cambio de ese día ya está apuntado en cada registro ([ExerciseLog.doneAs]).
            daySwaps = daySwaps.filterKeys { it.substringBefore("-").toIntOrNull() != dayNumber }
        )
    }

    /**
     * Otra vuelta al plan entero: los días vuelven a cero y la vuelta queda contada.
     *
     * Lo que **no** se toca: el historial de entrenos (vive aparte) ni los pesos por ejercicio,
     * que son lo que has aprendido a levantar y no se pierde por repetir el plan.
     */
    fun restartedFromScratch(now: Long): ProgressState = copy(
        pastAttempts = pastAttempts + asAttempt(now, finished = true),
        completedDays = emptySet(),
        logs = emptyMap(),
        daySwaps = emptyMap(),
        startedAt = now,
        finishedSeen = true,
        rounds = rounds + 1
    )

    /**
     * Volver al día 1 sin haber terminado: tras un viaje o un parón, cuando cuesta retomar
     * por el día 64. Los días hechos pasan a [pastAttempts] (no se pierden: siguen en los
     * logros, en Resultados y en los días de gimnasio) y el reto vuelve a contar desde cero.
     *
     * No suma una vuelta: [rounds] cuenta planes **terminados**, y este no lo está.
     */
    fun startedOver(now: Long): ProgressState = copy(
        pastAttempts = if (completedDays.isEmpty()) pastAttempts
        else pastAttempts + asAttempt(now, finished = false),
        completedDays = emptySet(),
        logs = emptyMap(),
        daySwaps = emptyMap(),
        startedAt = now,
        breakNoticeDismissedAt = now
    )

    /**
     * Repetir solo unos días concretos (la última fase). El resto del progreso se queda: es
     * la diferencia entre volver al día 1 de 100 y repetir los 20 últimos.
     */
    fun restartedDays(days: Set<Int>, now: Long): ProgressState = copy(
        completedDays = completedDays - days,
        logs = logs.filterKeys { it.substringBefore("-").toIntOrNull() !in days },
        daySwaps = daySwaps.filterKeys { it.substringBefore("-").toIntOrNull() !in days },
        startedAt = now,
        finishedSeen = true,
        rounds = rounds + 1
    )
}

/**
 * Un intento anterior del plan: los días que se hicieron y sus pesos, tal y como quedaron.
 *
 * [finished] distingue un plan terminado que se repitió de uno que se dejó a medias para
 * volver a empezar. [startedAt] puede ser 0 en planes de antes de guardar la fecha de inicio.
 */
@Serializable
data class PastAttempt(
    val startedAt: Long = 0L,
    val endedAt: Long = 0L,
    val completedDays: Set<Int> = emptySet(),
    val logs: Map<String, ExerciseLog> = emptyMap(),
    val finished: Boolean = false
)

/**
 * Datos personales del usuario, y cada uno con su porqué:
 *  - [weightKg] estima las calorías activas del entreno (fórmula MET) para Google Health.
 *  - [gender] elige si las ilustraciones de los ejercicios son masculinas o femeninas.
 *  - [usesWatch] decide si estimamos calorías o dejamos que las ponga el pulso del reloj.
 *  - [restBase] son tus descansos de siempre, los que se usan cuando nada dice otra cosa.
 *
 * Hubo también una altura: se pedía "para las calorías" pero no entraba en ningún cálculo,
 * así que se quitó en la v2.2. El perfil guardado que aún la traiga se lee igual, porque el
 * `Json` del repositorio ignora las claves desconocidas.
 *
 * Un valor a 0 / vacío significa "sin definir".
 */
@Serializable
data class UserProfile(
    val weightKg: Int = 0,
    val gender: String = "",
    // El usuario lleva reloj/pulsómetro (Wear OS): Google Health ya obtiene calorías reales
    // de su pulso, así que NO escribimos la estimación MET para no contar el doble.
    val usesWatch: Boolean = false,
    /** Tus descansos por defecto (Ajustes → Descansos). */
    val restBase: RestDefaults.Base = RestDefaults.Base(),
    /**
     * Los ejercicios que apuntaste y la app no conocía (ni catálogo ni plan), del último usado
     * al primero. Van en el perfil y no en el progreso de un plan: son del móvil y valen para
     * todos tus planes propios. Ver [MyExercises].
     */
    val customExercises: List<String> = emptyList(),
    /** Los que marcaste «peso corporal»: se apuntan sin kilos, solo repeticiones. */
    val bodyweightExercises: Set<String> = emptySet()
) {
    val isWeightSet: Boolean get() = weightKg > 0
}
