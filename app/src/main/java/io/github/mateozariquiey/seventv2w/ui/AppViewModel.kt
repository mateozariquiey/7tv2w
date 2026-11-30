package io.github.mateozariquiey.seventv2w.ui

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.mateozariquiey.seventv2w.R
import io.github.mateozariquiey.seventv2w.seventv.Channel
import io.github.mateozariquiey.seventv2w.seventv.Emote
import io.github.mateozariquiey.seventv2w.seventv.EmoteKind
import io.github.mateozariquiey.seventv2w.seventv.SevenTvApi
import io.github.mateozariquiey.seventv2w.seventv.SevenTvException
import io.github.mateozariquiey.seventv2w.sticker.BuildResult
import io.github.mateozariquiey.seventv2w.sticker.MAX_STICKERS
import io.github.mateozariquiey.seventv2w.sticker.PackBuilder
import io.github.mateozariquiey.seventv2w.sticker.PackStore
import io.github.mateozariquiey.seventv2w.sticker.StickerException
import io.github.mateozariquiey.seventv2w.sticker.StickerPack
import io.github.mateozariquiey.seventv2w.whatsapp.StickerContentProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    // Los emotes que se están viendo salen de un canal o de la búsqueda en todo 7TV.
    var channel by mutableStateOf<Channel?>(null)
        private set
    var exploring by mutableStateOf(false)
        private set
    val browsing: Boolean get() = channel != null || exploring

    var loadingEmotes by mutableStateOf(false)
        private set
    var emotes by mutableStateOf(emptyList<Emote>())
        private set
    /** La búsqueda en todo 7TV llega por páginas. */
    var canLoadMore by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    private var page = 1

    var showAnimated by mutableStateOf(false)
        private set
    /** En un canal filtra sus emotes por nombre. En todo 7TV es lo que se busca. */
    var filter by mutableStateOf("")
        private set
    /** Si la pestaña de estáticos enseña también los animados, congelados en su imagen fija. */
    var animatedAsStatic by mutableStateOf(false)
        private set
    /** Si la pestaña de animados enseña también los estáticos, que entran como animación quieta. */
    var staticInAnimated by mutableStateOf(false)
        private set
    /** Si la cuadrícula enseña solo los emotes elegidos, para repasarlos o quitar alguno. */
    var showOnlySelected by mutableStateOf(false)
        private set

    /**
     * Los emotes elegidos, en el orden en que se eligieron. Se conservan al cambiar de canal o de
     * búsqueda, para poder juntar en un pack emotes de varios sitios. Hay una lista por pestaña
     * porque WhatsApp no deja mezclar stickers estáticos y animados en un pack. En la de estáticos
     * puede haber emotes animados, que entran en fijo, y en la de animados, estáticos, que entran
     * como una animación quieta.
     */
    private var selectedStatic by mutableStateOf(emptyList<Emote>())
    private var selectedAnimated by mutableStateOf(emptyList<Emote>())
    val selected: List<Emote> get() = if (showAnimated) selectedAnimated else selectedStatic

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
                message = getString(R.string.search_failed, describe(e))
            } finally {
                searching = false
            }
        }
    }

    fun openChannel(opened: Channel) {
        exploring = false
        channel = opened
        emotes = emptyList()
        canLoadMore = false
        filter = ""
        showOnlySelected = false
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
                message = getString(R.string.load_emotes_failed, describe(e))
            }
        }
    }

    /** Abre la búsqueda en todo 7TV, que empieza por los emotes más usados. */
    fun explore() {
        channel = null
        exploring = true
        filter = ""
        showOnlySelected = false
        reloadExplored()
    }

    /** Sale del canal o de la búsqueda en todo 7TV. Los emotes elegidos se conservan. */
    fun closeBrowsing() {
        loadJob?.cancel()
        loadingMore = false
        channel = null
        exploring = false
    }

    fun changeFilter(text: String) {
        filter = text
        // Se espera un momento antes de buscar, para no pedir con cada letra.
        if (exploring) reloadExplored(delayMs = SEARCH_DELAY_MS)
    }

    fun selectTab(animated: Boolean) {
        if (showAnimated == animated) return
        showAnimated = animated
        showOnlySelected = false
        if (exploring) reloadExplored()
    }

    fun showAnimatedAsStatic(show: Boolean) {
        animatedAsStatic = show
        // Si los animados dejan de verse, tampoco pueden quedarse elegidos.
        if (!show) selectedStatic = selectedStatic.filter { !it.animated }
        if (exploring) reloadExplored()
    }

    fun showStaticInAnimated(show: Boolean) {
        staticInAnimated = show
        if (!show) selectedAnimated = selectedAnimated.filter { it.animated }
        if (exploring) reloadExplored()
    }

    fun toggleShowOnlySelected() {
        showOnlySelected = !showOnlySelected && selected.isNotEmpty()
    }

    /** Vuelve a pedir la primera página de la búsqueda en todo 7TV, con lo que haya ahora en pantalla. */
    private fun reloadExplored(delayMs: Long = 0) {
        loadJob?.cancel()
        emotes = emptyList()
        canLoadMore = false
        loadingMore = false
        loadingEmotes = true
        val text = filter
        val kind = exploredKind()
        loadJob = viewModelScope.launch {
            delay(delayMs)
            try {
                val result = withContext(Dispatchers.IO) { api.searchEmotes(text, kind, page = 1) }
                page = 1
                emotes = result.emotes
                canLoadMore = result.hasMore
            } catch (e: IOException) {
                ensureActive()
                message = getString(R.string.search_failed, describe(e))
            }
            loadingEmotes = false
        }
    }

    /** Añade la página siguiente de la búsqueda en todo 7TV. */
    fun loadMore() {
        if (!exploring || !canLoadMore || loadingMore || loadingEmotes) return
        loadingMore = true
        val text = filter
        val kind = exploredKind()
        val next = page + 1
        loadJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { api.searchEmotes(text, kind, next) }
                page = next
                // Una página puede traer emotes que ya estaban, porque junta dos búsquedas.
                emotes = (emotes + result.emotes).distinctBy { it.id }
                canLoadMore = result.hasMore
            } catch (e: IOException) {
                ensureActive()
                message = getString(R.string.load_more_failed, describe(e))
            }
            loadingMore = false
        }
    }

    private fun exploredKind(): EmoteKind = when {
        showAnimated -> if (staticInAnimated) EmoteKind.ANY else EmoteKind.ANIMATED
        animatedAsStatic -> EmoteKind.ANY
        else -> EmoteKind.STATIC
    }

    /** Los emotes que enseña la cuadrícula. */
    val visibleEmotes: List<Emote>
        get() {
            if (showOnlySelected) return selected
            val ofTab = when {
                showAnimated -> if (staticInAnimated) emotes else emotes.filter { it.animated }
                animatedAsStatic -> emotes
                else -> emotes.filter { !it.animated }
            }
            // En todo 7TV el texto ya lo ha aplicado la búsqueda, que también mira las etiquetas.
            return if (exploring) ofTab else ofTab.filter { it.name.contains(filter.trim(), ignoreCase = true) }
        }

    fun toggle(emote: Emote) {
        val current = selected
        val updated = when {
            current.any { it.id == emote.id } -> current.filter { it.id != emote.id }
            current.size < MAX_STICKERS -> current + emote
            else -> return // el pack ya está lleno
        }
        if (showAnimated) selectedAnimated = updated else selectedStatic = updated
        if (updated.isEmpty()) showOnlySelected = false
    }

    /** Crea un pack con los emotes elegidos en la pestaña que se está viendo. */
    fun createPack(name: String) {
        if (build != null) return
        val animated = showAnimated
        val chosen = selected
        build = BuildState.Running(0, chosen.size)
        buildJob = viewModelScope.launch {
            try {
                val result = builder.build(name, animated, chosen) { done ->
                    build = BuildState.Running(done, chosen.size)
                }
                packs = withContext(Dispatchers.IO) { store.list() }
                if (result.pack != null) {
                    if (animated) selectedAnimated = emptyList() else selectedStatic = emptyList()
                    showOnlySelected = false
                    // Al volver al inicio, lo que interesa ver es el pack nuevo y no la búsqueda.
                    searchResults = null
                }
                build = BuildState.Finished(result)
            } catch (e: IOException) {
                build = null
                message = getString(R.string.save_pack_failed, describe(e))
            } catch (e: StickerException) {
                // El icono del pack sale del primer sticker, y generarlo también puede fallar.
                build = null
                message = getString(R.string.save_pack_failed, getString(e.reason.textRes(), e.detail.orEmpty()))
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
            if (!deleted) message = getString(R.string.delete_pack_failed)
        }
    }

    fun trayIconFile(pack: StickerPack): File = store.trayIconFile(pack)

    private fun getString(@StringRes id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    /** Lo que se sabe de un fallo de red, para ponerlo detrás de la frase que lo explica. */
    private fun describe(e: IOException): String = when (e) {
        is SevenTvException -> when (e.problem) {
            SevenTvException.Problem.HTTP_ERROR -> getString(R.string.seventv_http_error, e.detail.orEmpty())
            SevenTvException.Problem.UNEXPECTED_RESPONSE -> getString(R.string.seventv_unexpected_response)
            SevenTvException.Problem.ERROR_MESSAGE -> getString(R.string.seventv_error_message, e.detail.orEmpty())
        }
        else -> e.message.toString()
    }

    private companion object {
        const val SEARCH_DELAY_MS = 400L
    }
}
