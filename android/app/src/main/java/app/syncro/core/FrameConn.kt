package app.syncro.core

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLSocket

object Proto {
    const val PORT = 47800
    const val VER = 1
    const val JSON: Int = 1
    const val CHUNK: Int = 2
    const val SCREEN: Int = 3
    const val VIDEO: Int = 4
    const val CAM: Int = 5
    const val MAX = 8 shl 20
    const val MDNS = "_syncro._tcp"
}

class Frame(val type: Int, val data: ByteArray)

/** Conexión TLS con framing [u32 len][u8 tipo][payload], compatible con el agente de Windows. */
class FrameConn(private val sock: SSLSocket, val outgoing: Boolean) {
    val peerFp: String
    private val input: DataInputStream
    private val out: BufferedOutputStream
    private val wlock = Any()
    private val closedFlag = AtomicBoolean(false)
    val isClosed get() = closedFlag.get()

    init {
        sock.soTimeout = 10_000
        sock.startHandshake()
        sock.soTimeout = 0
        sock.tcpNoDelay = true
        sock.keepAlive = true
        val certs = sock.session.peerCertificates
        if (certs.isEmpty()) throw IOException("sin certificado")
        peerFp = Identity.sha256Hex(certs[0].encoded)
        input = DataInputStream(BufferedInputStream(sock.inputStream, 64 * 1024))
        out = BufferedOutputStream(sock.outputStream, 64 * 1024)
    }

    val remoteIp: String get() = (sock.remoteSocketAddress as? InetSocketAddress)?.address?.hostAddress ?: ""

    fun setReadTimeout(ms: Int) { runCatching { sock.soTimeout = ms } }

    private fun write(type: Int, vararg parts: ByteArray, extraOff: Int = 0, extraLen: Int = -1, extra: ByteArray? = null): Boolean {
        if (isClosed) return false
        var n = 1
        for (p in parts) n += p.size
        val el = if (extra != null) (if (extraLen < 0) extra.size else extraLen) else 0
        n += el
        return try {
            synchronized(wlock) {
                out.write(byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte(), type.toByte()))
                for (p in parts) out.write(p)
                if (extra != null) out.write(extra, extraOff, el)
                out.flush()
            }
            true
        } catch (e: IOException) { close(); false }
    }

    fun send(m: JSONObject): Boolean = write(Proto.JSON, m.toString().toByteArray())

    fun sendChunk(xid: Int, data: ByteArray, off: Int, len: Int): Boolean =
        write(Proto.CHUNK, byteArrayOf((xid ushr 24).toByte(), (xid ushr 16).toByte(), (xid ushr 8).toByte(), xid.toByte()),
            extra = data, extraOff = off, extraLen = len)

    fun sendScreen(jpeg: ByteArray): Boolean = write(Proto.SCREEN, jpeg)
    /** Fragmento H.264 (Annex B). El primer byte indica si es fotograma clave. */
    fun sendVideo(key: Boolean, nal: ByteArray): Boolean = write(Proto.VIDEO, byteArrayOf(if (key) 1 else 0), extra = nal)
    fun sendCam(jpeg: ByteArray): Boolean = write(Proto.CAM, jpeg)

    fun read(): Frame {
        val n = input.readInt()
        if (n < 1 || n > Proto.MAX) throw IOException("frame inválido")
        val t = input.readUnsignedByte()
        val b = ByteArray(n - 1)
        input.readFully(b)
        return Frame(t, b)
    }

    fun close() {
        if (closedFlag.compareAndSet(false, true)) runCatching { sock.close() }
    }
}

fun json(vararg p: Pair<String, Any?>): JSONObject = JSONObject().apply { p.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }
