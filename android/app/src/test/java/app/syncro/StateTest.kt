package app.syncro

import app.syncro.core.DevStatus
import app.syncro.core.Device
import app.syncro.ui.cmdState
import app.syncro.ui.statePills
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StateTest {
    private fun dev(sx: String, online: Boolean = true) = Device("x", "Tel", "android", "m", online, DevStatus(bat = 50, sx = JSONObject(sx)), emptyList(), 0, false, false, false)

    @Test fun roundTrip() {
        val s = DevStatus.from(DevStatus(bat = 10, sx = JSONObject("""{"torch":true,"vol":40}""")).toJson())!!
        assertTrue(s.sx.getBoolean("torch")); assertEquals(40, s.sx.getInt("vol"))
        assertEquals(0, DevStatus.from(JSONObject("""{"bat":5}"""))!!.sx.length()) // equipos antiguos sin sx
    }

    @Test fun labels() {
        val d = dev("""{"torch":true,"muted":false,"vol":60,"ring":1,"bri":45,"dnd":false,"play":true}""")
        assertEquals("Encendida" to true, cmdState(d, "torch"))
        assertEquals("Con sonido" to false, cmdState(d, "mute"))
        assertEquals("60 %" to false, cmdState(d, "vol_up"))
        assertEquals("Vibración" to true, cmdState(d, "ringer"))
        assertEquals("45 %" to false, cmdState(d, "brightness_up"))
        assertEquals("Desactivado" to false, cmdState(d, "dnd"))
        assertEquals("Reproduciendo" to true, cmdState(d, "play"))
        assertNull(cmdState(d, "wifi"))           // sin dato → sin etiqueta
        assertNull(cmdState(dev("""{"torch":true}""", online = false), "torch")) // sin conexión → no se afirma nada
    }

    @Test fun pills() {
        val p = statePills(dev("""{"torch":false,"muted":true,"bri":30}""")).map { it.first }
        assertTrue("Linterna apagada" in p); assertTrue("Sonido silenciado" in p); assertTrue("Brillo 30 %" in p)
        assertTrue(statePills(dev("{}", true)).isEmpty())
    }
}
