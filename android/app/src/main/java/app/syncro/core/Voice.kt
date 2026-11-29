package app.syncro.core

/** Interpreta una frase hablada o escrita ("bloquea el pc", "sube el volumen del móvil", "abre spotify en el pc", "ejecuta modo película"). */
sealed class VoiceAction {
    data class Cmd(val dev: String, val c: String, val arg: String = "", val label: String) : VoiceAction()
    data class Routine(val id: String, val name: String) : VoiceAction()
    data class Open(val dev: String, val app: String) : VoiceAction()
    object None : VoiceAction()
}

object Voice {
    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()

    private val CMDS = listOf(
        listOf("bloquea", "bloquear") to ("lock" to "Bloquear"), listOf("suspende", "suspender", "duerme") to ("sleep" to "Suspender"),
        listOf("apaga la pantalla", "apagar pantalla") to ("monitor_off" to "Apagar pantalla"), listOf("reinicia", "reiniciar") to ("restart" to "Reiniciar"),
        listOf("apaga el", "apagar el", "apaga mi") to ("shutdown" to "Apagar"),
        listOf("sube el volumen", "subir volumen", "mas volumen", "sube volumen") to ("vol_up" to "Volumen +"), listOf("baja el volumen", "bajar volumen", "menos volumen", "baja volumen") to ("vol_down" to "Volumen −"),
        listOf("silencia", "silenciar", "mutea", "silencio") to ("mute" to "Silencio"), listOf("pausa", "reproduce", "play", "continua") to ("play" to "Play / pausa"),
        listOf("siguiente", "proxima cancion", "siguiente cancion") to ("next" to "Siguiente"), listOf("anterior", "cancion anterior") to ("prev" to "Anterior"),
        listOf("haz sonar", "hacer sonar", "donde esta", "encuentra mi") to ("ring" to "Hacer sonar"), listOf("linterna") to ("torch" to "Linterna"),
        listOf("captura", "screenshot") to ("screenshot" to "Captura"), listOf("escritorio") to ("show_desktop" to "Escritorio"),
    )

    fun parse(text: String, devices: List<Device>, routines: List<ARoutine>): VoiceAction {
        val t = norm(text); if (t.isEmpty()) return VoiceAction.None
        // Rutinas: "ejecuta/activa/inicia <nombre>"
        routines.firstOrNull { r -> norm(r.name).let { n -> n.isNotEmpty() && t.contains(n) } }?.let { return VoiceAction.Routine(it.id, it.name) }
        // Equipo mencionado
        val dev = devices.filter { it.online }.firstOrNull { norm(it.name).let { n -> n.isNotEmpty() && t.contains(n) } }
            ?: when {
                Regex("\\b(pc|computador|computadora|ordenador|laptop|portatil)\\b").containsMatchIn(t) -> devices.firstOrNull { it.online && it.platform == "windows" }
                Regex("\\b(movil|telefono|celular|tablet|tableta)\\b").containsMatchIn(t) -> devices.firstOrNull { it.online && it.platform == "android" }
                else -> devices.firstOrNull { it.online && it.platform == "windows" } ?: devices.firstOrNull { it.online }
            } ?: return VoiceAction.None
        Regex("^(abre|abrir|inicia|lanza)\\s+(.+?)(\\s+en\\s+.*)?$").find(t)?.let { m ->
            val app = m.groupValues[2].replace(Regex("^(la|el|mi) "), ""); if (app.isNotEmpty()) return VoiceAction.Open(dev.id, app)
        }
        for ((keys, c) in CMDS) if (keys.any { t.contains(it) || t.startsWith(it) }) return VoiceAction.Cmd(dev.id, c.first, "", c.second)
        return VoiceAction.None
    }
}
