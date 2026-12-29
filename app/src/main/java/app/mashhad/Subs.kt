package app.mashhad
import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.net.*
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

const val SUBDL_KEY = "subdl_b1FjmJPTsyozc65iMJQ6D4GNfMcJMXc7dHRe2gnMj-g"

object Subs {
  private fun bytes(u: String) = (URL(u).openConnection() as HttpURLConnection).run {
    connectTimeout = 7000; readTimeout = 10000
    inputStream.use { it.readBytes() }
  }

  fun fetch(c: Context, w: Watch): File? {
    val dir = File(c.cacheDir, "subs").apply { mkdirs() }
    val key = Uri.parse(w.url).lastPathSegment!!.substringBeforeLast('.') + if (w.season.isEmpty()) "m" else "e"
    dir.listFiles()?.firstOrNull { it.nameWithoutExtension == key }?.let { return it }

    var tmdb = w.tmdb
    if (w.id.isNotEmpty()) Repo.server(c)?.let { s ->
      tmdb = runCatching {
        JSONObject(Repo.get(s.api("get_vod_info") + "&vod_id=${w.id}")).getJSONObject("info").optString("tmdb_id")
      }.getOrDefault("")
    }
    // تنظيف الاسم من رموز السيرفر مثل "AR - " و (2023)
    val year = Regex("\\b(19|20)\\d\\d\\b").findAll(w.name).lastOrNull()?.value
    val title = w.name.replace(Regex("^\\s*\\|?[A-Z]{2,3}\\s*[|:\\-]\\s*"), "")
      .replace(Regex("[\\[(].*?[\\])]"), "").trim()
    val tv = if (w.season.isEmpty()) "&type=movie" else "&type=tv&season_number=${w.season}&episode_number=${w.episode}"
    val base = "https://api.subdl.com/api/v1/subtitles?api_key=$SUBDL_KEY&languages=AR$tv"
    val queries = listOfNotNull(
      tmdb.takeIf { it.isNotEmpty() && it != "0" && it != "null" }?.let { "&tmdb_id=$it" },
      "&film_name=${Uri.encode(title)}" + if (year != null && w.season.isEmpty()) "&year=$year" else ""
    )
    for (q in queries) {
      val list = runCatching { JSONObject(String(bytes(base + q))).getJSONArray("subtitles") }.getOrNull() ?: continue
      for (i in 0 until minOf(list.length(), 3)) {
        val path = list.getJSONObject(i).optString("url")
        runCatching { unzip(bytes("https://dl.subdl.com$path"), dir, key, w) }.getOrNull()?.let { return it }
      }
    }
    return null
  }

  private fun unzip(zip: ByteArray, dir: File, key: String, w: Watch): File? {
    val tag = if (w.season.isEmpty()) null else
      Regex("(?i)(s0*${w.season}\\s*e0*${w.episode}|\\b${w.season}x0*${w.episode})(?!\\d)")
    val found = mutableListOf<Pair<String, ByteArray>>()
    ZipInputStream(zip.inputStream()).use { z ->
      generateSequence { z.nextEntry }.forEach {
        if (it.name.substringAfterLast('.').lowercase() in listOf("srt", "ass", "ssa", "vtt")) found += it.name to z.readBytes()
      }
    }
    // حزمة موسم كامل: ناخذ ملف الحلقة المطلوبة فقط
    val pick = if (tag == null || found.size == 1) found.firstOrNull() else found.firstOrNull { tag.containsMatchIn(it.first) }
    val (name, data) = pick ?: return null
    val text = runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString() }
      .getOrElse { String(data, Charset.forName("windows-1256")) }
    return File(dir, "$key.${name.substringAfterLast('.').lowercase()}").apply { writeText(text) }
  }
}
