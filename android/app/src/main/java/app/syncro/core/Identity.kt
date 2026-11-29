package app.syncro.core

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Identidad del equipo: certificado autofirmado ECDSA P-256. La confianza se basa en la huella fijada. */
class Identity(val id: String, val key: PrivateKey, val cert: X509Certificate) {
    val fp: String = sha256Hex(cert.encoded)

    val sslContext: SSLContext by lazy {
        val pw = "x".toCharArray()
        val ks = KeyStore.getInstance("PKCS12").apply { load(null, null); setKeyEntry("me", key, pw, arrayOf(cert)) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, pw) }
        SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, arrayOf<TrustManager>(TrustAll), SecureRandom()) }
    }

    /** Aceptamos cualquier certificado en el handshake; luego se compara la huella con la lista de equipos vinculados. */
    object TrustAll : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    companion object {
        fun sha256Hex(b: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

        fun randomHex(n: Int): String {
            val b = ByteArray(n); SecureRandom().nextBytes(b)
            return b.joinToString("") { "%02x".format(it) }
        }

        fun loadOrCreate(dir: File): Identity {
            dir.mkdirs()
            val kf = File(dir, "key.der"); val cf = File(dir, "cert.der"); val idf = File(dir, "id")
            if (!kf.exists() || !cf.exists()) {
                val kpg = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
                val kp = kpg.generateKeyPair()
                val name = X500Name("CN=syncro")
                val now = System.currentTimeMillis()
                val b = JcaX509v3CertificateBuilder(name, BigInteger(62, SecureRandom()), Date(now - 86_400_000L),
                    Date(now + 30L * 365 * 86_400_000L), name, kp.public)
                val signer = JcaContentSignerBuilder("SHA256withECDSA").build(kp.private)
                val cert = JcaX509CertificateConverter().getCertificate(b.build(signer))
                kf.writeBytes(kp.private.encoded)
                cf.writeBytes(cert.encoded)
                idf.writeText(randomHex(8))
            }
            val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(kf.readBytes()))
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(cf.inputStream()) as X509Certificate
            if (!idf.exists()) idf.writeText(randomHex(8))
            return Identity(idf.readText().trim(), key, cert)
        }

        /** Código de verificación corto (igual que en el agente de Windows). */
        fun sas(fpA: String, fpB: String): String {
            val (a, b) = if (fpA <= fpB) fpA to fpB else fpB to fpA
            val h = MessageDigest.getInstance("SHA-256").digest((a + b).toByteArray())
            val n = (((h[0].toInt() and 0xff) shl 16) or ((h[1].toInt() and 0xff) shl 8) or (h[2].toInt() and 0xff)) % 1_000_000
            return "%06d".format(n)
        }
    }
}
