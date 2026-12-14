package com.marc.gymplan100.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json


/**
 * Progreso e historial, separados por plan.
 *
 * Cada plan guarda lo suyo bajo su propio id ("progress_json__<id>"), así se puede cambiar de
 * plan y volver sin mezclar días ni pesos. El plan de la app usaba claves sin id hasta la v1.8;
 * esas se siguen leyendo como respaldo cuando la clave nueva aún no existe, de modo que el
 * progreso de siempre aparece tal cual tras actualizar y nunca se sobrescribe lo viejo.
 *
 * La sesión en curso y el perfil siguen siendo únicos: no dependen del plan.
 */
class ProgressRepository(context: PlatformContext) {

    private val dataStore: DataStore<Preferences> = context.almacenProgreso()

    private val legacyKey = stringPreferencesKey("progress_json")
    private val legacyHistoryKey = stringPreferencesKey("session_history_json")
    private val activeKey = stringPreferencesKey("active_session_json")
    private val profileKey = stringPreferencesKey("user_profile_json")
    private val json = Json { ignoreUnknownKeys = true }

    private fun progressKey(planId: String) = stringPreferencesKey("progress_json__$planId")
    private fun historyKey(planId: String) = stringPreferencesKey("session_history_json__$planId")

    /** El plan al que pertenece lo que se lee y se escribe: el activo en ese momento. */
    private val planId: String get() = PlanData.active.id

    private fun readProgress(prefs: Preferences, planId: String): ProgressState {
        val raw = prefs[progressKey(planId)]
            ?: if (planId == BuiltinPlan.ID) prefs[legacyKey] else null
        if (raw.isNullOrEmpty()) return ProgressState()
        return runCatching { json.decodeFromString<ProgressState>(raw) }.getOrElse { ProgressState() }
    }

    private fun readHistory(prefs: Preferences, planId: String): List<SessionRecord> {
        val raw = prefs[historyKey(planId)]
            ?: if (planId == BuiltinPlan.ID) prefs[legacyHistoryKey] else null
        if (raw.isNullOrEmpty()) return emptyList()
        return runCatching { json.decodeFromString<List<SessionRecord>>(raw) }.getOrElse { emptyList() }
    }

    val progress: Flow<ProgressState> = dataStore.data.map { readProgress(it, planId) }

    suspend fun save(state: ProgressState) {
        val id = planId
        dataStore.edit { prefs ->
            prefs[progressKey(id)] = json.encodeToString(state)
        }
    }

    /** Sesión de entrenamiento en curso (null si no hay ninguna). */
    val activeSession: Flow<ActiveSession?> = dataStore.data.map { prefs ->
        val raw = prefs[activeKey]
        if (raw.isNullOrEmpty()) null
        else runCatching { json.decodeFromString<ActiveSession>(raw) }.getOrNull()
    }

    suspend fun saveActiveSession(session: ActiveSession?) {
        dataStore.edit { prefs ->
            if (session == null) prefs.remove(activeKey)
            else prefs[activeKey] = json.encodeToString(session)
        }
    }

    /**
     * Cambia la sesión en curso leyendo y escribiendo en la misma transacción. Para quien
     * escribe desde fuera de la pantalla (el recuento del reloj llega cuando quiere): con leer
     * y luego guardar, un recuento que se cruza con «Serie hecha» volvería a dejar la serie
     * abierta. Si [transform] devuelve la misma sesión no se escribe nada.
     */
    suspend fun updateActiveSession(transform: (ActiveSession) -> ActiveSession) {
        dataStore.edit { prefs ->
            val raw = prefs[activeKey]
            if (raw.isNullOrEmpty()) return@edit
            val actual = runCatching { json.decodeFromString<ActiveSession>(raw) }.getOrNull() ?: return@edit
            val nueva = transform(actual)
            if (nueva != actual) prefs[activeKey] = json.encodeToString(nueva)
        }
    }

    /** Historial de sesiones finalizadas del plan activo, de más antigua a más reciente. */
    val history: Flow<List<SessionRecord>> = dataStore.data.map { readHistory(it, planId) }

    suspend fun appendHistory(record: SessionRecord) {
        val id = planId
        dataStore.edit { prefs ->
            prefs[historyKey(id)] = json.encodeToString(readHistory(prefs, id) + record)
        }
    }

    /**
     * Progreso de un plan cualquiera, para pintarlo en la lista sin tener que activarlo.
     *
     * Se lee entero y no solo los días hechos porque la tarjeta también dice si el plan está
     * terminado, cuándo, y por qué vuelta va.
     */
    suspend fun progressOf(planId: String): ProgressState =
        readProgress(dataStore.data.first(), planId)

    /** Borra el progreso y el historial de un plan (al borrar el plan). */
    suspend fun clearPlanData(planId: String) {
        dataStore.edit { prefs ->
            prefs.remove(progressKey(planId))
            prefs.remove(historyKey(planId))
        }
    }

    /** Perfil del usuario (peso para las calorías, género para las ilustraciones, reloj). */
    val profile: Flow<UserProfile> = dataStore.data.map { prefs ->
        val raw = prefs[profileKey]
        if (raw.isNullOrEmpty()) UserProfile()
        else runCatching { json.decodeFromString<UserProfile>(raw) }.getOrElse { UserProfile() }
    }

    suspend fun saveProfile(profile: UserProfile) {
        dataStore.edit { prefs ->
            prefs[profileKey] = json.encodeToString(profile)
        }
    }

    // ----------------------------------------------------------- Copia de seguridad

    /**
     * Todas las claves del almacen, tal cual, para la copia de seguridad.
     *
     * Se vuelca entero en vez de campo por campo a proposito: asi lo que guarde una version
     * futura entra solo en la copia. Una lista de campos que hay que acordarse de ampliar es
     * justo como se pierden los datos que creias salvados.
     */
    suspend fun exportAll(): Map<String, String> =
        dataStore.data.first().asMap()
            .mapNotNull { (clave, valor) ->
                (valor as? String)?.let { clave.name to it }
            }
            .toMap()

    /**
     * Restaura una copia: se limpia lo que hay y se escribe lo que trae.
     *
     * Se limpia primero porque restaurar tiene que dejar el telefono como estaba el dia de la
     * copia; si solo se sobrescribiera, un plan borrado despues seguiria vivo y el resultado no
     * seria ni lo de antes ni lo de ahora.
     */
    suspend fun importAll(values: Map<String, String>) {
        dataStore.edit { prefs ->
            prefs.clear()
            values.forEach { (clave, valor) -> prefs[stringPreferencesKey(clave)] = valor }
        }
    }
}
