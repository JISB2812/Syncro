package app.syncro.core

import java.net.HttpURLConnection
import java.net.URL

/** Vista previa de un enlace: og:title / og:description / og:image. */
data class Preview(val title: String = "", val desc: String = "", val img: String = "") {
    companion object {
        fun parse(html: String, base: String = ""): Preview {
            fun meta(prop: String): String {
                val r = Regex("<meta[^>]+(?:property|name)=[\"']$prop[\"'][^>]*>", RegexOption.IGNORE_CASE).find(html)?.value ?: return ""
                return Regex("content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(r)?.groupValues?.get(1)?.let(::unescape) ?: ""
            }
            val title = meta("og:title").ifEmpty { Regex("<title[^>]*>([^<]*)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.let(::unescape)?.trim() ?: "" }
            var img = meta("og:image")
            if (img.isNotEmpty() && !img.startsWith("http")) img = runCatching { URL(URL(base), img).toString() }.getOrDefault("")
            return Preview(title.take(200), meta("og:description").ifEmpty { meta("description") }.take(300), img)
        }
        private fun unescape(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")

        fun fetch(url: String): Preview = runCatching {
            if (!url.startsWith("http")) return Preview()
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 5000; c.readTimeout = 5000; c.setRequestProperty("User-Agent", "Mozilla/5.0 Syncro")
            val html = c.inputStream.use { it.readNBytes(300_000).toString(Charsets.UTF_8) }
            parse(html, url)
        }.getOrDefault(Preview())
    }
}
