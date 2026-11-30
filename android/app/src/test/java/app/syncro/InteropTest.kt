package app.syncro

import app.syncro.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import java.nio.file.Files
import java.security.cert.CertificateFactory
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue

/** Prueba de interoperabilidad real: motor Kotlin ↔ agente Go (compilado para Linux). */
class InteropTest {
    class TestPlat : Platform {
        override val deviceName = "Teléfono de prueba"
        override val model = "Pixel Test"
        val clips = ConcurrentLinkedQueue<String>()
        val urls = ConcurrentLinkedQueue<String>()
        val files = ConcurrentLinkedQueue<Pair<String, ByteArray>>()
        override fun status() = DevStatus(bat = 77, chg = true, stFree = 5_000_000_000, stTotal = 64_000_000_000, net = "wifi")
        override fun localAddrs() = listOf("127.0.0.1")
        override fun setClipboard(text: String) { clips.add(text) }
        override fun createIncoming(name: String, rel: String, size: Long): IncomingFile {
            val bos = object : ByteArrayOutputStream() { override fun close() { files.add(name to toByteArray()) } }
            return IncomingFile(bos, "mem://$name", name)
        }
        override fun fileReceived(f: IncomingFile, from: String, open: Boolean, ok: Boolean) { if (f.partial != null && ok) partFiles.add(f.displayName to f.partial.readBytes()) }
        override fun openUrl(url: String, from: String) { urls.add(url) }
        override fun inject(m: JSONObject) {}
        @Volatile var controllable = true
        override fun canBeControlled() = controllable
        val photoReqs = ConcurrentLinkedQueue<String>()
        @Volatile var photoCount = 0
        @Volatile var photoOpts = ""
        override fun remotePhoto(front: Boolean, peerId: String, count: Int, opts: String) { photoCount = count; photoOpts = opts; photoReqs.add(if (front) "front" else "back") }
        override fun startScreenShare(peerId: String, maxW: Int, q: Int, fps: Int, codec: String) {}
        val partDir = java.nio.file.Files.createTempDirectory("part").toFile()
        override fun createIncomingPart(name: String, rel: String, size: Long, key: String): IncomingFile? {
            val f = File(partDir, "$key.part"); val off = if (f.exists() && f.length() < size) f.length() else { f.delete(); 0L }
            return IncomingFile(java.io.FileOutputStream(f, true), "", name, f, off, rel, size)
        }
        val partFiles = ConcurrentLinkedQueue<Pair<String, ByteArray>>()
        override fun stopScreenShare() {}
        override fun kvmEnter(peerId: String, edge: String, y: Double) {}
        override fun kvmLeave() {}
        override fun notify(title: String, text: String) {}
        override fun log(msg: String) { println("[kt] $msg") }
        val acts = ConcurrentLinkedQueue<String>()
        val cmds = ConcurrentLinkedQueue<String>()
        override fun notifAction(key: String, i: Int, text: String) { acts.add("$key|$i|$text") }
        override fun command(c: String, arg: String): String { cmds.add(if (arg.isEmpty()) c else "$c:$arg"); return if (c == "brightness_up") "brillo" else "" }
        override val appCode = 1
        @Volatile var updBytes: ByteArray? = null
        override fun createUpdateFile(size: Long): IncomingFile {
            val bos = object : ByteArrayOutputStream() { override fun close() { updBytes = toByteArray() } }
            return IncomingFile(bos, "mem://upd", "Syncro.apk")
        }
        override fun updateReceived(f: IncomingFile, ok: Boolean) { if (!ok) updBytes = null }
        override fun listApps() = org.json.JSONArray().put(JSONObject().put("id", "com.spotify.music").put("name", "Spotify").put("icon", ""))
    }

    private fun waitFor(ms: Long = 15000, what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (cond()) return; Thread.sleep(100) }
        fail("Tiempo agotado esperando: $what")
    }

    @Test
    fun fullFlow() {
        val bin = System.getenv("SYNCRO_GO_BIN") ?: "/tmp/syncro-linux"
        if (!File(bin).exists()) { println("sin binario Go, se omite"); return }
        val tmp = Files.createTempDirectory("syncro").toFile()
        val home = File(tmp, "home").apply { mkdirs() }
        val dl = File(tmp, "dl").apply { mkdirs() }
        val pb = ProcessBuilder(bin).redirectErrorStream(true)
        val apkDir = File(tmp, "apk").apply { mkdirs() }
        val fakeApk = ByteArray(400_000) { (it * 7 % 256).toByte() }
        File(apkDir, "Syncro.apk").writeBytes(fakeApk)
        File(apkDir, "Syncro.apk.json").writeText("""{"v":"9.0.0","code":900}""")
        pb.environment().apply { put("SYNCRO_APK_DIR", apkDir.path); put("HOME", home.path); put("XDG_CONFIG_HOME", File(home, ".config").path); put("SYNCRO_TEST_TOKEN", "tok123"); put("SYNCRO_DOWNLOADS", dl.path) }
        val go = pb.start()
        try {
            val cfg = File(home, ".config/Syncro")
            waitFor(10000, "identidad Go") { File(cfg, "cert.pem").exists() && File(cfg, "ui.lock").exists() }
            Thread.sleep(500)
            val pem = File(cfg, "cert.pem").readText().lines().filter { !it.startsWith("-----") }.joinToString("")
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(Base64.getDecoder().decode(pem)))
            val goFp = Identity.sha256Hex(cert.encoded)

            val plat = TestPlat()
            val kdir = File(tmp, "kt")
            var eng = Engine(kdir, plat, listenPort = 47900)
            eng.start()

            // 1) Vincular con QR (token)
            var pairedOk: Boolean? = null
            eng.pairWithUri("syncro://pair?id=x&n=PC&fp=$goFp&a=127.0.0.1&p=47800&t=tok123&pl=windows") { ok, _ -> pairedOk = ok }
            waitFor(what = "vinculación") { eng.state.value.devices.any { it.online } }
            assertEquals(true, pairedOk)
            val pc = eng.state.value.devices.first()
            assertEquals("windows", pc.platform)
            waitFor(what = "estado del PC") { eng.state.value.devices.first().status != null }

            // 2) Kotlin → Go: archivo
            val payload = ByteArray(700_000) { (it % 251).toByte() }
            assertTrue(eng.sendFile(pc.id, "prueba.bin", payload.size.toLong(), ByteArrayInputStream(payload)))
            waitFor(what = "archivo en el PC") { File(dl, "prueba.bin").let { it.exists() && it.length() == payload.size.toLong() } }
            assertArrayEquals(payload, File(dl, "prueba.bin").readBytes())

            // 3) UI del PC por WebSocket: portapapeles, continuidad y archivo hacia Android
            val lock = File(cfg, "ui.lock").readText().trim()
            val k = lock.substringAfter("?k=")
            val msgs = ConcurrentLinkedQueue<String>()
            val http = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build()
            val ws = http.newWebSocket(Request.Builder().url("ws://127.0.0.1:47801/ws").header("Cookie", "sk=$k").build(),
                object : WebSocketListener() { override fun onMessage(webSocket: WebSocket, text: String) { msgs.add(text) } })
            waitFor(what = "estado por WS") { msgs.any { it.contains("\"ev\":\"state\"") } }
            val myId = eng.id.id
            val st = JSONObject(msgs.last { it.contains("\"ev\":\"state\"") })
            val dev = st.getJSONArray("devices").getJSONObject(0)
            assertEquals(myId, dev.getString("id"))
            assertTrue(dev.getBoolean("online"))
            assertEquals(77, dev.getJSONObject("status").getInt("bat"))

            ws.send("""{"a":"clip","text":"hola desde el PC"}""")
            waitFor(what = "portapapeles en Android") { plat.clips.contains("hola desde el PC") }

            ws.send("""{"a":"open","id":"$myId","url":"https://www.youtube.com/watch?v=abc","pos":95}""")
            waitFor(what = "continuidad") { plat.urls.any { it == "https://www.youtube.com/watch?v=abc&t=95" } }

            val body = "contenido de documento".toByteArray()
            val r = http.newCall(Request.Builder().url("http://127.0.0.1:47801/api/upload?k=$k&dev=$myId&name=doc.txt&size=${body.size}&open=1")
                .post(body.toRequestBody()).build()).execute()
            assertEquals(200, r.code)
            waitFor(what = "archivo en Android") { plat.files.any { it.first == "doc.txt" && it.second.contentEquals(body) } }

            // 4) Android → PC portapapeles (no debe hacer eco)
            eng.localClip("copiado en el teléfono")
            waitFor(what = "historial PC") { msgs.any { it.contains("copiado en el tel") } }

            // 5) Integridad SHA-256 en ambos sentidos
            waitFor(what = "verificado en PC") { msgs.any { it.contains("\"name\":\"prueba.bin\"") && it.contains("\"verified\":true") } }
            waitFor(what = "verificado en Android") { eng.state.value.transfers.any { it.name == "doc.txt" && it.verified } }

            // 6) Imagen en el portapapeles Android → PC
            eng.localClipImage(Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAACgAAAAeCAIAAADRv8uKAAAAO0lEQVR4Xu3QUQ0AMAyE0K5CKmyKJ2upCe6HZ4CEM+9WQieiyzDG1RhXY1yNcTXG1RhXY1yNcTUmtvoDb3MBfN81u7MAAAAASUVORK5CYII="), "image/png")
            waitFor(what = "imagen en PC") { msgs.any { it.contains("\"img\":true") && it.contains("\"w\":40") } }

            // 7) Responder notificación desde el PC y comandos remotos
            eng.postNotif("k1", "WhatsApp", "Ana", "¿Vienes?", org.json.JSONArray().put(JSONObject().put("i", 0).put("t", "Responder").put("r", true)))
            waitFor(what = "notif con acciones") { msgs.any { it.contains("Responder") } }
            ws.send("""{"a":"notif_act","id":"$myId","key":"k1","i":0,"text":"Sí, voy"}""")
            waitFor(what = "respuesta en Android") { plat.acts.contains("k1|0|Sí, voy") }
            ws.send("""{"a":"cmd","id":"$myId","c":"ring"}""")
            waitFor(what = "hacer sonar") { plat.cmds.contains("ring") }

            // 7b) Panel de funciones: apps, ventanas, multimedia y comandos con argumento
            ws.send("""{"a":"apps_req","id":"$myId"}""")
            waitFor(what = "apps del teléfono en el PC") { msgs.any { it.contains("\"ev\":\"apps\"") && it.contains("com.spotify.music") } }
            ws.send("""{"a":"cmd","id":"$myId","c":"open_app","arg":"com.spotify.music"}""")
            waitFor(what = "abrir app en Android") { plat.cmds.contains("open_app:com.spotify.music") }
            eng.requestApps(pc.id); eng.requestWins(pc.id)
            waitFor(what = "apps y ventanas del PC") { eng.state.value.apps[pc.id]?.any { it.name == "Spotify" } == true && eng.state.value.wins[pc.id]?.isNotEmpty() == true }
            eng.postMedia(JSONObject().put("title", "Canción X").put("artist", "Artista").put("app", "Spotify").put("playing", true))
            waitFor(what = "reproduciendo en el PC") { msgs.any { it.contains("Canción X") } }

            // 7c) Diagnóstico del control remoto
            plat.controllable = false
            ws.send("""{"a":"in","id":"$myId","k":"click","x":0.5,"y":0.5}""")
            waitFor(what = "aviso de accesibilidad en el PC") { msgs.any { it.contains("\"ev\":\"in_err\"") && it.contains("accesibilidad") } }
            plat.controllable = true
            eng.sendCmd(pc.id, "open_app_name", "AppQueNoExiste")
            waitFor(what = "app inexistente en el PC") { eng.state.value.controlError?.second == "app:AppQueNoExiste" }
            ws.send("""{"a":"settings","s":{"name":"PC","allowControl":false,"clipSync":true}}""")
            Thread.sleep(500)
            eng.clearControlError()
            eng.sendInput(pc.id, JSONObject().put("k", "click").put("x", 0.1).put("y", 0.1))
            waitFor(what = "aviso de permiso") { eng.state.value.controlError?.second == "permiso" }
            ws.send("""{"a":"settings","s":{"name":"PC","allowControl":true,"clipSync":true}}""")

            // 7d) Respuesta de cada comando (con motivo si falla)
            ws.send("""{"a":"cmd","id":"$myId","c":"brightness_up"}""")
            waitFor(what = "motivo del fallo en el PC") { msgs.any { it.contains("\"ev\":\"cmd_res\"") && it.contains("brillo") } }
            eng.clearCmdResult()
            eng.sendCmd(pc.id, "vol_up")
            waitFor(what = "confirmación del PC") { eng.state.value.cmdResult?.let { it.c == "vol_up" && it.ok } == true }

            // 7e) Actualización de la app desde el PC (sin internet)
            waitFor(what = "aviso de actualización del PC") { eng.state.value.update?.from == pc.id && eng.state.value.update?.code == 900 }
            assertTrue(eng.requestUpdateFrom(pc.id))
            waitFor(what = "APK recibido del PC") { plat.updBytes?.contentEquals(fakeApk) == true }

            // 8) Cancelar una recepción desde el PC detiene el envío
            val gate = java.util.concurrent.CountDownLatch(1)
            val slow = object : java.io.InputStream() {
                var n = 0
                override fun read(): Int = throw UnsupportedOperationException()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (n++ == 1) gate.await()
                    java.util.Arrays.fill(b, off, off + len, 7); return len
                }
            }
            var sendResult: Boolean? = null
            val th = Thread { sendResult = eng.sendFile(pc.id, "grande.bin", 50L shl 20, slow) }.apply { start() }
            waitFor(what = "transferencia en curso") { msgs.any { it.contains("grande.bin") && it.contains("\"state\":\"run\"") } }
            val tid = Regex("\"id\":\"(r[^\"]+)\"[^}]*grande\\.bin|grande\\.bin[^}]*\"id\":\"(r[^\"]+)\"").find(msgs.last { it.contains("grande.bin") })!!.groupValues.drop(1).first { it.isNotEmpty() }
            ws.send("""{"a":"cancel","tid":"$tid"}""")
            Thread.sleep(800); gate.countDown(); th.join(10000)
            assertEquals(false, sendResult)
            assertFalse(File(dl, "grande.bin").exists())

            // 9) Latencia medida con ping/pong
            waitFor(25000, "latencia") { eng.state.value.devices.first().rtt >= 0 }
            assertEquals("lan", eng.state.value.devices.first().via)

            // 9b) Syncro 2.0: RPC, reanudación, leer después, permisos, pánico
            val roots = kotlinx.coroutines.runBlocking { eng.rpc(pc.id, "fs_roots") }
            assertNotNull(roots.optJSONArray("roots"))
            File(home, "visible.txt").writeText("hola")
            val ls = kotlinx.coroutines.runBlocking { eng.rpc(pc.id, "fs_list", JSONObject().put("path", home.path)) }
            assertTrue(ls.getJSONArray("list").let { a -> (0 until a.length()).any { a.getJSONObject(it).getString("n") == "visible.txt" } })
            assertTrue(runCatching { kotlinx.coroutines.runBlocking { eng.rpc(pc.id, "nope") } }.isFailure)
            // relé de TV: el PC anuncia «tvrelay», lista sus TV y rechaza una TV inexistente
            assertTrue(eng.state.value.devices.first().caps.optBoolean("tvrelay"))
            val tvl = kotlinx.coroutines.runBlocking { eng.rpcAny(pc.id, "tv_list") }
            assertTrue("tv_list debe ser lista: $tvl", tvl is org.json.JSONArray)
            app.syncro.core.TvHub.engine = eng
            assertEquals(listOf(pc.id), app.syncro.core.TvHub.relays().map { it.id })
            app.syncro.core.TvHub.refresh()
            val bad = runCatching { kotlinx.coroutines.runBlocking { eng.rpcAny(pc.id, "tv_run", JSONObject().put("tv", "nada").put("kind", "key").put("arg", "ok")) } }
            assertTrue("debía fallar: $bad", bad.isFailure)
            // Android → PC con identificador de transferencia (reanudable)
            val big = ByteArray(1_200_000) { (it * 3 % 253).toByte() }
            eng.sendFileAsync(pc.id, "reanudable.bin", big.size.toLong()) { ByteArrayInputStream(big) }
            waitFor(what = "archivo reanudable en el PC") { File(dl, "reanudable.bin").let { it.exists() && it.length() == big.size.toLong() } }
            assertArrayEquals(big, File(dl, "reanudable.bin").readBytes())
            // PC → Android pasando por createIncomingPart
            File(home, "para-android.bin").writeBytes(big)
            kotlinx.coroutines.runBlocking { eng.rpc(pc.id, "fs_get", JSONObject().put("path", File(home, "para-android.bin").path)) }
            waitFor(what = "archivo parcial en Android") { plat.partFiles.any { it.first == "para-android.bin" } }
            assertArrayEquals(big, plat.partFiles.first { it.first == "para-android.bin" }.second)
            // Leer después: Android → PC y PC → Android
            eng.rlAdd("https://ejemplo.test/articulo", "Artículo de prueba")
            waitFor(what = "leer después en el PC") { msgs.any { it.contains("ejemplo.test/articulo") && it.contains("readlater") } }
            ws.send("""{"a":"rl_add","url":"https://otro.test/x","title":"Desde el PC"}""")
            waitFor(what = "leer después en Android") { eng.state.value.x.readLater.any { it.url == "https://otro.test/x" } }
            // Permisos por equipo: el PC bloquea 'control' y el comando se rechaza
            ws.send("""{"a":"perm","id":"$myId","cap":"control","on":false}""")
            Thread.sleep(400)
            eng.clearCmdResult(); eng.sendCmd(pc.id, "vol_up")
            waitFor(what = "comando sin permiso") { eng.state.value.cmdResult?.let { it.c == "vol_up" && !it.ok } == true }
            ws.send("""{"a":"perm","id":"$myId","cap":"control","on":true}""")
            // Disparadores y rutinas locales
            eng.extUpdate { it.copy(routines = listOf(ARoutine("r1", "Prueba", "⚡", listOf(AStep("local", "ring")))), triggers = listOf(ATrigger("t1", "startup", routine = "r1"))) }
            eng.runRoutine("r1")
            waitFor(what = "rutina local") { plat.cmds.contains("ring") }
            // Pánico: desactiva el control remoto
            eng.panic()
            assertFalse(eng.settings.allowControl)
            ws.send("""{"a":"settings","s":{"name":"PC","allowControl":true,"clipSync":true}}""")

            // 9c) Estrés de envío: carpeta con muchos archivos a la vez, archivo grande y tamaño desconocido
            val small = (1..25).associate { i -> "f$i.txt" to ByteArray(3000 + i) { b -> ((b + i) % 200).toByte() } }
            small.forEach { (n, b) -> eng.sendFileAsync(pc.id, n, b.size.toLong(), false, "Carpeta/sub/$n") { ByteArrayInputStream(b) } }
            val huge = ByteArray(30 shl 20) { (it % 241).toByte() }
            eng.sendFileAsync(pc.id, "enorme.bin", huge.size.toLong()) { ByteArrayInputStream(huge) }
            val unk = "tamaño desconocido".toByteArray()
            eng.sendFileAsync(pc.id, "sinsize.txt", 0) { ByteArrayInputStream(unk) }
            waitFor(60000, "carpeta completa") { small.all { (n, b) -> File(dl, "Carpeta/sub/$n").let { it.exists() && it.length() == b.size.toLong() } } }
            waitFor(60000, "archivo enorme") { File(dl, "enorme.bin").let { it.exists() && it.length() == huge.size.toLong() } }
            assertArrayEquals(huge, File(dl, "enorme.bin").readBytes())
            waitFor(20000, "tamaño desconocido") { File(dl, "sinsize.txt").exists() && File(dl, "sinsize.txt").readBytes().contentEquals(unk) }
            small.forEach { (n, b) -> assertArrayEquals(b, File(dl, "Carpeta/sub/$n").readBytes()) }
            assertTrue(eng.state.value.transfers.none { it.state == "error" })

            // 9d) Modo privado: un equipo desconocido no puede pedir vincularse sin ventana abierta
            val intruder = Engine(File(tmp, "kt2"), TestPlat(), listenPort = 47901)
            intruder.start()
            intruder.pairWithAddr("127.0.0.1") { }
            Thread.sleep(3000)
            assertTrue("el intruso no debe vincularse", intruder.state.value.devices.none { it.online })
            assertEquals("solo el teléfono vinculado en el PC", 1, JSONObject(msgs.last { it.contains("\"ev\":\"state\"") }).getJSONArray("devices").length())
            ws.send("""{"a":"pair_open","on":true}""")
            waitFor(5000, "ventana abierta") { msgs.any { it.contains("\"pairOpen\":1") || it.contains("\"pairOpen\":2") } }
            ws.send("""{"a":"pair_open","on":false}""")
            intruder.stop()

            // 9e) Foto remota: bloqueada por defecto (fotos_off); con el permiso activo llega en silencio a Fotos/
            eng.updateSettings { allowControl = true }
            ws.send("""{"a":"cmd","id":"$myId","c":"photo_back"}""")
            waitFor(8000, "foto bloqueada") { msgs.any { it.contains("fotos_off") } }
            assertTrue(plat.photoReqs.isEmpty())
            eng.ext.update { it.copy(allowRemotePhoto = true) }
            ws.send("""{"a":"cmd","id":"$myId","c":"photo_front","arg":"3|auto|2.0|maxima|1"}""")
            waitFor(8000, "foto pedida") { plat.photoReqs.contains("front") }
            assertEquals(3, plat.photoCount) // ráfaga de 3 pedida desde el PC
            assertEquals("auto|2.0|maxima|1", plat.photoOpts)
            val jpg = ByteArray(120_000) { (it % 199).toByte() }
            assertTrue(eng.sendFile(pc.id, "Foto-frontal-test.jpg", jpg.size.toLong(), ByteArrayInputStream(jpg), "Fotos/Foto-frontal-test.jpg", false, quiet = true))
            waitFor(10000, "foto en el PC") { File(dl, "Fotos/Foto-frontal-test.jpg").let { it.exists() && it.length() == jpg.size.toLong() } }

            // 10) Reconexión: el PC vuelve a marcar al teléfono por su cuenta
            eng.stop()
            Thread.sleep(1000)
            eng = Engine(kdir, plat, listenPort = 47900)
            eng.start()
            waitFor(20000, "reconexión") { eng.state.value.devices.any { it.online } }

            // 11) Carpeta sincronizada en ambos sentidos, con borrado
            val pcSync = File(tmp, "pcsync").apply { mkdirs() }
            val ktSync = File(tmp, "ktsync").apply { mkdirs() }
            File(pcSync, "sub").mkdirs(); File(pcSync, "sub/desde-pc.txt").writeText("hola desde el PC")
            ws.send(JSONObject().put("a", "sync_set").put("on", true).put("dir", pcSync.path).toString())
            eng.syncConfigure(ktSync)
            waitFor(10000, "caps sync") { eng.state.value.devices.firstOrNull()?.caps?.optBoolean("sync") == true }
            Thread.sleep(500); eng.syncRound(true); ws.send("""{"a":"sync_now"}""")
            waitFor(20000, "archivo del PC en el teléfono") { File(ktSync, "sub/desde-pc.txt").let { it.exists() && it.readText() == "hola desde el PC" } }
            assertEquals(File(pcSync, "sub/desde-pc.txt").lastModified() / 1000, File(ktSync, "sub/desde-pc.txt").lastModified() / 1000)
            File(ktSync, "desde-tel.txt").writeText("hola desde el teléfono")
            eng.syncRound(true)
            waitFor(20000, "archivo del teléfono en el PC") { File(pcSync, "desde-tel.txt").let { it.exists() && it.readText() == "hola desde el teléfono" } }
            File(ktSync, "desde-tel.txt").delete()
            eng.syncRound(true)
            waitFor(20000, "borrado propagado al PC") { !File(pcSync, "desde-tel.txt").exists() }
            assertTrue("lo borrado se guarda en anteriores", File(pcSync, ".syncro/anteriores").walk().any { it.name.startsWith("desde-tel (") })
            ws.cancel()
            eng.stop()
            println("INTEROP OK")
        } finally {
            go.destroy()
            runCatching { go.waitFor() }
        }
    }

    @Test
    fun updaterVerifiesGoRelease() {
        val dist = File(System.getenv("SYNCRO_DIST") ?: "/tmp/sxdist")
        if (!File(dist, "m.bin").exists()) { println("sin paquete de prueba, se omite"); return }
        val srv = okhttp3.mockwebserver.MockWebServer()
        srv.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): okhttp3.mockwebserver.MockResponse {
                val f = File(dist, request.path!!.trimStart('/'))
                return if (f.exists()) okhttp3.mockwebserver.MockResponse().setBody(okio.Buffer().write(f.readBytes())) else okhttp3.mockwebserver.MockResponse().setResponseCode(404)
            }
        }
        srv.start()
        try {
            Updater.base = srv.url("/").toString()
            val u = Updater.check()
            assertEquals("9.9.9", u.version); assertEquals(99, u.code)
            val apk = Updater.downloadApk(u) { _, _ -> }
            assertArrayEquals(File(dist, "fake.apk").readBytes(), apk)
            // Manifiesto alterado → firma inválida
            val bad = File(dist, "m.bin").readBytes().also { it[it.size - 20] = (it[it.size - 20].toInt() xor 1).toByte() }
            assertTrue(runCatching { Updater.parseManifest(bad) }.isFailure)
            println("UPDATER OK")
        } finally { srv.shutdown() }
    }

    @Test
    fun sasMatchesGo() {
        // Valor calculado con identity.go: sasCode("aa","bb")
        assertEquals("746036", Identity.sas("aa", "bb"))
        assertEquals(Identity.sas("aa", "bb"), Identity.sas("bb", "aa"))
    }
}
