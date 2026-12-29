package app.mashhad
import android.content.Context
import android.net.Uri
import org.json.*
import java.io.File
import java.net.*

// ضع بيانات مشروعك من Supabase هنا
const val SB_URL = "https://tnnwwbkhqgtqdiwqldzj.supabase.co"
const val SB_KEY = "sb_publishable_qni9YiwoUi8YjKI7marLLg_JvygtBmg"

data class Server(val host: String, val user: String, val pass: String) {
  fun api(a: String) = "$host/player_api.php?username=${Uri.encode(user)}&password=${Uri.encode(pass)}&action=$a"
  fun url(kind: String, id: String, ext: String) = "$host/$kind/${Uri.encode(user)}/${Uri.encode(pass)}/$id.$ext"
}
data class Watch(val url: String, val name: String, val id: String, val tmdb: String = "", val season: String = "", val episode: String = "")
data class Item(val id: String, val name: String, val image: String, val cat: String, val ext: String, val series: Boolean)
data class Cat(val id: String, val name: String, val series: Boolean)

// رسالة الخطأ بدون ما تظهر كلمة المرور
fun why(e: Throwable?) = "${e?.javaClass?.simpleName}: ${e?.message}"
  .replace(Regex("(https?://[^/\\s]+)/\\S*"), "$1/…").take(200)

fun <T> JSONArray.list(f: (JSONObject) -> T) = (0 until length()).map { f(getJSONObject(it)) }

object Repo {
  private val big = Any()
  private fun open(u: String) = (URL(u).openConnection() as HttpURLConnection).apply {
    connectTimeout = 20000; readTimeout = 120000; setRequestProperty("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
  }
  fun get(u: String) = open(u).inputStream.bufferedReader().use { it.readText() }
  private fun sb(body: String? = null): String {
    val c = open("$SB_URL/rest/v1/app_config${if (body == null) "?select=*&id=eq.1" else ""}")
    c.setRequestProperty("apikey", SB_KEY)
    if (body != null) {
      c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
      c.outputStream.use { it.write(body.toByteArray()) }
      if (c.responseCode == 409) return "" // سبق وانحفظ
    }
    return c.inputStream.bufferedReader().use { it.readText() }
  }
  private fun prefs(c: Context) = c.getSharedPreferences("server", 0)
  fun server(c: Context, refresh: Boolean = false): Server? {
    val p = prefs(c)
    if (!refresh) p.getString("h", null)?.let { return Server(it, p.getString("u", "")!!, p.getString("p", "")!!) }
    val a = JSONArray(sb())
    if (a.length() == 0) return null
    val o = a.getJSONObject(0)
    val s = Server(o.getString("srv"), o.getString("uname"), o.getString("upass"))
    p.edit().putString("h", s.host).putString("u", s.user).putString("p", s.pass).apply()
    return s
  }
  fun save(c: Context, s: Server): Server {
    val info = JSONObject(get(s.api(""))).getJSONObject("user_info")
    check(info.optInt("auth") == 1) { "بيانات السيرفر غلط" }
    sb(JSONObject().put("id", 1).put("srv", s.host).put("uname", s.user).put("upass", s.pass).put("v", "${System.currentTimeMillis()}").toString())
    return server(c, true)!!
  }
  fun list(c: Context, s: Server, action: String): JSONArray {
    val dir = File(c.filesDir, "lists").apply { mkdirs() }
    val f = File(dir, action.replace(Regex("\\W"), "_") + ".json")
    if (f.exists()) return JSONArray(f.readText())
    // طلب واحد بكل مرة، لأن كثير من السيرفرات تقطع الاتصالات المتزامنة
    val text = synchronized(if (action.contains("category") || action.contains("categories")) this else big) { if (f.exists()) f.readText() else retry { get(s.api(action)) } }
    check(text.trimStart().startsWith("[")) { "السيرفر ما رجّع قائمة، تأكد من اليوزر والباسورد" }
    val a = JSONArray(text)
    val t = File.createTempFile("list", null, dir)
    t.writeText(text); t.renameTo(f)
    return a
  }
  private fun <T> retry(block: () -> T): T {
    repeat(2) { i ->
      try { return block() } catch (e: java.io.IOException) { Thread.sleep(2000L * (i + 1)) }
    }
    return block()
  }
  fun clear(c: Context) { File(c.filesDir, "lists").deleteRecursively() }
  fun categories(c: Context, s: Server, series: Boolean) =
    list(c, s, if (series) "get_series_categories" else "get_vod_categories")
      .list { Cat(it.optString("category_id"), it.optString("category_name"), series) }
  fun items(c: Context, s: Server, series: Boolean, cat: String?): List<Item> {
    val action = (if (series) "get_series" else "get_vod_streams") + (cat?.let { "&category_id=$it" } ?: "")
    return list(c, s, action).list {
      if (series) Item(it.optString("series_id"), it.optString("name"), it.optString("cover"), "", "", true)
      else Item(it.optString("stream_id"), it.optString("name"), it.optString("stream_icon"), "",
        it.optString("container_extension", "mp4"), false)
    }
  }
  fun episodes(s: Server, id: String): List<Pair<String, Watch>> {
    val root = JSONObject(get(s.api("get_series_info") + "&series_id=$id"))
    val info = root.optJSONObject("info")
    val tmdb = info?.optString("tmdb_id")?.ifEmpty { info.optString("tmdb") } ?: ""
    val name = info?.optString("name") ?: ""
    val e = root.optJSONObject("episodes") ?: return emptyList()
    return e.keys().asSequence().sortedBy { it.toIntOrNull() ?: 0 }.flatMap { season ->
      e.getJSONArray(season).list {
        "م$season • ح${it.optString("episode_num")}  ${it.optString("title")}" to
          Watch(s.url("series", it.optString("id"), it.optString("container_extension", "mp4")), name, "", tmdb, season, it.optString("episode_num"))
      }
    }.toList()
  }
}
