package app.syncro

import app.syncro.core.*
import java.io.BufferedInputStream
import java.io.File
import java.net.Socket
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import org.junit.Assert.*
import org.junit.Test

/** TV falsa con los mismos mensajes y números de campo que una Android TV real. */
private class FakeTv(val tls: TvCert) {
    val keys = LinkedBlockingQueue<Int>(); val longs = LinkedBlockingQueue<String>(); val texts = LinkedBlockingQueue<String>(); val links = LinkedBlockingQueue<String>()
    val pairL = (tls.ssl.serverSocketFactory.createServerSocket(0) as SSLServerSocket).apply { wantClientAuth = true }
    val remoteL = (tls.ssl.serverSocketFactory.createServerSocket(0) as SSLServerSocket).apply { wantClientAuth = true }
    @Volatile var code = ""

    private fun u(b: java.math.BigInteger): ByteArray { val a = b.toByteArray(); return if (a.size > 1 && a[0] == 0.toByte()) a.copyOfRange(1, a.size) else a }
    fun hash(cli: RSAPublicKey, tail: String): ByteArray {
        val srv = tls.cert.publicKey as RSAPublicKey
        val md = MessageDigest.getInstance("SHA-256")
        md.update(u(cli.modulus)); md.update(u(cli.publicExponent)); md.update(u(srv.modulus)); md.update(u(srv.publicExponent))
        md.update(ByteArray(2) { tail.substring(it * 2, it * 2 + 2).toInt(16).toByte() })
        return md.digest()
    }
    fun pickCode(cli: RSAPublicKey) { code = "%02X".format(hash(cli, "BEEF")[0].toInt() and 0xff) + "BEEF" }

    init {
        Thread { while (true) { val s = pairL.accept() as SSLSocket; Thread { runCatching { pair(s) }.onFailure { System.err.println("FakeTv pair: $it") } }.start() } }.apply { isDaemon = true }.start()
        Thread { while (true) { val s = remoteL.accept() as SSLSocket; Thread { runCatching { remote(s) }.onFailure { System.err.println("FakeTv remote: $it") } }.start() } }.apply { isDaemon = true }.start()
    }

    private fun polo(p: ByteArray) = cat(pbInt(1, 2), pbInt(2, 200), p)

    private fun pair(s: SSLSocket) {
        val ins = BufferedInputStream(s.inputStream); val os = s.outputStream
        while (true) {
            val fs = parsePb(readFrame(ins))
            when {
                fs.f(10) != null -> writeFrame(os, polo(pbBytes(11, pbStr(1, "TCL"))))
                fs.f(20) != null -> writeFrame(os, polo(pbBytes(20, pbInt(3, 2))))
                fs.f(30) != null -> writeFrame(os, polo(pbBytes(31, ByteArray(0))))
                fs.f(40) != null -> {
                    val got = parsePb(fs.f(40)!!.b!!).f(1)!!.b!!
                    val cli = s.session.peerCertificates[0].publicKey as RSAPublicKey
                    val want = hash(cli, code.substring(2))
                    if (got.contentEquals(want)) writeFrame(os, polo(pbBytes(41, pbBytes(1, want)))) else writeFrame(os, cat(pbInt(1, 2), pbInt(2, 402)))
                }
            }
        }
    }

    private fun remote(s: SSLSocket) {
        val ins = BufferedInputStream(s.inputStream); val os = s.outputStream
        val dev = cat(pbStr(1, "TCL-55"), pbStr(2, "TCL"), pbStr(6, "9.9"))
        writeFrame(os, pbBytes(1, cat(pbInt(1, 615), pbBytes(2, dev))))
        while (true) {
            val fs = parsePb(readFrame(ins))
            when {
                fs.f(1) != null -> {
                    writeFrame(os, pbBytes(2, pbInt(1, 615))); writeFrame(os, pbBytes(40, pbInt(1, 1)))
                    writeFrame(os, pbBytes(50, cat(pbInt(6, 100), pbInt(7, 30), pbInt(8, 0))))
                    writeFrame(os, pbBytes(20, pbBytes(1, cat(pbInt(1, 7), pbStr(12, "com.netflix.ninja")))))
                    writeFrame(os, pbBytes(8, pbInt(1, 42)))
                }
                fs.f(10) != null -> { val k = parsePb(fs.f(10)!!.b!!); if (k.f(2)?.v == 3L) keys.add(k.f(1)!!.v.toInt()) else longs.add("${k.f(1)!!.v}:${k.f(2)?.v}") }
                fs.f(21) != null -> { val e = parsePb(parsePb(fs.f(21)!!.b!!).f(3)!!.b!!); texts.add(parsePb(e.f(2)!!.b!!).f(3)!!.b!!.decodeToString()) }
                fs.f(90) != null -> links.add(parsePb(fs.f(90)!!.b!!).f(1)!!.b!!.decodeToString())
            }
        }
    }
}

class TvTest {
    private fun tmp() = File.createTempFile("tvtest", "").let { it.delete(); it.mkdirs(); it }

    @Test fun pairAndControl() {
        val tv = FakeTv(TvCert.loadOrCreate(tmp()))
        TvPorts.pair = tv.pairL.localPort; TvPorts.remote = tv.remoteL.localPort
        val me = TvCert.loadOrCreate(tmp())
        tv.pickCode(me.cert.publicKey as RSAPublicKey)

        // código mal tecleado
        val bad = TvPairing.start("127.0.0.1", me)
        val e = runCatching { bad.finish("000000") }.exceptionOrNull()
        assertTrue("debía rechazar: $e", e?.message?.contains("incorrecto") == true)
        // código correcto (en minúsculas también vale)
        TvPairing.start("127.0.0.1", me).finish(tv.code.lowercase())

        val r = TvRemote.connect("127.0.0.1", me)
        Thread.sleep(300)
        val st = r.state
        assertTrue(st.on); assertEquals(30, st.vol); assertEquals(100, st.volMax); assertFalse(st.muted)
        assertEquals("TCL-55", st.model); assertEquals("TCL", st.vendor); assertEquals("com.netflix.ninja", st.app)
        r.key("vol_up"); assertEquals(24, tv.keys.poll(2, TimeUnit.SECONDS))
        r.key("power"); assertEquals(26, tv.keys.poll(2, TimeUnit.SECONDS))
        assertTrue(runCatching { r.key("nada") }.isFailure)
        r.text("hola ñ"); assertEquals("hola ñ", tv.texts.poll(2, TimeUnit.SECONDS))
        r.launch("https://www.youtube.com"); assertEquals("https://www.youtube.com", tv.links.poll(2, TimeUnit.SECONDS))
        r.close(); assertFalse(r.alive)
    }

    /** El router le cambió la IP a la TV: se encuentra por su nombre (mDNS) y se actualiza sola. */
    @Test fun relocatesWhenIpChanges() {
        val tv = FakeTv(TvCert.loadOrCreate(tmp()))
        TvPorts.pair = tv.pairL.localPort; TvPorts.remote = tv.remoteL.localPort
        val d = tmp()
        File(d, "tvs.json").writeText("""[{"id":"tvX","name":"Sala","host":"vieja-ip.invalid","paired":true,"svc":"Android TV Sala"}]""")
        Tv.init(d, force = true)
        Tv.mdns = { listOf(TvFound("Otra TV", "10.9.9.9"), TvFound("Android TV Sala", "127.0.0.1")) }
        try {
            Tv.send("tvX", "key", "vol_up")
            assertEquals(24, tv.keys.poll(15, TimeUnit.SECONDS))
            assertEquals("127.0.0.1", Tv.state.value.first().dev.host)
            assertTrue(File(d, "tvs.json").readText().contains("127.0.0.1"))
            Tv.send("tvX", "long_start", "ok"); Tv.send("tvX", "long_end", "ok")
            assertEquals("23:1", tv.longs.poll(5, TimeUnit.SECONDS)); assertEquals("23:2", tv.longs.poll(5, TimeUnit.SECONDS))
        } finally { Tv.mdns = { emptyList() }; Tv.remove("tvX") }
    }

    /** Relé: TV de la casa vistas a través de otro equipo; se ocultan si la misma TV ya está conectada directo. */
    @Test fun relayMerge() {
        val pc = Device("pc1", "PC casa", "windows", "", true, null, emptyList(), 0, false, false, false, canRpc = true, caps = org.json.JSONObject().put("tvrelay", true))
        val a = org.json.JSONArray().put(org.json.JSONObject().put("id", "tv9").put("name", "Living").put("host", "192.168.1.50").put("paired", true).put("online", true)
            .put("st", org.json.JSONObject().put("vol", 12).put("volMax", 100).put("hasVol", true)))
        val rem = TvHub.parse(pc, a)
        assertEquals("r|pc1|tv9", rem[0].dev.id); assertEquals("Living · vía PC casa", rem[0].dev.name); assertEquals(12, rem[0].st.vol); assertTrue(rem[0].online)
        val localOff = TvView(TvDev("tvA", "Living", "192.168.1.50", true), false, TvState())
        assertEquals(2, TvHub.merge(listOf(localOff), rem).size)               // fuera de casa: se ve la remota
        assertEquals(1, TvHub.merge(listOf(localOff.copy(online = true)), rem).size) // en casa y conectada: solo la propia
    }

    @Test fun secretValidation() {
        val k = TvCert.loadOrCreate(tmp()).cert.publicKey as RSAPublicKey
        assertTrue(runCatching { TvPairing.secretFor(k, k, "12") }.exceptionOrNull()?.message?.contains("6 caracteres") == true)
        assertTrue(runCatching { TvPairing.secretFor(k, k, "ZZZZZZ") }.exceptionOrNull()?.message?.contains("0-9") == true)
    }
}
