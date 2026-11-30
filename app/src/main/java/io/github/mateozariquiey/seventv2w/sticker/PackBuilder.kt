package io.github.mateozariquiey.seventv2w.sticker

import io.github.mateozariquiey.seventv2w.seventv.Emote
import io.github.mateozariquiey.seventv2w.webp.WebpFormatException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Un emote que se quedó fuera del pack, con el motivo y, a veces, un detalle técnico sin traducir. */
class FailedEmote(val name: String, val reason: FailureReason, val detail: String? = null)

/** [pack] es null si no salieron stickers suficientes para formar un pack. */
class BuildResult(val pack: StickerPack?, val failed: List<FailedEmote>)

/** Descarga los emotes elegidos, los convierte en stickers y guarda el pack. */
class PackBuilder(private val http: OkHttpClient, private val store: PackStore) {

    private class Converted(val emoteName: String, val sticker: ByteArray)

    /**
     * Crea un pack con [emotes]. En un pack de estáticos, de los emotes animados se usa su imagen
     * fija, y en uno de animados, los estáticos entran como una animación quieta. Llama a [onProgress] con el número de emotes terminados cada vez
     * que acaba uno. Los emotes que fallan se dejan fuera y se devuelven en el resultado.
     */
    suspend fun build(
        name: String,
        animated: Boolean,
        emotes: List<Emote>,
        onProgress: (done: Int) -> Unit,
    ): BuildResult = coroutineScope {
        // Varios a la vez para tardar menos, pero pocos, porque cada conversión usa bastante memoria.
        val turns = Semaphore(PARALLEL_CONVERSIONS)
        var done = 0
        val results = emotes.map { emote ->
            async(Dispatchers.Default) {
                val result = turns.withPermit { runCatchingExceptCancellation { convert(emote, animated) } }
                // onProgress toca el estado de la interfaz, así que se llama en el hilo principal.
                withContext(Dispatchers.Main) { onProgress(++done) }
                emote to result
            }
        }.awaitAll()

        val converted = results.mapNotNull { (_, result) -> result.getOrNull() }
        val failed = results.mapNotNull { (emote, result) ->
            result.exceptionOrNull()?.let { error ->
                if (error is StickerException) {
                    FailedEmote(emote.name, error.reason, error.detail)
                } else if (error is WebpFormatException) {
                    // El archivo no es un WebP bien formado.
                    FailedEmote(emote.name, FailureReason.UNREADABLE_IMAGE)
                } else {
                    // Un fallo que no se esperaba: se enseña su mensaje tal cual, si lo tiene.
                    FailedEmote(emote.name, FailureReason.UNKNOWN, error.message)
                }
            }
        }
        if (converted.size < MIN_STICKERS) return@coroutineScope BuildResult(null, failed)

        val pack = withContext(Dispatchers.IO) {
            store.create(
                name = name,
                animated = animated,
                stickers = converted.map { it.emoteName to it.sticker },
                // El icono es el primer sticker en pequeño.
                trayIcon = StickerConverter.trayIcon(converted.first().sticker),
            )
        }
        BuildResult(pack, failed)
    }

    private suspend fun convert(emote: Emote, animated: Boolean): Converted {
        // runInterruptible corta la descarga si se cancela la creación del pack.
        val moving = animated && emote.animated
        val url = if (moving) emote.fullUrl else emote.staticUrl
        val source = runInterruptible(Dispatchers.IO) { download(url) }
        val sticker = when {
            moving -> StickerConverter.convertAnimated(source)
            animated -> StickerConverter.convertStaticAsAnimated(source)
            else -> StickerConverter.convertStatic(source)
        }
        return Converted(emote.name, sticker)
    }

    private fun download(url: String): ByteArray {
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw StickerException(FailureReason.DOWNLOAD_HTTP_ERROR, response.code.toString())
                }
                // Se lee con tope, para que una respuesta descomunal no agote la memoria.
                val source = response.body!!.source()
                if (source.request(MAX_DOWNLOAD_BYTES + 1)) throw StickerException(FailureReason.DOWNLOAD_TOO_BIG)
                return source.buffer.readByteArray()
            }
        } catch (e: IOException) {
            throw StickerException(FailureReason.DOWNLOAD_FAILED, e.message.toString())
        }
    }

    /**
     * Como runCatching, pero deja pasar la cancelación, que no es un fallo del emote sino la
     * orden de parar todo.
     */
    private inline fun <T> runCatchingExceptCancellation(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private companion object {
        const val PARALLEL_CONVERSIONS = 3

        /** El emote más pesado que se ha visto en 7TV ronda los 2 MB. */
        const val MAX_DOWNLOAD_BYTES = 16L * 1024 * 1024
    }
}
