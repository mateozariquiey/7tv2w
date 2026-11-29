package io.github.mateozariquiey.seventv2w.seventv

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** Un canal de Twitch que tiene cuenta en 7TV. */
class Channel(
    val twitchId: String,
    val login: String,
    val displayName: String,
    val avatarUrl: String?,
)

class Emote(
    val id: String,
    val name: String,
    val animated: Boolean,
    /** Dirección de la carpeta del emote en el CDN de 7TV, sin el nombre del archivo. */
    private val baseUrl: String,
) {
    /** La imagen más grande que hay (hasta 128 px de alto), de la que sale el sticker. */
    val fullUrl: String get() = "$baseUrl/4x.webp"

    /**
     * Imagen para la cuadrícula. La de los animados se mueve y es la mediana, porque la grande
     * pesa cientos de KB. La grande de los estáticos pesa muy poco.
     */
    val thumbnailUrl: String get() = if (animated) "$baseUrl/2x.webp" else fullUrl

    /**
     * El emote como imagen fija. De los animados, 7TV guarda aparte el primer fotograma, que es
     * lo que se usa para meter un animado en un pack de estáticos.
     */
    val staticUrl: String get() = if (animated) "$baseUrl/4x_static.webp" else fullUrl
}

/** Cliente de la API pública de 7TV, que no pide autenticación. */
class SevenTvApi(private val http: OkHttpClient) {

    /** Busca canales por nombre. 7TV devuelve coincidencias aproximadas. */
    fun searchChannels(query: String): List<Channel> {
        val body = JSONObject()
            .put("query", SEARCH_QUERY)
            .put("variables", JSONObject().put("q", query))
            .toString()
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("$BASE_URL/gql").post(body).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("7TV respondió ${response.code}")
            return parsed { parseChannels(response.body!!.string(), query) }
        }
    }

    /** Los emotes del set activo de un canal. Lista vacía si no tiene ninguno. */
    fun channelEmotes(twitchId: String): List<Emote> {
        val request = Request.Builder().url("$BASE_URL/users/twitch/$twitchId").build()
        http.newCall(request).execute().use { response ->
            // 404 es que ese ID de Twitch no tiene cuenta en 7TV.
            if (response.code == 404) return emptyList()
            if (!response.isSuccessful) throw IOException("7TV respondió ${response.code}")
            return parsed { parseEmotes(response.body!!.string()) }
        }
    }

    /** Si la respuesta no tiene la forma esperada, se trata como cualquier otro fallo de 7TV. */
    private inline fun <T> parsed(parse: () -> T): T = try {
        parse()
    } catch (e: JSONException) {
        throw IOException("7TV respondió algo inesperado", e)
    }

    private companion object {
        const val BASE_URL = "https://7tv.io/v3"
        const val SEARCH_QUERY =
            "query(\$q: String!) { users(query: \$q) { username display_name avatar_url connections { platform id username } } }"
    }
}

/**
 * Lee la respuesta de la búsqueda. Solo se queda con los usuarios que tienen un canal de Twitch
 * enlazado, y pone primero el que se llama exactamente como lo buscado.
 */
fun parseChannels(json: String, query: String): List<Channel> {
    val users = JSONObject(json).optJSONObject("data")?.optJSONArray("users") ?: return emptyList()
    val channels = mutableListOf<Channel>()
    for (i in 0 until users.length()) {
        val user = users.getJSONObject(i)
        val connections = user.optJSONArray("connections") ?: continue
        val twitch = (0 until connections.length())
            .map { connections.getJSONObject(it) }
            .firstOrNull { it.text("platform") == "TWITCH" } ?: continue
        channels += Channel(
            twitchId = twitch.getString("id"),
            login = twitch.text("username").ifEmpty { user.text("username") },
            displayName = user.text("display_name").ifEmpty { user.text("username") },
            avatarUrl = user.text("avatar_url").ifEmpty { null }?.let(::absoluteUrl),
        )
    }
    val wanted = query.trim().lowercase()
    return channels.distinctBy { it.twitchId }.sortedByDescending { it.login.lowercase() == wanted }
}

/** Lee los emotes de la respuesta de `users/twitch/<id>`. */
fun parseEmotes(json: String): List<Emote> {
    // Un canal puede tener cuenta en 7TV sin set activo (emote_set a null) o con el set vacío.
    val emotes = JSONObject(json).optJSONObject("emote_set")?.optJSONArray("emotes") ?: return emptyList()
    val result = mutableListOf<Emote>()
    for (i in 0 until emotes.length()) {
        val emote = emotes.getJSONObject(i)
        val data = emote.optJSONObject("data") ?: continue
        val hostUrl = data.optJSONObject("host")?.text("url").orEmpty()
        if (hostUrl.isEmpty()) continue
        result += Emote(
            id = emote.getString("id"),
            // El nombre de fuera es el que le ha puesto el canal, que puede no ser el original.
            name = emote.getString("name"),
            animated = data.optBoolean("animated"),
            baseUrl = absoluteUrl(hostUrl),
        )
    }
    return result.distinctBy { it.id }
}

/** El texto de un campo, o vacío si falta o es null. En Android, optString devuelve "null" para un null. */
private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)

/** 7TV da algunas direcciones sin protocolo, como `//cdn.7tv.app/emote/…`. */
private fun absoluteUrl(url: String) = if (url.startsWith("//")) "https:$url" else url
