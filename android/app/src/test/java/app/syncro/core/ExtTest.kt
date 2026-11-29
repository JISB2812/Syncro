package app.syncro.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ExtTest {
    @Test fun backupRoundtripAndTamper() {
        val plain = "contenido secreto".toByteArray()
        val sealed = Ext.seal(plain, "clave-123")
        assertArrayEquals(plain, Ext.open(sealed, "clave-123"))
        assertNull(Ext.open(sealed, "otra"))
        val bad = sealed.copyOf().also { it[it.size - 3] = (it[it.size - 3].toInt() xor 1).toByte() }
        assertNull(Ext.open(bad, "clave-123"))
        assertNull(Ext.open("basura".toByteArray(), "x"))
    }

    @Test fun quietHours() {
        assertTrue(Ext.inQuiet("23:30", "22:00", "07:00")); assertTrue(Ext.inQuiet("03:00", "22:00", "07:00"))
        assertFalse(Ext.inQuiet("12:00", "22:00", "07:00")); assertTrue(Ext.inQuiet("12:00", "09:00", "13:00"))
        assertFalse(Ext.inQuiet("13:00", "09:00", "13:00")); assertFalse(Ext.inQuiet("12:00", "", ""))
    }

    @Test fun persistence() {
        val f = File.createTempFile("ext", ".json")
        val e = Ext(f)
        e.update { it.copy(routines = listOf(ARoutine("a", "Cine", "🎬", listOf(AStep("pc", "vol_down", wait = 200)))), favs = listOf("b1"), lang = "en", fontScale = 1.3f,
            readLater = listOf(RLItem("1", "https://x.test", "X", ts = 5)), devStyle = mapOf("p" to "#fff"), quietFrom = "22:00", quietTo = "07:00") }
        val r = Ext(f).d
        assertEquals("Cine", r.routines[0].name); assertEquals(200, r.routines[0].steps[0].wait); assertEquals("en", r.lang)
        assertEquals(1.3f, r.fontScale, 0.001f); assertEquals("https://x.test", r.readLater[0].url); assertEquals("#fff", r.devStyle["p"]); assertEquals(listOf("b1"), r.favs)
    }

    @Test fun previewParse() {
        val p = Preview.parse("""<html><head><title>Hola &amp; adiós</title><meta property="og:title" content="Título OG"><meta property="og:description" content="Desc"><meta property="og:image" content="/i.png"></head></html>""", "https://s.test/a/b")
        assertEquals("Título OG", p.title); assertEquals("Desc", p.desc); assertEquals("https://s.test/i.png", p.img)
        assertEquals("Hola & adiós", Preview.parse("<title>Hola &amp; adiós</title>").title)
    }

    @Test fun voiceParsing() {
        fun dev(id: String, n: String, pl: String) = Device(id, n, pl, "", true, null, emptyList(), 0, false, false, false)
        val devs = listOf(dev("pc", "Mi PC", "windows"), dev("tel", "Pixel", "android"))
        val r = listOf(ARoutine("r", "Modo película"))
        assertEquals(VoiceAction.Cmd("pc", "lock", "", "Bloquear"), Voice.parse("Bloquea el PC", devs, r))
        assertEquals(VoiceAction.Cmd("tel", "vol_up", "", "Volumen +"), Voice.parse("sube el volumen del móvil", devs, r))
        assertEquals(VoiceAction.Open("pc", "spotify"), Voice.parse("abre Spotify en el pc", devs, r))
        assertEquals(VoiceAction.Routine("r", "Modo película"), Voice.parse("activa modo película", devs, r))
        assertEquals(VoiceAction.None, Voice.parse("cuéntame un chiste", devs, r))
    }
}
