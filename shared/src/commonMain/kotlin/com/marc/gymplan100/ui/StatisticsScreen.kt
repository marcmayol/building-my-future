@file:OptIn(ExperimentalMaterial3Api::class)

package com.marc.gymplan100.ui

import com.marc.gymplan100.plataforma.fmt
import com.marc.gymplan100.plataforma.platformContext
import com.marc.gymplan100.data.*
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.marc.gymplan100.shared.*
import com.marc.gymplan100.ui.theme.AppLanguage
import androidx.compose.foundation.Canvas
import com.marc.gymplan100.PlanViewModel
import com.marc.gymplan100.data.Contenido
import com.marc.gymplan100.data.PlanData
import com.marc.gymplan100.data.SessionRecord
import com.marc.gymplan100.data.MuscleLoad
import com.marc.gymplan100.data.Statistics
import com.marc.gymplan100.ui.theme.BrandMagenta
import com.marc.gymplan100.ui.theme.BrandOrange
import com.marc.gymplan100.ui.theme.LocalAppColors
import com.marc.gymplan100.ui.theme.LocalAppTextStyles
import com.marc.gymplan100.ui.theme.Space

@Composable
fun StatisticsScreen(
    viewModel: PlanViewModel
) {
    val progress by viewModel.progress.collectAsState()
    val history by viewModel.history.collectAsState()

    val summary = remember(progress, history) { Statistics.summary(progress, history) }
    // Solo con más de un intento: con uno, los días de gimnasio son los del reto.
    val gymDays = remember(progress, history) {
        if (progress.hasSeveralAttempts) Statistics.gymDays(progress, history) else null
    }
    val progression = remember(progress) { Statistics.weightProgression(progress) }
    val oneRm = remember(progress) { Statistics.oneRmProgression(progress) }
    // La carga por musculo sale de los dias ENTRENADOS esta semana, no de los marcados: un
    // plan se puede retomar tres semanas despues y aquellos dias no son carga de ahora.
    val diasRecientes = remember(history) { MuscleLoad.recentDays(history, days = 7) }
    val cargaMuscular = remember(progress, diasRecientes) { MuscleLoad.byGroup(progress, diasRecientes) }
    val volume = remember(progress) { Statistics.totalVolume(progress) }
    val weeks = remember(history) { Statistics.workoutsPerWeek(history, weeks = 10) }
    val trained = remember(history) { Statistics.trainedDays(history) }
    val records = remember(progress) { Statistics.personalRecords(progress) }
    val longest = remember(history) { Statistics.longestSession(history) }
    val productive = remember(history) { Statistics.mostProductiveSession(history) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.est_titulo)) },
            )
        }
    ) { inner ->
        val empty = summary.completedDays == 0 && history.isEmpty()
        var tab by remember { mutableStateOf(0) }

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = Space.screen,
                end = Space.screen,
                top = inner.calculateTopPadding() + Space.x2,
                bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Un dato manda: la racha es lo único que cambia lo que haces hoy. El resto vive
            // en pestañas para que no compitan seis bloques hermanos por la misma atención.
            item { StreakHero(summary, empty) }

            if (empty) {
                item {
                    Text(
                        stringResource(Res.string.est_vacio),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                return@LazyColumn
            }

            item {
                // Desplazable a propósito: repartidas a tercios, "Constancia" se partía en dos
                // líneas con el texto del sistema grande. Así cada pestaña ocupa lo que necesita
                // y a tamaños grandes se arrastra en vez de romperse.
                ScrollableTabRow(
                    selectedTabIndex = tab,
                    containerColor = MaterialTheme.colorScheme.background,
                    edgePadding = 0.dp,
                    divider = {}
                ) {
                    listOf(
                        stringResource(Res.string.est_tab_resumen),
                        stringResource(Res.string.est_tab_pesos),
                        stringResource(Res.string.est_tab_musculos),
                        stringResource(Res.string.est_tab_constancia)
                    ).forEachIndexed { i, label ->
                        Tab(
                            selected = tab == i,
                            onClick = { tab = i },
                            text = {
                                Text(
                                    label,
                                    maxLines = 1,
                                    style = if (tab == i) MaterialTheme.typography.titleMedium
                                    else MaterialTheme.typography.bodyLarge
                                )
                            }
                        )
                    }
                }
            }

            when (tab) {
                0 -> {
                    item { SummarySection(summary, volume, gymDays) }
                    item { WeeklySection(weeks) }
                    item { RecordsSection(records, longest, productive) }
                }
                1 -> item { ProgressionSection(progression, oneRm) }
                2 -> item { MuscleLoadSection(cargaMuscular) }
                else -> item { ConsistencySection(trained, history) }
            }
        }
    }
}

/** Racha actual, el dato que de verdad cambia el comportamiento de hoy. */
@Composable
private fun StreakHero(s: Statistics.Summary, empty: Boolean) {
    val app = LocalAppColors.current
    val styles = LocalAppTextStyles.current
    val dark = isSystemInDarkTheme()
    val onHero = if (empty) MaterialTheme.colorScheme.onSurfaceVariant
    else if (dark) Color(0xFF3D0B02) else MaterialTheme.colorScheme.onPrimaryContainer

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .then(
                when {
                    empty -> Modifier.border(
                        1.5.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                        MaterialTheme.shapes.large
                    )
                    dark -> Modifier.background(app.brandGradient)
                    else -> Modifier.background(MaterialTheme.colorScheme.primaryContainer)
                }
            )
            .padding(Space.screen)
    ) {
        Text(stringResource(Res.string.est_racha_actual), style = MaterialTheme.typography.labelMedium, color = onHero)
        Spacer(Modifier.height(Space.x2))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                "${s.currentStreak}",
                style = styles.bigNumber,
                color = if (empty) MaterialTheme.colorScheme.outlineVariant else onHero
            )
            Spacer(Modifier.width(Space.x3))
            Text(
                pluralStringResource(Res.plurals.est_dias_seguidos, s.currentStreak),
                style = MaterialTheme.typography.titleLarge,
                color = onHero,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        if (!empty) {
            Spacer(Modifier.height(Space.x2))
            Text(
                when {
                    s.bestStreak > s.currentStreak ->
                        stringResource(
                            Res.string.est_racha_mejor,
                            s.bestStreak,
                            s.bestStreak - s.currentStreak
                        )
                    s.currentStreak > 0 -> stringResource(Res.string.est_racha_es_la_mejor)
                    else -> stringResource(Res.string.est_racha_empieza)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = onHero
            )
        }
    }
}

/** La gráfica de entrenos por semana, con su explicación. */
@Composable
private fun WeeklySection(weeks: List<Statistics.WeekCount>) {
    Column {
        SectionTitle(stringResource(Res.string.est_entrenos_semana))
        Text(
            stringResource(Res.string.est_entrenos_semana_explicacion),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        WeeklyBars(Statistics.trimLeadingEmpty(weeks))
    }
}

// ------------------------------------------------------------------ Resumen global

@Composable
private fun SummarySection(s: Statistics.Summary, volume: Float, gymDays: Int? = null) {
    Column {
        // La racha y la mejor racha ya viven en el héroe: repetirlas aquí era decir lo mismo
        // dos veces en la misma pantalla.
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                value = "${s.completedDays}/${s.totalDays}",
                label = if (gymDays != null) stringResource(Res.string.est_dias_reto_porcentaje, s.percent)
                else stringResource(Res.string.est_dias_porcentaje, s.percent),
                modifier = Modifier.weight(1f)
            )
            StatTile(
                value = "${s.totalWorkouts}",
                label = if (s.extraWorkouts > 0) stringResource(Res.string.est_entrenos_extra, s.extraWorkouts)
                else stringResource(Res.string.est_entrenos),
                modifier = Modifier.weight(1f)
            )
        }
        // Los días de gimnasio, pequeños y debajo: lo que manda es el reto.
        if (gymDays != null && gymDays > 0) {
            Spacer(Modifier.height(Space.x1))
            Text(
                pluralStringResource(Res.plurals.est_dias_gimnasio, gymDays, gymDays),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = Space.x1)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                value = formatDurationLong(s.totalTrainingSeconds),
                label = stringResource(Res.string.est_tiempo_total),
                modifier = Modifier.weight(1f)
            )
            StatTile(
                value = "${s.totalSets}",
                label = stringResource(Res.string.est_series_totales),
                modifier = Modifier.weight(1f)
            )
        }
        // Los kilos movidos solo aparecen cuando hay con qué contarlos: se suman peso por
        // repeticiones, y los entrenos de antes de que la app guardara las repeticiones no
        // tienen ese dato. Un "0 kg" ahí sería mentira, no un cero.
        if (volume > 0f) {
            Spacer(Modifier.height(12.dp))
            StatTile(
                value = fmtVolume(volume),
                label = stringResource(Res.string.est_kilos_movidos),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

// ----------------------------------------------------------- Progresión de peso

@Composable
private fun ProgressionSection(
    progression: Map<String, List<Statistics.WeightPoint>>,
    oneRm: Map<String, List<Statistics.WeightPoint>>
) {
    Column {
        SectionTitle(stringResource(Res.string.est_progresion))
        Spacer(Modifier.height(4.dp))
        if (progression.isEmpty()) {
            Text(
                stringResource(Res.string.est_progresion_vacia),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return
        }
        // Ejercicio con más puntos como selección inicial (mejor señal de progreso).
        val names = progression.keys.toList()
        val default = remember(progression) {
            names.maxByOrNull { progression[it]?.size ?: 0 } ?: names.first()
        }
        var selected by remember(progression) { mutableStateOf(default) }
        // Kilos o fuerza estimada: la misma gráfica con otra vara de medir. Empieza en kilos,
        // que es lo que se toca en la máquina.
        var quiereFuerza by remember(progression) { mutableStateOf(false) }
        val pesos = progression[selected].orEmpty()
        val fuerzas = oneRm[selected].orEmpty()
        // Con un solo punto no hay curva que enseñar: el conmutador aparece cuando la hay.
        // Al cambiar a un ejercicio sin repeticiones apuntadas se vuelve solo a los kilos.
        val hayFuerza = fuerzas.size >= 2
        val verFuerza = quiereFuerza && hayFuerza
        val points = if (verFuerza) fuerzas else pesos

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            names.forEach { name ->
                FilterChip(
                    selected = name == selected,
                    onClick = { selected = name },
                    label = { Text(Contenido.t(name)) }
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                val first = points.firstOrNull()?.weight
                val last = points.lastOrNull()?.weight
                val max = points.maxOfOrNull { it.weight }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            last?.let { "${fmtWeight(it)} kg" } ?: "—",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            if (verFuerza) stringResource(Res.string.est_fuerza_estimada) else stringResource(Res.string.est_peso_actual),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (first != null && last != null && points.size > 1) {
                        val delta = last - first
                        val sign = if (delta >= 0) "+" else ""
                        Text(
                            stringResource(Res.string.est_desde_el_inicio, "$sign${fmtWeight(delta)}"),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (delta >= 0) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                WeightChart(points)
                Spacer(Modifier.height(8.dp))
                Text(
                    pluralStringResource(Res.plurals.est_registros, points.size, points.size) +
                        (if (max != null) stringResource(Res.string.est_maximo, fmtWeight(max)) else "") +
                        (points.firstOrNull()?.let { stringResource(Res.string.est_desde_el_dia, it.day) } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (hayFuerza) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (verFuerza)
                            stringResource(Res.string.est_fuerza_explicacion)
                        else stringResource(Res.string.est_kilos_enganan),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = { quiereFuerza = !verFuerza }) {
                        Text(if (verFuerza) stringResource(Res.string.est_ver_kilos) else stringResource(Res.string.est_ver_fuerza))
                    }
                }
            }
        }
    }
}

/** Gráfica de línea del peso a lo largo de los días, dibujada con Canvas. */
@Composable
private fun WeightChart(points: List<Statistics.WeightPoint>) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)
    val fill = Brush.verticalGradient(
        listOf(line.copy(alpha = 0.22f), line.copy(alpha = 0.0f))
    )
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(170.dp)
    ) {
        val w = size.width
        val h = size.height
        val vPad = 14f
        val minW = points.minOf { it.weight }
        val maxW = points.maxOf { it.weight }
        val minD = points.first().day
        val maxD = points.last().day

        fun px(day: Int): Float =
            if (maxD == minD) w / 2f else (day - minD).toFloat() / (maxD - minD) * w
        fun py(weight: Float): Float =
            if (maxW == minW) h / 2f else vPad + (1f - (weight - minW) / (maxW - minW)) * (h - 2 * vPad)

        // Líneas guía horizontales (mín, medio, máx).
        for (f in listOf(0f, 0.5f, 1f)) {
            val y = vPad + f * (h - 2 * vPad)
            drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1.5f)
        }

        if (points.size == 1) {
            drawCircle(line, radius = 7f, center = Offset(w / 2f, h / 2f))
            return@Canvas
        }

        val linePath = Path()
        val areaPath = Path().apply { moveTo(px(points.first().day), h - vPad) }
        points.forEachIndexed { i, p ->
            val x = px(p.day)
            val y = py(p.weight)
            if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
            areaPath.lineTo(x, y)
        }
        areaPath.lineTo(px(points.last().day), h - vPad)
        areaPath.close()

        drawPath(areaPath, brush = fill)
        drawPath(linePath, color = line, style = Stroke(width = 5f))
        points.forEach { p ->
            drawCircle(line, radius = 5.5f, center = Offset(px(p.day), py(p.weight)))
        }
    }
}

// ----------------------------------------------------------------- Constancia

@Composable
private fun ConsistencySection(
    trained: Set<LocalDate>,
    history: List<SessionRecord>
) {
    Column {
        val hoy = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val thisWeek = Statistics.workoutsBetween(history, Statistics.weekStart(hoy), hoy)
        val thisMonth = Statistics.workoutsBetween(history, LocalDate(hoy.year, hoy.month, 1), hoy)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("$thisWeek", stringResource(Res.string.est_esta_semana), Modifier.weight(1f))
            StatTile("$thisMonth", stringResource(Res.string.est_este_mes), Modifier.weight(1f))
        }

        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(Res.string.est_ultimas_semanas),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            stringResource(Res.string.est_heatmap_explicacion),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Heatmap(trained)
    }
}

@Composable
private fun WeeklyBars(weeks: List<Statistics.WeekCount>) {
    val maxCount = (weeks.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)
    val barColor = Brush.verticalGradient(listOf(BrandOrange, BrandMagenta))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        val ultima = weeks.lastOrNull()?.weekStart
        weeks.forEach { wc ->
            // La semana en curso se nombra "Esta": es la referencia para leer el resto.
            val esLaActual = wc.weekStart == ultima
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "${wc.count}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (wc.count > 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(90.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    val ratio = wc.count.toFloat() / maxCount
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((90 * ratio).dp.coerceAtLeast(3.dp))
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                            .background(
                                if (wc.count > 0) barColor
                                else Brush.verticalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        MaterialTheme.colorScheme.surfaceVariant
                                    )
                                )
                            )
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (esLaActual) stringResource(Res.string.est_semana_esta)
                    else stringResource(Res.string.est_semana_fecha, wc.weekStart.dayOfMonth, wc.weekStart.monthNumber),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (esLaActual) FontWeight.Bold else FontWeight.Normal,
                    color = if (esLaActual) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Mapa de calor estilo calendario: 13 semanas (columnas) x 7 días (filas). */
@Composable
private fun Heatmap(trained: Set<LocalDate>, weeks: Int = 13) {
    val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
    val gridStart = Statistics.weekStart(today).minus(weeks - 1, DateTimeUnit.WEEK)
    val on = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.surfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (col in 0 until weeks) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in 0..6) {
                    val date = gridStart.plus(col * 7 + row, DateTimeUnit.DAY)
                    val color = when {
                        date > today -> Color.Transparent
                        date in trained -> on
                        else -> off
                    }
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(color)
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(on)
        )
        Text(
            "  " + stringResource(Res.string.est_dia_entrenado),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ------------------------------------------------------------- Carga por músculo

/**
 * Qué se ha llevado cada músculo en la última semana, en SERIES.
 *
 * Es lo único que ningún ejercicio suelto puede decir: la ficha de un press explica que
 * trabaja el pecho, pero solo el acumulado cuenta si llevas tres semanas sin tocar pierna.
 * Se mide en series porque es como se habla de volumen en el gimnasio y porque funciona
 * igual con una prensa de 80 kg que con unas dominadas.
 */
@Composable
private fun MuscleLoadSection(loads: List<MuscleLoad.GroupLoad>) {
    Column {
        SectionTitle(stringResource(Res.string.est_lo_trabajado))
        Spacer(Modifier.height(4.dp))
        if (loads.isEmpty()) {
            Text(
                stringResource(Res.string.est_musculos_vacio),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return
        }
        Text(
            stringResource(Res.string.est_ultimos_7_dias),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val niveles = remember(loads) { MuscleLoad.levels(loads) }
                val fuerte = MaterialTheme.colorScheme.primary
                MuscleMap(
                    levels = niveles,
                    bodyColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                    // Tres tonos del mismo color: cuanto más intenso, más trabajo se ha llevado.
                    levelColors = listOf(
                        fuerte.copy(alpha = 0.30f),
                        fuerte.copy(alpha = 0.60f),
                        fuerte
                    ),
                    separatorColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.widthIn(max = 320.dp)
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(Res.string.est_frente),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        stringResource(Res.string.est_espalda_vista),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(12.dp))
                val tope = loads.first().sets
                loads.forEach { carga ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            MuscleLoad.etiqueta(carga.group),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(0.9f)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1.3f)
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(if (tope <= 0f) 0f else carga.sets / tope)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                        Text(
                            if (carga.sets % 1f == 0f) carga.sets.toInt().toString() else "%.1f".fmt(carga.sets),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            // Sin ancho fijo: con el texto del sistema al 150 % un "19,5" no
                            // cabia en los 36 dp y se partia en dos lineas, y quien cede sitio
                            // tiene que ser la barra, que para eso es elastica.
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .widthIn(min = 36.dp)
                                .padding(start = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(Res.string.est_media_serie),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// -------------------------------------------------------------------- Records

@Composable
private fun RecordsSection(
    records: List<Statistics.ExerciseRecord>,
    longest: SessionRecord?,
    productive: SessionRecord?
) {
    Column {
        SectionTitle(stringResource(Res.string.est_tus_pr))
        Spacer(Modifier.height(10.dp))

        if (records.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        stringResource(Res.string.est_peso_maximo),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    records.take(8).forEach { r ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                Contenido.t(r.exercise),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${fmtWeight(r.weight)} kg",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(Res.string.est_dia_n, r.day),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (longest != null || productive != null) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                longest?.let {
                    RecordTile(
                        emoji = "⏱️",
                        value = formatDurationLong(it.durationSeconds.toLong()),
                        label = stringResource(Res.string.est_sesion_mas_larga, it.dayNumber),
                        modifier = Modifier.weight(1f)
                    )
                }
                productive?.let {
                    RecordTile(
                        emoji = "💪",
                        value = pluralStringResource(Res.plurals.est_series, it.totalSets, it.totalSets),
                        label = stringResource(Res.string.est_sesion_mas_productiva, it.dayNumber),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordTile(emoji: String, value: String, label: String, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(emoji, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// --------------------------------------------------------------------- Comunes

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold
    )
}

/** Formatea un peso: entero si es redondo (50), con un decimal si no (52.5). */
/** 12480,0 -> "12.480 kg"; por debajo del millar, sin separador. */
private fun fmtVolume(kg: Float): String {
    val entero = kg.toLong()
    // Separador de millares del idioma en uso: «12.480» en español, «12,480» en inglés.
    val texto = if (entero >= 1000) "%,d".fmt(entero) else entero.toString()
    return "$texto kg"
}

private fun fmtWeight(w: Float): String =
    if (w == w.toLong().toFloat()) w.toLong().toString()
    else "%.1f".fmt(w)

private fun formatDurationLong(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    return when {
        h > 0 -> "${h} h ${m} min"
        m > 0 -> "$m min"
        else -> "$s s"
    }
}
