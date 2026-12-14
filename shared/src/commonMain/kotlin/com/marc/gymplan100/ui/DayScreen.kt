@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.marc.gymplan100.ui

import com.marc.gymplan100.plataforma.fmt
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.marc.gymplan100.data.Contenido
import com.marc.gymplan100.shared.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.marc.gymplan100.PlanViewModel
import com.marc.gymplan100.data.Exercise
import com.marc.gymplan100.data.ExerciseImages
import com.marc.gymplan100.data.ExerciseKind
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import com.marc.gymplan100.data.MuscleLoad
import androidx.compose.runtime.saveable.rememberSaveable
import com.marc.gymplan100.data.setsSummary
import com.marc.gymplan100.data.PlanData
import com.marc.gymplan100.data.RestDefaults
import com.marc.gymplan100.data.SetLog
import com.marc.gymplan100.data.setCountFromScheme
import com.marc.gymplan100.data.repsFromScheme
import com.marc.gymplan100.ui.theme.LocalAppColors
import com.marc.gymplan100.ui.theme.LocalAppTextStyles
import com.marc.gymplan100.ui.theme.Space
import com.marc.gymplan100.ui.theme.Touch

/**
 * El día del plan: lo que toca hoy, para consultarlo o para lanzar el entrenamiento.
 *
 * Sigue los patrones del rediseño: versalitas para las secciones, una tarjeta ligera por
 * ejercicio (la ilustración manda, el resto acompaña) y el enlace de la ficha como texto en
 * vez de un botón a todo lo ancho, que con seis ejercicios llenaba la pantalla de botones.
 */
@Composable
fun DayScreen(
    dayNumber: Int,
    viewModel: PlanViewModel,
    onBack: () -> Unit,
    onStartSession: (Int) -> Unit,
    onStartFreeSession: (Int) -> Unit
) {
    val day = PlanData.dayByNumber(dayNumber) ?: PlanData.days.first()
    val template = day.template
    val progress by viewModel.progress.collectAsState()
    val restBase = viewModel.profile.collectAsState().value.restBase
    val active by viewModel.activeSession.collectAsState()
    // Hay un entreno de este día a medias: el botón lo continúa, no empieza otro.
    val enCurso = active?.let { it.dayNumber == day.number && !it.isRoutine && !it.extra } == true
    val completed = day.number in progress.completedDays
    // Ejercicio (por su índice en el día) cuya ficha se está mostrando, o null.
    var guideFor by remember { mutableStateOf<Int?>(null) }
    // Y el que se está cambiando por una alternativa. Nunca las dos hojas a la vez.
    var altFor by remember { mutableStateOf<Int?>(null) }
    // Con qué se hará cada ejercicio de este día: lo recordado y lo elegido para hoy. Si el
    // entreno ya está en marcha, manda lo que diga la sesión.
    val cambios = if (enCurso) active?.swaps.orEmpty() else progress.swapsForDay(day.number)
    // El cambio de ese ejercicio es el recordado, no uno solo de este día.
    val recordado = { index: Int ->
        cambios[index] != null && cambios[index] == progress.exerciseSwaps[template.exercises.getOrNull(index)?.name]
    }
    // Hay otra sesión en marcha (otro día, una rutina, un extra) y el libre la descartaría.
    var preguntarLibre by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.ini_day_n, day.number), style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.ini_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { inner ->
        LazyColumn(
            // Con el teclado abierto la lista se encoge en vez de quedar tapada: si no, el
            // campo que estás escribiendo se queda debajo de las teclas.
            modifier = Modifier.fillMaxWidth().imePadding(),
            contentPadding = PaddingValues(
                start = Space.screen,
                end = Space.screen,
                top = inner.calculateTopPadding() + Space.x2,
                bottom = 36.dp
            ),
            verticalArrangement = Arrangement.spacedBy(Space.x3)
        ) {
            item {
                Text(
                    stringResource(Res.string.ini_day_phase, day.phase.number, Contenido.t(day.phase.name).uppercase()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(Space.x1))
                Text(Contenido.t(template.title), style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(Space.x1))
                Text(
                    pluralStringResource(Res.plurals.ini_exercises, template.exercises.size, template.exercises.size),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item {
                Button(
                    onClick = { onStartSession(day.number) },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Touch.primary)
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(Space.x2))
                    Text(stringResource(if (enCurso) Res.string.ini_day_continue else Res.string.ini_day_start))
                }
            }

            // Con el entreno a medias, el libre lo machacaría: no se ofrece.
            if (!enCurso) item {
                // Alternativa al guiado: cronómetro libre (sin series ni pesos) que SÍ cuenta
                // como el día del plan. Para cuando entrenas a tu aire pero quieres el registro.
                OutlinedButton(
                    onClick = { if (active == null) onStartFreeSession(day.number) else preguntarLibre = true },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Touch.primary)
                ) { Text(stringResource(Res.string.ini_day_free)) }
            }

            item { SectionBlock(stringResource(Res.string.ini_day_warmup), Contenido.t(template.warmup)) }

            itemsIndexed(template.exercises) { index, exercise ->
                val log = progress.logs["${day.number}-$index"]
                val totalSets = setCountFromScheme(exercise.scheme)
                ExerciseCard(
                    exercise = exercise,
                    totalSets = totalSets,
                    // Lo que se hizo de verdad ese día o, si no, el cambio que hay puesto.
                    // Un registro vacío (se escribió y se borró) no cuenta como hecho.
                    doneAs = log?.takeIf { it.hasContent }?.doneAs?.takeIf { it.isNotBlank() } ?: cambios[index],
                    rest = if (exercise.kind == ExerciseKind.CARDIO) null
                    else RestDefaults.between(exercise, yours = progress.yourRests, base = restBase).seconds,
                    // Lo apuntado serie a serie. Si el día viene de antes del desglose, el
                    // peso que hubiera se enseña como el de la primera serie.
                    sets = log?.sets?.ifEmpty { null }
                        ?: listOf(SetLog(weight = log?.weight.orEmpty(), reps = log?.reps.orEmpty())),
                    // Lo último conocido de esa máquina, de pista en los campos vacíos.
                    hint = viewModel.exerciseWeight(exercise.name),
                    // De pista en los campos vacios: lo que pide el plan para hoy.
                    reps = repsFromScheme(exercise.scheme),
                    done = log?.done ?: false,
                    onSetWeight = { serie, kilos ->
                        viewModel.setDaySetWeight(day.number, index, serie, totalSets, kilos)
                    },
                    onSetReps = { serie, r ->
                        viewModel.setDaySetReps(day.number, index, serie, totalSets, r)
                    },
                    onDone = { viewModel.setLog(day.number, index, done = it) },
                    onShowGuide = { guideFor = index },
                    onAlternative = { altFor = index }
                )
            }

            item { SectionBlock(stringResource(Res.string.ini_day_cooldown), Contenido.t(template.cooldown)) }

            item { DayMuscleCard(template.exercises) }

            item {
                Spacer(Modifier.height(Space.x1))
                if (completed) {
                    OutlinedButton(
                        onClick = { viewModel.toggleDay(day.number) },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = Touch.primary)
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null)
                        Spacer(Modifier.width(Space.x2))
                        Text(stringResource(Res.string.ini_day_done_undo))
                    }
                } else {
                    Button(
                        onClick = { viewModel.toggleDay(day.number) },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = Touch.primary)
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null)
                        Spacer(Modifier.width(Space.x2))
                        // Etiqueta corta a propósito: con el texto del sistema al 130 % la
                        // frase larga se partía en dos líneas y el ✓ quedaba descolgado.
                        Text(stringResource(Res.string.ini_day_mark_done))
                    }
                }
            }
        }

        // La ficha enseña el ejercicio que se va a hacer, que puede no ser el del plan.
        guideFor?.let { index ->
            val ex = template.exercises.getOrNull(index) ?: return@let
            val actual = cambios[index] ?: ex.name
            ExerciseGuideSheet(
                exerciseName = actual,
                scheme = ex.scheme,
                onDismiss = { guideFor = null },
                kind = ex.kind,
                onAlias = { viewModel.setExerciseAlias(actual, it) },
                // Antes de empezar también: sin la máquina, el cambio se deja hecho desde aquí
                // y el entreno de este día ya arranca con él.
                onSwap = { nombre, recordar ->
                    viewModel.swapDayExercise(day.number, index, nombre, recordar)
                    guideFor = null
                },
                planName = ex.name,
                swapRemembered = recordado(index),
                swapToday = enCurso
            )
        }
        altFor?.let { index ->
            val ex = template.exercises.getOrNull(index) ?: return@let
            AlternativeSheet(
                planName = ex.name,
                currentName = cambios[index] ?: ex.name,
                remembered = recordado(index),
                onSwap = { nombre, recordar ->
                    viewModel.swapDayExercise(day.number, index, nombre, recordar)
                    altFor = null
                },
                onDismiss = { altFor = null },
                today = enCurso
            )
        }

        val otra = active
        if (preguntarLibre && otra != null) {
            ReplaceSessionDialog(
                active = otra,
                onReplace = { preguntarLibre = false; onStartFreeSession(day.number) },
                onCancel = { preguntarLibre = false }
            )
        }
        // Si la otra sesión se acaba con la pregunta abierta, la pregunta se olvida.
        LaunchedEffect(otra == null) { if (otra == null) preguntarLibre = false }
    }
}

/** «90 s», «2 min», «2:30 min»: como se dice en el gimnasio. */
private fun restLabel(seconds: Int): String = when {
    seconds < 120 -> "$seconds s"
    seconds % 60 == 0 -> "${seconds / 60} min"
    else -> "%d:%02d min".fmt(seconds / 60, seconds % 60)
}

/**
 * Lo que el día va a trabajar, dibujado sobre el cuerpo.
 *
 * Va aquí y no en la pantalla de la serie porque es información de antes y de después: con la
 * máquina delante y cuarenta segundos por delante da igual cómo se llame el músculo. En la
 * ficha del día sirve para saber si hoy toca pierna sin leerse los seis ejercicios.
 */
@Composable
private fun DayMuscleCard(exercises: List<Exercise>) {
    val cargas = remember(exercises) { MuscleLoad.planned(exercises) }
    if (cargas.isEmpty()) return
    val niveles = remember(cargas) { MuscleLoad.levels(cargas) }
    val fuerte = MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(Space.x4)
    ) {
        Text(
            stringResource(Res.string.ini_day_you_work),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(Space.x2))
        // Los tres que más se llevan; el resto ya se ve en el dibujo.
        Text(
            cargas.take(3).map { MuscleLoad.etiqueta(it.group) }.joinToString(" · "),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(Space.x2))
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            MuscleMap(
                levels = niveles,
                bodyColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                levelColors = listOf(
                    fuerte.copy(alpha = 0.30f),
                    fuerte.copy(alpha = 0.60f),
                    fuerte
                ),
                separatorColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.widthIn(max = 280.dp)
            )
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(Res.string.ini_day_front),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(Res.string.ini_day_rear),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Calentamiento y vuelta a la calma: versalitas y texto, sin tarjeta de color. */
@Composable
private fun SectionBlock(label: String, text: String) {
    if (text.isBlank()) return
    Column(modifier = Modifier.padding(top = Space.x2)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(Space.x1))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * Cuánto crece un campo con el tamaño de texto del sistema. A ancho fijo, con el texto al
 * 150 % un "100" se sale del campo y solo se leen dos cifras.
 */
@Composable
private fun fontScale(): Float = LocalDensity.current.fontScale.coerceIn(1f, 1.6f)

@Composable
private fun ExerciseCard(
    exercise: Exercise,
    totalSets: Int,
    doneAs: String?,
    /** Segundos de descanso entre series, o null si no aplica (cardio). */
    rest: Int?,
    sets: List<SetLog>,
    hint: String,
    reps: String,
    done: Boolean,
    onSetWeight: (Int, String) -> Unit,
    onSetReps: (Int, String) -> Unit,
    onDone: (Boolean) -> Unit,
    onShowGuide: () -> Unit,
    onAlternative: () -> Unit
) {
    val app = LocalAppColors.current
    val styles = LocalAppTextStyles.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(Space.x4)
    ) {
        if (ExerciseImages.hasVisual(exercise.name)) {
            ExerciseVisual(exercise.name, imageHeight = 140.dp)
            Spacer(Modifier.height(Space.x3))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(Contenido.t(exercise.name), style = MaterialTheme.typography.titleMedium)
                if (doneAs != null) {
                    Text(
                        stringResource(Res.string.ini_day_done_as, Contenido.t(doneAs)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(2.dp))
                // El descanso, a la vista: antes no salía en ningún sitio hasta estar ya
                // descansando, y quien lo buscaba antes de empezar no lo encontraba.
                Text(
                    rest?.let { stringResource(Res.string.ini_day_scheme_rest, Contenido.esquema(exercise.scheme), restLabel(it)) }
                        ?: Contenido.esquema(exercise.scheme),
                    style = styles.tabular,
                    color = app.warmup
                )
                if (exercise.note.isNotEmpty()) {
                    Text(
                        Contenido.t(exercise.note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Checkbox(checked = done, onCheckedChange = onDone)
        }
        // Sin kilos en lo que no los lleva (dominadas, planchas, cardio) y sin repeticiones en
        // el cardio: el campo vac\u00edo solo invitaba a preguntarse qu\u00e9 poner. Un bloque de cardio
        // no tiene ninguno de los dos, as\u00ed que la fila entera desaparece.
        val pidePeso = !exercise.withoutWeight
        val pideReps = exercise.kind != ExerciseKind.CARDIO

        // Lo apuntado en este ejercicio, si hay algo.
        val apuntado = sets.filter { !it.isEmpty }
        var apuntandoAMano by rememberSaveable(exercise.name) { mutableStateOf(false) }
        // Abrir la ficha del día enseñaba cuatro filas de campos vacíos por ejercicio: con seis
        // ejercicios, veinticuatro huecos que nadie va a rellenar a mano, porque para eso está
        // el entrenamiento guiado. Ahora solo salen si ya hay algo escrito o si se piden.
        val mostrarCampos = (pidePeso || pideReps) && (apuntandoAMano || apuntado.isNotEmpty())

        if (apuntado.isNotEmpty() && !apuntandoAMano) {
            Spacer(Modifier.height(Space.x2))
            Text(
                setsSummary(
                    apuntado,
                    stringResource(Res.string.mot_warmup_short)
                ),
                style = styles.tabular,
                color = app.work
            )
        }

        if (mostrarCampos) {
            Spacer(Modifier.height(Space.x2))
            // Una L\u00cdNEA por serie, con lo suyo junto. Antes los kilos iban serie a serie y las
            // repeticiones eran un \u00fanico campo suelto al final: adem\u00e1s de dejar cajas hu\u00e9rfanas
            // cuando las series no llenaban la fila, contaba que cada serie llev\u00f3 un peso distinto
            // y todas las mismas repeticiones, que es justo lo que no pasa.
            val etiquetaReps = stringResource(
                if (exercise.kind == ExerciseKind.TIME) Res.string.ini_day_unit_sec else Res.string.ini_day_unit_reps
            )
            repeat(maxOf(totalSets, sets.size)) { i ->
                if (i > 0) Spacer(Modifier.height(Space.x2))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.x2)
                ) {
                    if (pidePeso) {
                        OutlinedTextField(
                            value = sets.getOrNull(i)?.weight.orEmpty(),
                            onValueChange = { onSetWeight(i, it) },
                            label = { Text(stringResource(Res.string.ini_day_set_n, i + 1)) },
                            // La pista es el \u00faltimo peso conocido de esa m\u00e1quina: orienta sin
                            // dar por hecho que hoy vas a mover lo mismo.
                            placeholder = if (hint.isBlank()) null else {
                                {
                                    Text(
                                        hint,
                                        style = LocalAppTextStyles.current.tabular,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            // La unidad va de icono final y no de `suffix`: el sufijo de M3 solo
                            // aparece al enfocar el campo, y aqu\u00ed tiene que verse tambi\u00e9n vac\u00edo.
                            trailingIcon = {
                                Text(
                                    "kg",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            singleLine = true,
                            shape = MaterialTheme.shapes.extraSmall,
                            textStyle = LocalAppTextStyles.current.tabular,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (pidePeso && pideReps) {
                        Text(
                            "\u00d7",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (pideReps) {
                        OutlinedTextField(
                            value = sets.getOrNull(i)?.reps.orEmpty(),
                            onValueChange = { onSetReps(i, it) },
                            // Sin kilos delante, el n\u00famero de serie tiene que ir aqu\u00ed.
                            label = {
                                Text(
                                    if (pidePeso) etiquetaReps
                                    else stringResource(Res.string.ini_day_set_n_unit, i + 1, etiquetaReps)
                                )
                            },
                            placeholder = if (reps.isBlank()) null else {
                                {
                                    Text(
                                        reps,
                                        style = LocalAppTextStyles.current.tabular,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            singleLine = true,
                            shape = MaterialTheme.shapes.extraSmall,
                            textStyle = LocalAppTextStyles.current.tabular,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(if (pidePeso) 0.8f else 1f)
                        )
                    }
                }
            }
        }
        // La ficha, como enlace: con seis ejercicios, seis botones anchos eran una pared.
        // FlowRow y no Row: con el texto del sistema al 150 % los dos enlaces no caben en una
        // linea y "Como se hace" se quedaba en "Como se". Asi el segundo baja entero.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalArrangement = Arrangement.Center
        ) {
            // «Alternativa» y no «Ejercicio alternativo»: con la etiqueta larga no cabían dos
            // en una línea y los tres enlaces acababan apilados, uno por línea.
            TextButton(onClick = onAlternative) { Text(stringResource(Res.string.ses_alt), maxLines = 1) }
            if (pidePeso || pideReps) {
                TextButton(onClick = { apuntandoAMano = !apuntandoAMano }) {
                    Text(
                        stringResource(
                            when {
                                apuntandoAMano -> Res.string.ini_day_ready
                                apuntado.isNotEmpty() -> Res.string.ini_day_edit
                                else -> Res.string.ini_day_log_by_hand
                            }
                        ),
                        maxLines = 1
                    )
                }
            }
            TextButton(onClick = onShowGuide) { Text(stringResource(Res.string.ini_day_how_to), maxLines = 1) }
        }
    }
}
