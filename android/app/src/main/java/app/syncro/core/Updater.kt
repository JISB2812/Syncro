package app.syncro.core

import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Actualizaciones privadas: el repositorio público solo contiene paquetes cifrados (AES-256-GCM)
 * y un manifiesto firmado (Ed25519). Sin las claves de la app, los archivos son ilegibles.
 */
object Updater {
    @Volatile var base = "https://github.com/JISB2812/sx-dist/releases/latest/download/"

    fun openBox(name: String, data: ByteArray): ByteArray {
        if (data.size < 28) throw IOException("paquete corrupto")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(Keys.aes, "AES"), GCMParameterSpec(128, data, 0, 12))
        c.updateAAD(name.toByteArray())
        return c.doFinal(data, 12, data.size - 12)
    }

    fun fetch(name: String, limit: Long, progress: ((Long, Long) -> Unit)? = null): ByteArray {
        var url = URL(base + name)
        repeat(6) {
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "Syncro")
            val code = c.responseCode
            if (code in 300..399) { url = URL(url, c.getHeaderField("Location")); c.disconnect(); return@repeat }
            if (code == 404) throw IOException("404: el servidor de actualizaciones de Syncro aún no está publicado")
            if (code != 200) throw IOException("El servidor respondió $code")
            val total = c.contentLengthLong
            val out = ByteArrayOutputStream(if (total > 0) total.toInt() else 1 shl 20)
            c.inputStream.use { inp ->
                val buf = ByteArray(64 * 1024); var got = 0L
                while (true) {
                    val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, n); got += n
                    if (got > limit) throw IOException("Archivo demasiado grande")
                    progress?.invoke(got, total)
                }
            }
            return out.toByteArray()
        }
        throw IOException("Demasiadas redirecciones")
    }

    fun parseManifest(box: ByteArray): UpdateInfo {
        val plain = try { openBox("m", box) } catch (e: Exception) { throw IOException("No se pudo descifrar el manifiesto") }
        if (plain.size < 65) throw IOException("Manifiesto inválido")
        val sig = plain.copyOfRange(0, 64); val js = plain.copyOfRange(64, plain.size)
        val v = Ed25519Signer().apply { init(false, Ed25519PublicKeyParameters(Keys.pub, 0)); update(js, 0, js.size) }
        if (!v.verifySignature(sig)) throw SecurityException("Firma inválida")
        val o = JSONObject(String(js))
        val apk = o.optJSONObject("apk") ?: JSONObject()
        return UpdateInfo(o.optString("v"), o.optInt("code"), o.optString("notes"), o.optString("date"), apk.optString("sha256"), apk.optLong("size"))
    }

    fun check(): UpdateInfo = parseManifest(fetch("m.bin", 1 shl 20))

    /** Descarga el APK, lo descifra y comprueba el SHA-256 firmado. */
    fun downloadApk(info: UpdateInfo, progress: (Long, Long) -> Unit): ByteArray {
        val plain = try { openBox("a", fetch("a.bin", 300L shl 20, progress)) } catch (e: IOException) { throw e } catch (e: Exception) { throw IOException("No se pudo descifrar la actualización") }
        if (Identity.sha256Hex(plain) != info.apkSha || plain.size.toLong() != info.apkSize) throw SecurityException("La actualización no coincide con la firma")
        return plain
    }
}
