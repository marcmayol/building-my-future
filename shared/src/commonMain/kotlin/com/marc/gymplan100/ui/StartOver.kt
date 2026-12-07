package com.marc.gymplan100.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.marc.gymplan100.shared.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Confirmación de volver al día 1 a mitad de reto. Sale desde Mis planes y desde el aviso de
 * la portada tras un parón; los dos dicen lo mismo, así que es un solo diálogo.
 *
 * Pide confirmación porque el reto vuelve a contar desde cero, aunque no se borre nada: el
 * texto lo dice para que nadie tenga miedo de perder lo hecho.
 */
@Composable
fun StartOverDialog(
    daysDone: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.plan_start_over_title)) },
        text = { Text(pluralStringResource(Res.plurals.plan_start_over_body, daysDone, daysDone)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(Res.string.plan_start_over)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.plan_cancel)) }
        }
    )
}
