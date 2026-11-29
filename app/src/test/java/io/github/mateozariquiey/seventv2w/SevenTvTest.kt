package io.github.mateozariquiey.seventv2w

import io.github.mateozariquiey.seventv2w.seventv.mergeByScore
import io.github.mateozariquiey.seventv2w.seventv.parseChannels
import io.github.mateozariquiey.seventv2w.seventv.parseEmoteSearch
import io.github.mateozariquiey.seventv2w.seventv.parseEmotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Las respuestas son recortes de las de verdad de 7TV, con la misma forma. */
class SevenTvTest {
    @Test
    fun `se queda con los canales de Twitch y pone primero el nombre exacto`() {
        val json = """
            {"data":{"users":[
              {"username":"x_qc","display_name":"x_qc","avatar_url":"",
               "connections":[{"platform":"KICK","id":"3299508","username":"x_qc"}]},
              {"username":"xqc247","display_name":"xQc247","avatar_url":"//cdn.7tv.app/user/1/avatar.webp",
               "connections":[{"platform":"TWITCH","id":"1530094543","username":"xqc247"}]},
              {"username":"xqc","display_name":"xQc","avatar_url":"https://static-cdn.jtvnw.net/xqc.jpeg",
               "connections":[{"platform":"KICK","id":"676","username":"xqc"},
                              {"platform":"TWITCH","id":"71092938","username":"xqc"}]}
            ]}}
        """

        val channels = parseChannels(json, query = " XQC ")

        assertEquals(listOf("71092938", "1530094543"), channels.map { it.twitchId })
        assertEquals("xqc", channels[0].login)
        assertEquals("xQc", channels[0].displayName)
        assertEquals("https://static-cdn.jtvnw.net/xqc.jpeg", channels[0].avatarUrl)
        assertEquals("https://cdn.7tv.app/user/1/avatar.webp", channels[1].avatarUrl)
    }

    @Test
    fun `no repite canales ni emotes`() {
        val user = """{"username":"a","display_name":"A","avatar_url":"",
            "connections":[{"platform":"TWITCH","id":"1","username":"a"}]}"""
        val emote = """{"id":"e1","name":"Hmm","data":{"animated":false,"host":{"url":"//cdn.7tv.app/emote/e1"}}}"""

        assertEquals(1, parseChannels("""{"data":{"users":[$user,$user]}}""", "a").size)
        assertEquals(1, parseEmotes("""{"emote_set":{"emotes":[$emote,$emote]}}""").size)
    }

    @Test
    fun `una búsqueda sin resultados da una lista vacía`() {
        assertTrue(parseChannels("""{"data":{"users":[]}}""", "nadie").isEmpty())
        assertTrue(parseChannels("""{"data":null,"errors":[{"message":"x"}]}""", "nadie").isEmpty())
    }

    @Test
    fun `un canal sin avatar no tiene dirección de avatar`() {
        val json = """{"data":{"users":[{"username":"a","display_name":"","avatar_url":"",
            "connections":[{"platform":"TWITCH","id":"1","username":"a"}]}]}}"""

        val channel = parseChannels(json, "a").single()

        assertNull(channel.avatarUrl)
        assertEquals("a", channel.displayName)
    }

    @Test
    fun `un campo a null cuenta como vacío`() {
        val json = """{"data":{"users":[{"username":"a","display_name":null,"avatar_url":null,
            "connections":[{"platform":"TWITCH","id":"1","username":"a"}]}]}}"""

        val channel = parseChannels(json, "a").single()

        assertNull(channel.avatarUrl)
        assertEquals("a", channel.displayName)
    }

    @Test
    fun `lee los emotes del set del canal`() {
        val json = """
            {"id":"71092938","platform":"TWITCH","username":"xqc","emote_set":{"id":"s","emotes":[
              {"id":"01G3WEGZN0000ET2J0MQP5YJ0G","name":"GAMBA","flags":0,
               "data":{"id":"01G3WEGZN0000ET2J0MQP5YJ0G","name":"GAMBAoriginal","animated":true,
                       "host":{"url":"//cdn.7tv.app/emote/01G3WEGZN0000ET2J0MQP5YJ0G","files":[]}}},
              {"id":"01F6MA6Y100002B6P5MWZ5D916","name":"Hmm","flags":0,
               "data":{"id":"01F6MA6Y100002B6P5MWZ5D916","name":"Hmm","animated":false,
                       "host":{"url":"//cdn.7tv.app/emote/01F6MA6Y100002B6P5MWZ5D916","files":[]}}},
              {"id":"roto","name":"SinDatos"}
            ]}}
        """

        val emotes = parseEmotes(json)

        assertEquals(listOf("GAMBA", "Hmm"), emotes.map { it.name })
        assertEquals(listOf(true, false), emotes.map { it.animated })
        assertEquals("https://cdn.7tv.app/emote/01G3WEGZN0000ET2J0MQP5YJ0G/4x.webp", emotes[0].fullUrl)
        assertEquals("https://cdn.7tv.app/emote/01G3WEGZN0000ET2J0MQP5YJ0G/2x.webp", emotes[0].thumbnailUrl)
        // La imagen fija de un animado es un archivo aparte, y la de un estático, el propio emote.
        assertEquals("https://cdn.7tv.app/emote/01G3WEGZN0000ET2J0MQP5YJ0G/4x_static.webp", emotes[0].staticUrl)
        assertEquals(emotes[1].fullUrl, emotes[1].staticUrl)
    }

    @Test
    fun `un canal sin set activo o con el set vacío no tiene emotes`() {
        assertTrue(parseEmotes("""{"id":"1","emote_set":null}""").isEmpty())
        assertTrue(parseEmotes("""{"id":"1"}""").isEmpty())
        assertTrue(parseEmotes("""{"id":"1","emote_set":{"id":"s"}}""").isEmpty())
        assertTrue(parseEmotes("""{"id":"1","emote_set":{"id":"s","emotes":[]}}""").isEmpty())
    }

    @Test
    fun `lee una página de la búsqueda en todo 7TV`() {
        val json = """
            {"data":{"emotes":{"search":{"items":[
              {"id":"01F6MQ33FG000FFJ97ZB8MWV52","defaultName":"catJAM","scores":{"topAllTime":284858},"flags":{"animated":true}},
              {"id":"01F6NMMEER00015NVG2J8ZH77N","defaultName":"Sadge","scores":{"topAllTime":203310},"flags":{"animated":false}}
            ]}}}}
        """

        val found = parseEmoteSearch(json)

        assertEquals(listOf("catJAM", "Sadge"), found.map { it.emote.name })
        assertEquals(listOf(true, false), found.map { it.emote.animated })
        assertEquals(listOf(284858.0, 203310.0), found.map { it.score })
        assertEquals("https://cdn.7tv.app/emote/01F6MQ33FG000FFJ97ZB8MWV52/4x.webp", found[0].emote.fullUrl)
    }

    @Test
    fun `una búsqueda sin resultados da una lista vacía y un error de 7TV es un fallo`() {
        assertTrue(parseEmoteSearch("""{"data":{"emotes":{"search":{"items":[]}}}}""").isEmpty())

        val error = assertThrows(IOException::class.java) {
            parseEmoteSearch("""{"data":null,"errors":[{"message":"RATE_LIMIT_EXCEEDED rate limit exceeded"}]}""")
        }
        assertTrue(error.message!!.contains("RATE_LIMIT_EXCEEDED"))
    }

    @Test
    fun `junta la búsqueda por nombre y por etiqueta de más a menos usados y sin repetir`() {
        fun scored(id: String, score: Double) = parseEmoteSearch(
            """{"data":{"emotes":{"search":{"items":[{"id":"$id","defaultName":"$id","scores":{"topAllTime":$score},"flags":{"animated":false}}]}}}}""",
        ).single()
        val byName = listOf(scored("cat", 1000.0), scored("catJAM", 900.0))
        val byTag = listOf(scored("HUH", 5000.0), scored("catJAM", 900.0), scored("meow", 10.0))

        assertEquals(listOf("HUH", "cat", "catJAM", "meow"), mergeByScore(byName, byTag).map { it.id })
    }
}
