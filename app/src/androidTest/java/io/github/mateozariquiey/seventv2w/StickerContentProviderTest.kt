package io.github.mateozariquiey.seventv2w

import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.mateozariquiey.seventv2w.sticker.PackStore
import io.github.mateozariquiey.seventv2w.sticker.StickerPack
import io.github.mateozariquiey.seventv2w.whatsapp.StickerContentProvider
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException

/**
 * Pregunta al ContentProvider lo mismo que pregunta WhatsApp, con las direcciones y las columnas
 * de su documentación. El test corre dentro de la propia app, así que no necesita el permiso.
 */
@RunWith(AndroidJUnit4::class)
class StickerContentProviderTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = PackStore(StickerContentProvider.packsFolder(context))
    private val base = "content://${StickerContentProvider.authority(context)}"
    private lateinit var pack: StickerPack

    private val stickers = listOf("uno" to byteArrayOf(1, 1), "dos" to byteArrayOf(2, 2, 2), "tres" to byteArrayOf(3))
    private val trayIcon = byteArrayOf(9, 9, 9, 9)

    @Before
    fun createPack() {
        pack = store.create("Pack de prueba", animated = true, stickers = stickers, trayIcon = trayIcon)
    }

    @After
    fun deletePack() {
        store.delete(pack.id)
    }

    private fun query(path: String): Cursor = context.contentResolver.query(Uri.parse("$base/$path"), null, null, null, null)!!

    private fun read(path: String): ByteArray =
        context.contentResolver.openInputStream(Uri.parse("$base/$path"))!!.use { it.readBytes() }

    private fun Cursor.text(column: String) = getString(getColumnIndexOrThrow(column))

    @Test
    fun describeElPack() {
        for (path in listOf("metadata", "metadata/${pack.id}")) {
            query(path).use { cursor ->
                // En la lista general puede haber más packs: se busca el de prueba.
                var found = false
                while (cursor.moveToNext()) {
                    if (cursor.text("sticker_pack_identifier") != pack.id) continue
                    found = true
                    assertEquals("Pack de prueba", cursor.text("sticker_pack_name"))
                    assertEquals("7tv2w", cursor.text("sticker_pack_publisher"))
                    assertEquals("tray.png", cursor.text("sticker_pack_icon"))
                    assertEquals("1", cursor.text("image_data_version"))
                    assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow("animated_sticker_pack")))
                    assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow("whatsapp_will_not_cache_stickers")))
                }
                assertTrue("el pack sale en $path", found)
            }
        }
    }

    @Test
    fun listaLosStickersConEmojiYTexto() {
        query("stickers/${pack.id}").use { cursor ->
            val rows = generateSequence { if (cursor.moveToNext()) cursor else null }
                .map { Triple(it.text("sticker_file_name"), it.text("sticker_emoji"), it.text("sticker_accessibility_text")) }
                .toList()

            assertEquals(listOf("01.webp", "02.webp", "03.webp"), rows.map { it.first })
            assertTrue(rows.all { it.second.isNotEmpty() })
            assertEquals(listOf("uno", "dos", "tres"), rows.map { it.third })
        }
    }

    @Test
    fun entregaLosArchivosDelPack() {
        assertArrayEquals(byteArrayOf(2, 2, 2), read("stickers_asset/${pack.id}/02.webp"))
        assertArrayEquals(trayIcon, read("stickers_asset/${pack.id}/tray.png"))
        assertEquals("image/webp", context.contentResolver.getType(Uri.parse("$base/stickers_asset/${pack.id}/02.webp")))
        assertEquals("image/png", context.contentResolver.getType(Uri.parse("$base/stickers_asset/${pack.id}/tray.png")))
    }

    @Test
    fun soloSeAbrenParaLeer() {
        // Android no exige el permiso de lectura a quien abre para escribir, así que esos modos
        // no pueden devolver nada. (Que sin permiso no se lee se comprueba desde fuera, con adb.)
        val uri = Uri.parse("$base/stickers_asset/${pack.id}/01.webp")
        for (mode in listOf("w", "rw", "wt", "wa", "rwt")) {
            assertThrows("modo $mode", SecurityException::class.java) {
                context.contentResolver.openFileDescriptor(uri, mode)
            }
        }
        context.contentResolver.openFileDescriptor(uri, "r")!!.close()
    }

    @Test
    fun unPackQueNoExisteSaleVacio() {
        query("metadata/no_existe").use { assertEquals(0, it.count) }
        query("stickers/no_existe").use { assertEquals(0, it.count) }
    }

    @Test
    fun noEntregaArchivosQueElPackNoDeclara() {
        // Un archivo privado de la app, fuera de la carpeta del pack.
        val secret = File(context.filesDir, "secreto.txt").apply { writeText("privado") }
        try {
            val attempts = listOf(
                "stickers_asset/${pack.id}/pack.json",
                "stickers_asset/${pack.id}/04.webp",
                "stickers_asset/${pack.id}/..%2F..%2Fsecreto.txt",
                "stickers_asset/..%2F..%2Ffiles/secreto.txt",
                "stickers_asset/no_existe/01.webp",
            )
            for (path in attempts) {
                val opened = try {
                    context.contentResolver.openInputStream(Uri.parse("$base/$path"))?.use { it.readBytes() }
                } catch (e: FileNotFoundException) {
                    null
                }
                assertNull("no debería entregar $path", opened)
            }
        } finally {
            secret.delete()
        }
    }

    @Test
    fun alBorrarElPackDejaDeSalir() {
        store.delete(pack.id)

        query("metadata/${pack.id}").use { assertEquals(0, it.count) }
        assertFalse(store.list().any { it.id == pack.id })
        assertFalse(File(StickerContentProvider.packsFolder(context), pack.id).exists())
    }
}
