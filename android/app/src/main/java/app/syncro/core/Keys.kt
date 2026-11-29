package app.syncro.core

/** Claves de actualización (ofuscadas: k = a XOR b). */
internal object Keys {
    private val ka = byteArrayOf(-95, -52, 19, 95, 17, -65, 123, -3, 83, -64, -60, 44, 74, -107, 16, 109, 0, 112, 97, -26, 34, 47, -69, 56, 119, 80, -58, -93, -122, 83, -121, 63)
    private val kb = byteArrayOf(-30, -127, 89, 106, 64, -89, -99, -23, -35, 11, 74, -92, -54, 56, -108, 97, 127, 17, 58, 25, -59, 2, 53, 11, -80, 36, -9, -43, -79, -95, -108, -119)
    private val pa = byteArrayOf(93, 89, 10, -76, 16, 57, -67, -3, -73, 124, -55, -26, 101, -87, -4, -111, 3, 111, 64, 81, -81, -67, -71, -26, 34, 3, 35, 29, -46, -124, -18, 55)
    private val pb = byteArrayOf(-59, -4, 104, -13, 53, 45, 120, 70, -50, -34, -11, -48, -113, 26, -54, 24, -86, 35, -121, 19, -97, -125, -5, 18, -97, -45, 22, 91, 71, 71, -59, 42)
    private fun x(a: ByteArray, b: ByteArray) = ByteArray(a.size) { (a[it].toInt() xor b[it].toInt()).toByte() }
    val aes: ByteArray get() = x(ka, kb)
    val pub: ByteArray get() = x(pa, pb)
}
