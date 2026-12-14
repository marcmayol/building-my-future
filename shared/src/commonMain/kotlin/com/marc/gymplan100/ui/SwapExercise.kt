package com.marc.gymplan100.ui

import com.marc.gymplan100.plataforma.platformContext
import com.marc.gymplan100.data.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import com.marc.gymplan100.data.ExerciseGuides
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import com.marc.gymplan100.shared.*
import androidx.compose.ui.unit.dp
import com.marc.gymplan100.data.Contenido
import com.marc.gymplan100.data.CatalogEntry
import com.marc.gymplan100.data.ExerciseCatalog
import com.marc.gymplan100.data.ExerciseImages
import com.marc.gymplan100.data.MyExercises
import com.marc.gymplan100.ui.theme.Space
import com.marc.gymplan100.ui.theme.Touch

/**
 * Las alternativas de la ficha, para HACERLAS y no solo leerlas.
 *
 * Antes la ficha decía «si no tienes pec deck, haz aperturas con mancuernas en banco» y ahí se
 * quedaba: la serie se apuntaba igual como pec deck, con los kilos de las mancuernas mezclados
 * con los de una máquina que no se había tocado. Ahora cada alternativa que la app conoce sale
 * con su dibujo y un botón; al tocarlo, el ejercicio de hoy pasa a ser ese, con su dibujo, su
 * ficha y sus propios pesos.
 *
 * [planName] es el del plan y [currentName] el que se está haciendo (iguales si no hay cambio).
 * [onSwap] recibe el nuevo nombre —o null para volver al del plan— y si hay que recordarlo.
 *
 * Con [today] a false se está mirando un día sin sesión en marcha (la ficha del día): el
 * aviso de lo que hay puesto no dice «hoy». [startSearching] abre ya el buscador, para
 * cuando no hay ninguna alternativa conocida que enseñar.
 */
@Composable
fun SwapSection(
    planName: String,
    currentName: String,
    alternatives: List<String>,
    remembered: Boolean,
    today: Boolean = true,
    startSearching: Boolean = false,
    onSwap: (name: String?, remember: Boolean) -> Unit
) {
    var recordar by remember { mutableStateOf(true) }
    var buscando by remember { mutableStateOf(startSearching) }
    val cambiado = currentName != planName

    Column(verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        if (cambiado) {
            Text(
                stringResource(
                    when {
                        today && remembered -> Res.string.ses_swap_doing_remembered
                        today -> Res.string.ses_swap_doing
                        remembered -> Res.string.ses_swap_day_doing_remembered
                        else -> Res.string.ses_swap_day_doing
                    },
                    Contenido.t(currentName), Contenido.t(planName)
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
            OutlinedButton(onClick = { onSwap(null, false) }, shape = CircleShape) {
                Text(stringResource(Res.string.ses_swap_back_to_plan), maxLines = 1)
            }
        }

        // Solo las que son un ejercicio del catálogo llevan botón; el resto son consejos
        // («hazlas sentado») y se leen como siempre.
        val conocidas = remember(alternatives, currentName) {
            ExerciseCatalog.swapOptions(alternatives, currentName)
        }
        conocidas.forEach { (texto, entrada) ->
            if (entrada == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("•", style = MaterialTheme.typography.bodyMedium)
                    Text(Contenido.t(texto), style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                AlternativeRow(
                    title = Contenido.t(texto).trimEnd('.'),
                    entry = entrada,
                    onPick = { onSwap(entrada.nombre, recordar) }
                )
            }
        }

        TextButton(onClick = { buscando = !buscando }) {
            Text(if (buscando) stringResource(Res.string.ses_swap_close_search) else stringResource(Res.string.ses_swap_did_other), maxLines = 1)
        }
        if (buscando) {
            SwapSearch(currentName = currentName, onPick = { onSwap(it, recordar) })
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { recordar = !recordar }
        ) {
            Checkbox(checked = recordar, onCheckedChange = { recordar = it })
            Text(
                stringResource(Res.string.ses_swap_remember),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * «Alternativa»: elegir otro ejercicio en un toque, sin pasar por la ficha entera.
 *
 * Es la misma sección de la ficha ([SwapSection]) en su propia hoja. Antes, para cambiar un
 * ejercicio había que tocar «Saltar», luego «Hacer otro en su lugar» y bajar la ficha hasta el
 * final; y desde la ficha del día, antes de empezar, no se podía. Se abre desde la serie, desde
 * el descanso (para el ejercicio que viene) y desde cada ejercicio del día.
 *
 * Enseña las alternativas del ejercicio del plan y, si ya se cambió, también las del que se
 * está haciendo. [today], como en [SwapSection].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlternativeSheet(
    planName: String,
    currentName: String,
    remembered: Boolean,
    onSwap: (name: String?, remember: Boolean) -> Unit,
    onDismiss: () -> Unit,
    today: Boolean = true
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = platformContext()
    val alternativas = remember(planName, currentName) {
        // El del plan no se ofrece como una alternativa más: para eso está «Volver al del
        // plan». Se compara por dibujo, que el plan puede llamarlo «Jalón al pecho (polea)» y
        // el catálogo «Jalón al pecho».
        val slugDelPlan = ExerciseImages.slugFor(planName)
        listOf(planName, currentName).distinct()
            .flatMap { ExerciseGuides.forName(context, it)?.alternatives.orEmpty() }
            .filter { texto ->
                val entrada = ExerciseCatalog.matchAlternative(texto)
                entrada == null || (entrada.nombre != planName && entrada.slug != slugDelPlan)
            }
    }
    // Sin ninguna que se pueda hacer con un toque (un ejercicio de un plan propio, sin
    // ficha), lo que queda es buscar: se abre ya, en vez de enseñar una hoja casi vacía. Con
    // el cambio ya hecho no: ahí lo primero es «Volver al del plan», y el buscador lo taparía.
    val sinConocidas = remember(alternativas, currentName) {
        currentName == planName &&
            ExerciseCatalog.swapOptions(alternativas, currentName).none { it.second != null }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(Space.x3)
        ) {
            Text(
                Contenido.t(planName).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(stringResource(Res.string.ses_alt_title), style = MaterialTheme.typography.headlineMedium)
            SwapSection(
                planName = planName,
                currentName = currentName,
                alternatives = alternativas,
                remembered = remembered,
                today = today,
                startSearching = sinConocidas,
                onSwap = onSwap
            )
        }
    }
}

/**
 * Una alternativa: su dibujo, lo que dice la ficha y el botón para hacerla. Sin [entry] es uno
 * de los tuyos, que no tiene dibujo propio (salvo que le hayas dicho a cuál se parece).
 */
@Composable
private fun AlternativeRow(title: String, entry: CatalogEntry?, onPick: () -> Unit) {
    val context = platformContext()
    val nombre = entry?.nombre ?: title
    val dibujo = ExerciseImages.forName(context, nombre, LocalIsFemale.current)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onPick)
            .padding(vertical = Space.x1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.x3)
    ) {
        if (dibujo != null) {
            Image(
                painter = painterResource(dibujo),
                contentDescription = Contenido.t(nombre),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(width = 84.dp, height = 56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White)
            )
        } else if (entry == null) {
            // Uno tuyo sin dibujo: en vez de un hueco, una etiqueta que dice de dónde sale.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(width = 84.dp, height = 56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Text(
                    stringResource(Res.string.ses_swap_yours),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Box(Modifier.size(width = 84.dp, height = 56.dp))
        }
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onPick, modifier = Modifier.heightIn(min = Touch.min)) {
            Text(stringResource(Res.string.ses_swap_do_it), maxLines = 1)
        }
    }
}

/**
 * Buscar en el catálogo entero, o escribir lo que sea. Sin escribir nada propone los del mismo
 * grupo muscular, que es casi siempre lo que se busca: si no hay pec deck, otro de pecho.
 */
@Composable
fun SwapSearch(currentName: String, onPick: (String) -> Unit) {
    var texto by remember { mutableStateOf("") }
    val grupo = remember(currentName) {
        ExerciseImages.slugFor(currentName)?.let { ExerciseCatalog.forSlug(it)?.grupo }
    }
    val resultados = remember(texto, grupo) {
        val q = ExerciseCatalog.tokens(texto)
        if (q.isEmpty()) {
            ExerciseCatalog.all.filter { it.grupo == grupo && it.nombre != currentName }.take(12)
        } else {
            // Se busca por el nombre en castellano y por el que se enseña (en inglés, si toca).
            ExerciseCatalog.all.filter { e ->
                listOf(e.nombre, Contenido.t(e.nombre)).any { n ->
                    ExerciseCatalog.tokens(n).let { t -> q.all { p -> t.any { it.startsWith(p) } } }
                }
            }
                .take(20)
        }
    }
    // Los que te inventaste, primero: si ya lo escribiste un día, no hay que volver a hacerlo.
    val tuyos = remember(texto) {
        MyExercises.search(texto, if (texto.isBlank()) 6 else 8).filter { it != currentName }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.x1)) {
        OutlinedTextField(
            value = texto,
            onValueChange = { texto = it },
            label = { Text(stringResource(Res.string.ses_swap_search_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (tuyos.isNotEmpty()) {
            Text(
                stringResource(Res.string.ses_swap_your_exercises),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            tuyos.forEach { nombre ->
                AlternativeRow(title = nombre, entry = null, onPick = { onPick(nombre) })
            }
        }
        if (texto.isBlank() && grupo != null && resultados.isNotEmpty()) {
            Text(
                stringResource(Res.string.ses_swap_others_of, stringResource(ExerciseCatalog.groupLabelRes(grupo)).lowercase()),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        resultados.forEach { e ->
            AlternativeRow(title = Contenido.t(e.nombre), entry = e, onPick = { onPick(e.nombre) })
        }
        val escrito = texto.trim()
        if (escrito.isNotEmpty() &&
            resultados.none {
                it.nombre.equals(escrito, ignoreCase = true) || Contenido.t(it.nombre).equals(escrito, ignoreCase = true)
            } &&
            tuyos.none { it.equals(escrito, ignoreCase = true) }
        ) {
            // Lo que no está en el catálogo también vale: se apunta con su nombre, solo que
            // sin dibujo ni ficha (la ficha ofrecerá buscarlo en vídeo). Y se queda guardado
            // entre tus ejercicios para la próxima vez.
            TextButton(onClick = { onPick(Contenido.clave(escrito)) }) {
                Text(stringResource(Res.string.ses_swap_log_as, escrito), maxLines = 2)
            }
        }
    }
}
