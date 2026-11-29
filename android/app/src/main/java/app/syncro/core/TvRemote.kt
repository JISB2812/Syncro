package app.syncro.core

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager

/*
 * Cliente del protocolo «Android TV Remote v2» (el de la app Google TV). Sin dependencias: protobuf mínimo a mano.
 * Números de campo verificados contra polo.proto y remotemessage.proto (librería androidtvremote2).
 *   Emparejamiento (6467): pairing_request→ack→options→options→configuration→ack → código en la TV → secret→secret_ack
 *   Control (6466): configure⇄configure, set_active, ping/pong, start; luego tecla / texto / enlace de app.
 * Idéntico al cliente de Windows (desktop/tvremote.go).
 */

object TvPorts { @Volatile var pair = 6467; @Volatile var remote = 6466 }

// ---------- protobuf mínimo ----------

private fun varint(v0: Long): ByteArray {
    val o = ByteArrayOutputStream(); var v = v0
    while (v >= 0x80 || v < 0) { o.write(((v and 0x7f) or 0x80).toInt()); v = v ushr 7 }
    o.write(v.toInt()); return o.toByteArray()
}
internal fun pbInt(f: Int, v: Long) = varint(f.toLong() shl 3) + varint(v)
internal fun pbBytes(f: Int, v: ByteArray) = varint((f.toLong() shl 3) or 2) + varint(v.size.toLong()) + v
internal fun pbStr(f: Int, s: String) = pbBytes(f, s.toByteArray())
internal fun cat(vararg p: ByteArray): ByteArray { val o = ByteArrayOutputStream(); p.forEach { o.write(it) }; return o.toByteArray() }

internal class PbField(val num: Int, val v: Long, val b: ByteArray?)

internal fun parsePb(src: ByteArray): List<PbField> {
    val out = ArrayList<PbField>(); var i = 0
    fun rv(): Long? { var r = 0L; var s = 0; while (i < src.size && s < 70) { val x = src[i++].toInt() and 0xff; r = r or ((x and 0x7f).toLong() shl s); if (x < 0x80) return r; s += 7 }; return null }
    while (i < src.size) {
        val tag = rv() ?: break
        val num = (tag ushr 3).toInt()
        when ((tag and 7).toInt()) {
            0 -> out.add(PbField(num, rv() ?: break, null))
            2 -> { val l = (rv() ?: break).toInt(); if (l < 0 || i + l > src.size) break; out.add(PbField(num, 0, src.copyOfRange(i, i + l))); i += l }
            1 -> i += 8
            5 -> i += 4
            else -> break
        }
    }
    return out
}
internal fun List<PbField>.f(n: Int) = firstOrNull { it.num == n }

internal fun writeFrame(os: OutputStream, body: ByteArray) { os.write(varint(body.size.toLong()) + body); os.flush() }
internal fun readFrame(ins: InputStream): ByteArray {
    var len = 0L; var shift = 0
    while (true) {
        val b = ins.read(); if (b < 0) throw EOFException()
        len = len or ((b and 0x7f).toLong() shl shift)
        if (b < 0x80) break
        shift += 7; if (shift > 28) throw IOException("longitud inválida")
    }
    if (len > 1_048_576) throw IOException("trama demasiado grande")
    val buf = ByteArray(len.toInt()); DataInputStream(ins).readFully(buf); return buf
}

// ---------- certificado cliente RSA (la TV calcula el código con su módulo/exponente) ----------

class TvCert(val key: PrivateKey, val cert: X509Certificate) {
    val ssl: SSLContext by lazy {
        val pw = "x".toCharArray()
        val ks = KeyStore.getInstance("PKCS12").apply { load(null, null); setKeyEntry("me", key, pw, arrayOf(cert)) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, pw) }
        SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, arrayOf<TrustManager>(Identity.TrustAll), SecureRandom()) }
    }

    companion object {
        fun loadOrCreate(dir: File): TvCert {
            dir.mkdirs()
            val kf = File(dir, "tv_key.der"); val cf = File(dir, "tv_cert.der")
            if (!kf.exists() || !cf.exists()) {
                val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                val name = X500Name("CN=syncro"); val now = System.currentTimeMillis()
                val b = JcaX509v3CertificateBuilder(name, BigInteger.valueOf(1000), Date(now - 3_600_000L), Date(now + 10L * 365 * 86_400_000L), name, kp.public)
                b.addExtension(Extension.basicConstraints, false, BasicConstraints(0))
                b.addExtension(Extension.subjectAlternativeName, false, GeneralNames(GeneralName(GeneralName.dNSName, "syncro")))
                val cert = JcaX509CertificateConverter().getCertificate(b.build(JcaContentSignerBuilder("SHA256withRSA").build(kp.private)))
                kf.writeBytes(kp.private.encoded); cf.writeBytes(cert.encoded)
            }
            val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(kf.readBytes()))
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(cf.inputStream()) as X509Certificate
            return TvCert(key, cert)
        }
    }
}

/** Conexión TLS a la TV. El socket se enlaza a la red Wi‑Fi (Tv.bindNet): así no sale por datos móviles ni por la VPN. */
internal fun open(host: String, port: Int, c: TvCert, timeout: Int = 4000): SSLSocket {
    val raw = java.net.Socket()
    try {
        runCatching { Tv.bindNet(raw, host) }
        raw.connect(InetSocketAddress(host, port), timeout)
        raw.tcpNoDelay = true; raw.keepAlive = true
        val s = c.ssl.socketFactory.createSocket(raw, host, port, true) as SSLSocket
        s.soTimeout = 10_000
        s.startHandshake()
        return s
    } catch (e: Exception) { runCatching { raw.close() }; throw IOException("no se pudo conectar a la TV (${e.message})") }
}

private fun unsigned(b: BigInteger): ByteArray { val a = b.toByteArray(); return if (a.size > 1 && a[0] == 0.toByte()) a.copyOfRange(1, a.size) else a }

// ---------- emparejamiento ----------

class TvPairing private constructor(private val sock: SSLSocket, private val me: TvCert) {
    private val ins = BufferedInputStream(sock.inputStream)
    private val outs = sock.outputStream

    fun close() { runCatching { sock.close() } }

    /** SHA256(mód. cliente, exp. cliente, mód. TV, exp. TV, código[2:]); su primer byte debe ser los 2 primeros dígitos del código. */
    fun finish(code: String) {
        try {
            val sec = secretFor(me.cert.publicKey as RSAPublicKey, sock.session.peerCertificates[0].publicKey as? RSAPublicKey
                ?: throw IOException("certificado de la TV no soportado"), code)
            writeFrame(outs, polo(pbBytes(40, pbBytes(1, sec))))
            val fs = parsePb(readFrame(ins))
            if (fs.f(2)?.v?.let { it != 200L } == true) throw IOException("la TV rechazó el código")
            if (fs.f(41) == null) throw IOException("respuesta inesperada de la TV")
        } catch (e: java.net.SocketTimeoutException) { throw IOException("la TV no confirmó el emparejamiento") }
        finally { close() }
    }

    companion object {
        private fun polo(payload: ByteArray) = cat(pbInt(1, 2), pbInt(2, 200), payload)

        fun secretFor(client: RSAPublicKey, server: RSAPublicKey, codeIn: String): ByteArray {
            val code = codeIn.trim().uppercase()
            if (code.length != 6) throw IOException("el código tiene 6 caracteres")
            if (!code.all { it in '0'..'9' || it in 'A'..'F' }) throw IOException("el código solo tiene dígitos 0-9 y letras A-F")
            val raw = ByteArray(3) { code.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            val md = MessageDigest.getInstance("SHA-256")
            md.update(unsigned(client.modulus)); md.update(unsigned(client.publicExponent))
            md.update(unsigned(server.modulus)); md.update(unsigned(server.publicExponent))
            md.update(raw, 1, 2)
            val sum = md.digest()
            if (sum[0] != raw[0]) throw IOException("código incorrecto")
            return sum
        }

        /** Abre el emparejamiento; al volver, la TV ya muestra el código. */
        /** Un reintento si la TV corta la primera conexión (pasa al despertar o con la red cargada). */
        fun start(host: String, me: TvCert): TvPairing = try { startOnce(host, me) } catch (e: IOException) {
            if (e.message?.startsWith("la TV rechazó") == true) throw e
            Thread.sleep(600); startOnce(host, me)
        }

        private fun startOnce(host: String, me: TvCert): TvPairing {
            val p = TvPairing(open(host, TvPorts.pair, me), me)
            try {
                val enc = cat(pbInt(1, 3), pbInt(2, 6)) // HEXADECIMAL, 6 símbolos
                val steps = listOf(
                    pbBytes(10, cat(pbStr(1, "atvremote"), pbStr(2, "Syncro"))) to 11,
                    pbBytes(20, cat(pbBytes(1, enc), pbInt(3, 1))) to 20,
                    pbBytes(30, cat(pbBytes(1, enc), pbInt(2, 1))) to 31,
                )
                for ((msg, expect) in steps) {
                    writeFrame(p.outs, polo(msg))
                    val fs = try { parsePb(readFrame(p.ins)) } catch (e: IOException) { throw IOException("la TV no respondió al emparejar") }
                    fs.f(2)?.let { if (it.v != 200L) throw IOException("la TV rechazó el emparejamiento (estado ${it.v})") }
                    if (fs.f(expect) == null) throw IOException("respuesta inesperada de la TV (esperaba campo $expect)")
                }
            } catch (e: Exception) { p.close(); throw if (e is IOException) e else IOException(e.message) }
            return p
        }
    }
}

// ---------- control ----------

data class TvState(val on: Boolean = false, val vol: Int = 0, val volMax: Int = 0, val muted: Boolean = false, val hasVol: Boolean = false,
                   val app: String = "", val model: String = "", val vendor: String = "")

val TV_KEYS = mapOf(
    "up" to 19, "down" to 20, "left" to 21, "right" to 22, "ok" to 23, "back" to 4, "home" to 3, "menu" to 82,
    "vol_up" to 24, "vol_down" to 25, "mute" to 164, "power" to 26, "play_pause" to 85, "play" to 126, "pause" to 127,
    "stop" to 86, "next" to 87, "prev" to 88, "rewind" to 89, "ffwd" to 90, "ch_up" to 166, "ch_down" to 167,
    "info" to 165, "guide" to 172, "settings" to 176, "tv_input" to 178, "search" to 84, "enter" to 66, "del" to 67,
    "hdmi1" to 243, "hdmi2" to 244, "hdmi3" to 245, "hdmi4" to 246, "wake" to 224, "sleep" to 223,
    "0" to 7, "1" to 8, "2" to 9, "3" to 10, "4" to 11, "5" to 12, "6" to 13, "7" to 14, "8" to 15, "9" to 16,
    "red" to 183, "green" to 184, "yellow" to 185, "blue" to 186,
    "captions" to 175, "audio_track" to 222, "live_tv" to 170, "dvr" to 173, "last_channel" to 229, "recents" to 187,
    "assist" to 219, "record" to 130, "page_up" to 92, "page_down" to 93, "tv_power" to 177, "bookmark" to 174,
)

class TvRemote private constructor(private val sock: SSLSocket, private val onChange: (TvState) -> Unit) {
    private val ins = BufferedInputStream(sock.inputStream)
    private val outs = sock.outputStream
    private val ready = java.util.concurrent.CountDownLatch(1)
    @Volatile private var st = TvState()
    @Volatile private var imeC = 0
    @Volatile private var imeF = 0
    @Volatile private var feat = WANTED
    @Volatile var alive = true; private set

    val state: TvState get() = st
    fun close() { alive = false; runCatching { sock.close() } }

    @Synchronized private fun send(m: ByteArray) { writeFrame(outs, m) }

    /** dir: 3 = pulsación corta, 1 = empieza pulsación larga, 2 = termina pulsación larga. */
    fun key(name: String, dir: Int = 3) {
        val c = TV_KEYS[name.lowercase()] ?: throw IOException("tecla desconocida: $name")
        send(pbBytes(10, cat(pbInt(1, c.toLong()), pbInt(2, dir.toLong()))))
    }

    fun text(s: String) {
        if (s.isEmpty()) throw IOException("texto vacío")
        val n = s.codePointCount(0, s.length).toLong()
        val obj = cat(pbInt(1, n), pbInt(2, n), pbStr(3, s))
        val edit = cat(pbInt(1, 1), pbBytes(2, obj))
        send(pbBytes(21, cat(pbInt(1, imeC.toLong()), pbInt(2, imeF.toLong()), pbBytes(3, edit))))
    }

    fun launch(link: String) = send(pbBytes(90, pbStr(1, link)))

    private fun loop() {
        try {
            sock.soTimeout = 20_000 // la TV hace ping cada 5 s
            while (alive) {
                val fs = parsePb(readFrame(ins))
                val f = fs.firstOrNull() ?: continue
                val inner = f.b?.let { parsePb(it) } ?: emptyList()
                when (f.num) {
                    1 -> { // remote_configure
                        inner.f(1)?.let { feat = it.v.toInt() and WANTED }
                        inner.f(2)?.b?.let { d -> val di = parsePb(d); st = st.copy(model = di.f(1)?.b?.decodeToString() ?: st.model, vendor = di.f(2)?.b?.decodeToString() ?: st.vendor) }
                        val dev = cat(pbInt(3, 1), pbStr(4, "1"), pbStr(5, "atvremote"), pbStr(6, "1.0.0"))
                        send(pbBytes(1, cat(pbInt(1, feat.toLong()), pbBytes(2, dev))))
                    }
                    2 -> send(pbBytes(2, pbInt(1, feat.toLong())))
                    8 -> send(pbBytes(9, pbInt(1, inner.f(1)?.v ?: 0)))
                    40 -> { st = st.copy(on = (inner.f(1)?.v ?: 0) != 0L); ready.countDown(); onChange(st) }
                    50 -> { st = st.copy(hasVol = true, volMax = inner.f(6)?.v?.toInt() ?: st.volMax, vol = inner.f(7)?.v?.toInt() ?: st.vol, muted = (inner.f(8)?.v ?: 0) != 0L); onChange(st) }
                    20 -> {
                        inner.f(1)?.b?.let { a -> val ai = parsePb(a); ai.f(12)?.b?.let { st = st.copy(app = it.decodeToString()) }; ai.f(1)?.let { imeC = it.v.toInt() } }
                        inner.f(2)?.b?.let { t -> parsePb(t).f(1)?.let { imeF = it.v.toInt() } }
                        onChange(st)
                    }
                    22 -> inner.f(2)?.b?.let { t -> parsePb(t).f(1)?.let { imeF = it.v.toInt() } }
                }
            }
        } catch (_: Exception) { } finally { alive = false; ready.countDown(); runCatching { sock.close() } }
    }

    companion object {
        private const val WANTED = 1 or 2 or 4 or 32 or 64 or 512 // ping, tecla, IME, encendido, volumen, enlaces de app

        /** Abre el control y espera a que la TV esté lista (remote_start). */
        fun connect(host: String, me: TvCert, onChange: (TvState) -> Unit = {}): TvRemote {
            val r = TvRemote(open(host, TvPorts.remote, me), onChange)
            Thread({ r.loop() }, "tv-remote").apply { isDaemon = true }.start()
            if (!r.ready.await(10, java.util.concurrent.TimeUnit.SECONDS) || !r.alive) { r.close(); throw IOException("la TV cerró la conexión (¿hay que volver a emparejar?)") }
            return r
        }
    }
}
