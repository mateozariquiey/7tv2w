package io.github.mateozariquiey.seventv2w.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.mateozariquiey.seventv2w.seventv.Channel
import io.github.mateozariquiey.seventv2w.seventv.Emote
import io.github.mateozariquiey.seventv2w.seventv.SevenTvApi
import io.github.mateozariquiey.seventv2w.sticker.BuildResult
import io.github.mateozariquiey.seventv2w.sticker.MAX_STICKERS
import io.github.mateozariquiey.seventv2w.sticker.PackBuilder
import io.github.mateozariquiey.seventv2w.sticker.PackStore
import io.github.mateozariquiey.seventv2w.sticker.StickerException
import io.github.mateozariquiey.seventv2w.sticker.StickerPack
import io.github.mateozariquiey.seventv2w.whatsapp.StickerContentProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException

/** La creación de un pack: en marcha (con su avance) o terminada (con su resultado). */
sealed interface BuildState {
    class Running(val done: Int, val total: Int) : BuildState {
        /** Con todos los emotes convertidos solo queda guardar, y eso ya no se puede cancelar. */
        val saving: Boolean get() = done == total
    }
    class Finished(val result: BuildResult) : BuildState
}

/**
 * El estado de la app y lo que se puede hacer con él. Las pantallas solo pintan estas propiedades
 * y llaman a estas funciones. Sobrevive a los giros de pantalla, pero no a que Android cierre la
 * app, y entonces lo único que queda son los packs, que están en disco.
 */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val http = OkHttpClient()
    private val api = SevenTvApi(http)
    private val store = PackStore(StickerContentProvider.packsFolder(application))
    private val builder = PackBuilder(http, store)

    var packs by mutableStateOf(emptyList<StickerPack>())
        private set

    // Búsqueda de canales.
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
        private set
    /** null mientras no se ha buscado nada. */
    var searchResults by mutableStateOf<List<Channel>?>(null)
        private set

    // Canal abierto y sus emotes.
    var channel by mutableStateOf<Channel?>(null)
        private set
    var loadingEmotes by mutableStateOf(false)
        private set
    var emotes by mutableStateOf(emptyList<Emote>())
        private set
    var showAnimated by mutableStateOf(false)
    var filter by mutableStateOf("")
    /** Si la pestaña de estáticos enseña también los animados, congelados en su imagen fija. */
    var animatedAsStatic by mutableStateOf(false)
        private set

    /**
     * Los emotes elegidos (por su id), uno por pestaña, porque un pack no puede mezclar stickers
     * estáticos y animados. En el de estáticos puede haber emotes animados, que entran en fijo.
     */
    private var selectedStatic by mutableStateOf(emptySet<String>())
    private var selectedAnimated by mutableStateOf(emptySet<String>())
    val selected: Set<String> get() = if (showAnimated) selectedAnimated else selectedStatic

    var build by mutableStateOf<BuildState?>(null)
        private set
    private var buildJob: Job? = null
    private var loadJob: Job? = null

    /** Un aviso o un error para enseñar en un diálogo. */
    var message by mutableStateOf<String?>(null)

    init {
        viewModelScope.launch {
            packs = withContext(Dispatchers.IO) { store.list() }
        }
    }

    fun search() {
        val text = query.trim()
        if (text.isEmpty() || searching) return
        searching = true
        viewModelScope.launch {
            try {
                searchResults = withContext(Dispatchers.IO) { api.searchChannels(text) }
            } catch (e: IOException) {
                message = "No se pudo buscar en 7TV: ${e.message}"
            } finally {
                searching = false
            }
        }
    }

    fun openChannel(opened: Channel) {
        channel = opened
        emotes = emptyList()
        selectedStatic = emptySet()
        selectedAnimated = emptySet()
        filter = ""
        showAnimated = false
        animatedAsStatic = false
        loadingEmotes = true
        // Si había otra carga en marcha, su resultado ya no interesa.
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                emotes = withContext(Dispatchers.IO) { api.channelEmotes(opened.twitchId) }
                loadingEmotes = false
            } catch (e: IOException) {
                // Una carga cancelada también puede acabar en fallo de red, y ese ya no cuenta.
                ensureActive()
                // Se vuelve al inicio: desde ahí se puede tocar el canal otra vez para reintentar.
                channel = null
                message = "No se pudieron cargar los emotes: ${e.message}"
            }
        }
    }

    fun closeChannel() {
        loadJob?.cancel()
        channel = null
    }

    /** Los emotes que se pueden elegir en la pestaña que se está viendo. */
    val tabEmotes: List<Emote>
        get() = when {
            showAnimated -> emotes.filter { it.animated }
            animatedAsStatic -> emotes
            else -> emotes.filter { !it.animated }
        }

    fun showAnimatedAsStatic(show: Boolean) {
        animatedAsStatic = show
        if (!show) {
            // Los animados dejan de verse, así que tampoco pueden quedarse elegidos.
            val animatedIds = emotes.filter { it.animated }.map { it.id }.toSet()
            selectedStatic = selectedStatic - animatedIds
        }
    }

    fun toggle(emote: Emote) {
        val current = selected
        val updated = when {
            emote.id in current -> current - emote.id
            current.size < MAX_STICKERS -> current + emote.id
            else -> return // el pack ya está lleno
        }
        if (showAnimated) selectedAnimated = updated else selectedStatic = updated
    }

    /** Crea un pack con los emotes elegidos en la pestaña que se está viendo. */
    fun createPack(name: String) {
        if (build != null) return
        val animated = showAnimated
        // En el orden en que salen en la cuadrícula.
        val chosen = tabEmotes.filter { it.id in selected }
        build = BuildState.Running(0, chosen.size)
        buildJob = viewModelScope.launch {
            try {
                val result = builder.build(name, animated, chosen) { done ->
                    build = BuildState.Running(done, chosen.size)
                }
                packs = withContext(Dispatchers.IO) { store.list() }
                if (result.pack != null) {
                    if (animated) selectedAnimated = emptySet() else selectedStatic = emptySet()
                    // Al volver al inicio, lo que interesa ver es el pack nuevo y no la búsqueda.
                    searchResults = null
                }
                build = BuildState.Finished(result)
            } catch (e: IOException) {
                build = null
                message = "No se pudo guardar el pack: ${e.message}"
            } catch (e: StickerException) {
                // El icono del pack sale del primer sticker, y generarlo también puede fallar.
                build = null
                message = "No se pudo guardar el pack: ${e.message}"
            }
        }
    }

    fun cancelBuild() {
        val running = build as? BuildState.Running ?: return
        // Mientras se guarda no se cancela, para no dejar un pack creado que se dio por cancelado.
        if (running.saving) return
        buildJob?.cancel()
        build = null
    }

    fun dismissBuildResult() {
        build = null
    }

    fun deletePack(pack: StickerPack) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { store.delete(pack.id) }
            packs = withContext(Dispatchers.IO) { store.list() }
            if (!deleted) message = "No se pudo borrar el pack."
        }
    }

    fun trayIconFile(pack: StickerPack): File = store.trayIconFile(pack)
}
