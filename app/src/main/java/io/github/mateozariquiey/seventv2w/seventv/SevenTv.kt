package io.github.mateozariquiey.seventv2w.seventv

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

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

/**
 * 7TV ha contestado con un error o con algo que no se entiende. La interfaz lo explica según
 * [problem], y [detail] (el código HTTP o el mensaje de 7TV) va dentro sin traducir.
 */
class SevenTvException(val problem: Problem, val detail: String? = null, cause: Throwable? = null) :
    IOException(listOfNotNull(problem.name, detail).joinToString(": "), cause) {
    enum class Problem { HTTP_ERROR, UNEXPECTED_RESPONSE, ERROR_MESSAGE }
}

/** Qué emotes se piden al buscar en todo 7TV. */
enum class EmoteKind { STATIC, ANIMATED, ANY }

/** Una página de la búsqueda en todo 7TV. [hasMore] dice si merece la pena pedir la siguiente. */
class EmotePage(val emotes: List<Emote>, val hasMore: Boolean)

/** Un emote de la búsqueda con su puntuación de uso, que es por lo que se ordena. */
class ScoredEmote(val emote: Emote, val score: Double)

/** Cliente de la API pública de 7TV, que no pide autenticación. */
class SevenTvApi(private val http: OkHttpClient) {

    /** Busca canales por nombre. 7TV devuelve coincidencias aproximadas. */
    fun searchChannels(query: String): List<Channel> {
        val response = graphQl("$BASE_URL/gql", SEARCH_QUERY, JSONObject().put("q", query))
        return parsed { parseChannels(response, query) }
    }

    /**
     * Busca emotes en todo 7TV, de los más usados a los menos. Sin texto devuelve los más usados
     * de todos. Con texto junta los que lo llevan en el nombre con los que lo tienen de etiqueta
     * (por ejemplo «cat»), que son dos búsquedas distintas en 7TV. La primera página es la 1.
     */
    fun searchEmotes(text: String, kind: EmoteKind, page: Int): EmotePage {
        val words = text.lowercase(Locale.ROOT).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) {
            val top = emoteSearch(name = null, tags = emptyList(), kind, page)
            return EmotePage(top.map { it.emote }, hasMore = top.size == EMOTES_PER_PAGE)
        }
        val byName = emoteSearch(name = text.trim(), tags = emptyList(), kind, page)
        val byTag = emoteSearch(name = null, tags = words, kind, page)
        return EmotePage(
            emotes = mergeByScore(byName, byTag),
            hasMore = byName.size == EMOTES_PER_PAGE || byTag.size == EMOTES_PER_PAGE,
        )
    }

    private fun emoteSearch(name: String?, tags: List<String>, kind: EmoteKind, page: Int): List<ScoredEmote> {
        // Los emotes que 7TV marca como contenido para adultos se dejan fuera.
        val filters = JSONObject().put("nsfw", false)
        when (kind) {
            EmoteKind.STATIC -> filters.put("animated", false)
            EmoteKind.ANIMATED -> filters.put("animated", true)
            EmoteKind.ANY -> {}
        }
        val variables = JSONObject()
            .put("name", name ?: JSONObject.NULL)
            .put("tags", JSONArray(tags))
            .put("filters", filters)
            .put("page", page)
            .put("perPage", EMOTES_PER_PAGE)
        val response = graphQl(EMOTE_SEARCH_URL, EMOTE_SEARCH_QUERY, variables)
        return parsed { parseEmoteSearch(response) }
    }

    /** Hace una consulta GraphQL y devuelve el texto de la respuesta. */
    private fun graphQl(url: String, query: String, variables: JSONObject): String {
        val body = JSONObject()
            .put("query", query)
            .put("variables", variables)
            .toString()
            .toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url(url).post(body).build()).execute().use { response ->
            if (!response.isSuccessful) throw SevenTvException(SevenTvException.Problem.HTTP_ERROR, response.code.toString())
            return response.body!!.string()
        }
    }

    /** Los emotes del set activo de un canal. Lista vacía si no tiene ninguno. */
    fun channelEmotes(twitchId: String): List<Emote> {
        val request = Request.Builder().url("$BASE_URL/users/twitch/$twitchId").build()
        http.newCall(request).execute().use { response ->
            // 404 es que ese ID de Twitch no tiene cuenta en 7TV.
            if (response.code == 404) return emptyList()
            if (!response.isSuccessful) throw SevenTvException(SevenTvException.Problem.HTTP_ERROR, response.code.toString())
            return parsed { parseEmotes(response.body!!.string()) }
        }
    }

    /** Si la respuesta no tiene la forma esperada, se trata como cualquier otro fallo de 7TV. */
    private inline fun <T> parsed(parse: () -> T): T = try {
        parse()
    } catch (e: JSONException) {
        throw SevenTvException(SevenTvException.Problem.UNEXPECTED_RESPONSE, cause = e)
    }

    private companion object {
        const val BASE_URL = "https://7tv.io/v3"
        const val SEARCH_QUERY =
            "query(\$q: String!) { users(query: \$q) { username display_name avatar_url connections { platform id username } } }"

        // La búsqueda de emotes está en la API nueva de 7TV, que es otra dirección.
        const val EMOTE_SEARCH_URL = "https://api.7tv.app/v4/gql"
        const val EMOTE_SEARCH_QUERY =
            "query(\$name: String, \$tags: [String!]!, \$filters: Filters, \$page: Int, \$perPage: Int!) { emotes { " +
                "search(query: \$name, tags: { tags: \$tags, match: ANY }, filters: \$filters, page: \$page, perPage: \$perPage, " +
                "sort: { sortBy: TOP_ALL_TIME, order: DESCENDING }) " +
                "{ items { id defaultName scores { topAllTime } flags { animated } } } } }"

        /** Cuántos emotes se piden cada vez. 7TV admite hasta 100. */
        const val EMOTES_PER_PAGE = 60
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

/**
 * Lee una página de la búsqueda de emotes. Si 7TV contesta con un error (por ejemplo, por pedir
 * demasiado seguido), lo lanza como fallo.
 */
fun parseEmoteSearch(json: String): List<ScoredEmote> {
    val root = JSONObject(json)
    val errors = root.optJSONArray("errors")
    if (errors != null && errors.length() > 0) {
        throw SevenTvException(SevenTvException.Problem.ERROR_MESSAGE, errors.getJSONObject(0).text("message"))
    }
    val items = root.optJSONObject("data")?.optJSONObject("emotes")?.optJSONObject("search")?.optJSONArray("items")
        ?: return emptyList()
    val result = mutableListOf<ScoredEmote>()
    for (i in 0 until items.length()) {
        val item = items.getJSONObject(i)
        val id = item.getString("id")
        val emote = Emote(
            id = id,
            name = item.getString("defaultName"),
            animated = item.optJSONObject("flags")?.optBoolean("animated") ?: false,
            // La búsqueda no da la carpeta del emote, pero siempre es esta.
            baseUrl = "$EMOTE_CDN_URL/$id",
        )
        result += ScoredEmote(emote, item.optJSONObject("scores")?.optDouble("topAllTime", 0.0) ?: 0.0)
    }
    return result
}

/** Junta varias listas de la búsqueda en una, de más a menos usados y sin repetir emotes. */
fun mergeByScore(vararg lists: List<ScoredEmote>): List<Emote> =
    lists.flatMap { it }.sortedByDescending { it.score }.map { it.emote }.distinctBy { it.id }

private const val EMOTE_CDN_URL = "https://cdn.7tv.app/emote"

/** El texto de un campo, o vacío si falta o es null. En Android, optString devuelve "null" para un null. */
private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)

/** 7TV da algunas direcciones sin protocolo, como `//cdn.7tv.app/emote/…`. */
private fun absoluteUrl(url: String) = if (url.startsWith("//")) "https:$url" else url
