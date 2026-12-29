package app.mashhad
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.addCallback
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.*
import kotlinx.coroutines.delay
import org.json.*
import org.videolan.libvlc.*
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.concurrent.thread

class PlayerActivity : ComponentActivity() {
  private lateinit var vlc: LibVLC
  private lateinit var player: MediaPlayer
  private val eps by lazy { JSONArray(intent.getStringExtra("list")?.ifEmpty { null } ?: "[]") }
  private var index by mutableStateOf(0)
  private var loading by mutableStateOf(true)
  private var request = 0
  private fun x(k: String) = intent.getStringExtra(k) ?: ""
  private fun now(k: String) = eps.optJSONObject(index)?.optString(k) ?: x(k)

  private var subtitle: java.io.File? = null
  private var hardware = true
  private var startAt = 0

  private fun open(resume: Int) {
    val mine = ++request
    loading = true; subtitle = null; hardware = true; startAt = resume
    player.stop()
    val w = Watch(now("url"), x("name"), x("id"), "", now("season"), now("episode"))
    var started = false
    fun start() {
      if (started || mine != request || isFinishing || isDestroyed) return
      started = true
      play()
    }
    if (x("type") == "live" || intent.data != null) { start(); return }
    // ما نوقف الفيلم على الترجمة أكثر من 5 ثواني
    window.decorView.postDelayed({ start() }, 5000)
    thread {
      val file = runCatching { Subs.fetch(this, w) }.getOrNull()
      runOnUiThread {
        if (mine != request || isFinishing || isDestroyed) return@runOnUiThread
        subtitle = file
        if (!started) start() else addSubtitle()
        if (file == null) toast("ما لگيت ترجمة عربية")
      }
    }
  }
  private fun play() {
    runCatching {
      val local = intent.data
      val media = if (local != null) Media(vlc, contentResolver.openAssetFileDescriptor(local, "r")!!) else Media(vlc, Uri.parse(now("url")))
      media.setHWDecoderEnabled(hardware, false)
      if (startAt > 0) media.addOption(":start-time=$startAt")
      player.media = media; media.release(); player.play()
    }.onFailure { toast("تعذر التشغيل: ${it.javaClass.simpleName}") }
    loading = false
  }
  private fun addSubtitle() {
    if (player.isPlaying) subtitle?.let { player.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(it), true); subtitle = null }
  }
  private fun toast(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show()
  private fun skip(d: Int) { if (index + d in 0 until eps.length()) { index += d; open(0) } }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    WindowInsetsControllerCompat(window, window.decorView).apply {
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      hide(WindowInsetsCompat.Type.systemBars())
    }
    index = x("index").toIntOrNull() ?: 0
    vlc = LibVLC(this, arrayListOf("--network-caching=2000", "--subsdec-encoding=UTF-8"))
    player = MediaPlayer(vlc)
    player.setEventListener { e ->
      val type = e.type
      runOnUiThread {
        when (type) {
          MediaPlayer.Event.Playing -> addSubtitle()
          MediaPlayer.Event.EndReached -> skip(1)
          MediaPlayer.Event.EncounteredError ->
            if (hardware) { hardware = false; player.stop(); play() } // جرّب فك الترميز البرمجي
            else toast("السيرفر ما شغّل هذا الفيديو")
        }
      }
    }
    onBackPressedDispatcher.addCallback(this) { finish() }
    setContent { MaterialTheme(darkColorScheme(primary = Color.Red)) { Screen() } }
  }

  @Composable private fun Screen() {
    var show by remember { mutableStateOf(true) }
    var time by remember { mutableStateOf(0L) }
    var length by remember { mutableStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var muted by remember { mutableStateOf(false) }
    var fill by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(0) } // 1 ترجمة، 2 إعدادات
    var touched by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { time = player.time.coerceAtLeast(0); length = player.length.coerceAtLeast(0); playing = player.isPlaying; delay(500) } }
    LaunchedEffect(show, touched, menu) { if (show && menu == 0) { delay(4000); show = false } }
    fun clock(ms: Long) = (ms / 1000).let { s -> (if (s >= 3600) "${s / 3600}:" else "") + "%02d:%02d".format(s / 60 % 60, s % 60) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ c -> VLCVideoLayout(c).also { v -> player.attachViews(v, null, true, false); v.post { open(x("resume").toIntOrNull() ?: intent.getIntExtra("resume", 0)) } } }, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { show = !show }, onDoubleTap = { player.time += if (it.x < size.width / 2) -10000 else 10000 }) })
        if (loading) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
          CircularProgressIndicator(); Text("جاري التحميل…", color = Color.White) }
        if (show && !loading) Box(Modifier.fillMaxSize().background(Color(0x88000000)).pointerInput(Unit) { detectTapGestures { show = false } }) {
          fun tap(f: () -> Unit): () -> Unit = { touched++; f() }
          @Composable fun Icon(t: String, size: Int = 22, on: Boolean = true, f: () -> Unit) =
            TextButton(tap(f), enabled = on) { Text(t, fontSize = size.sp, color = if (on) Color.White else Color.Gray) }
          Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box { Icon("⚙︎", 26) { menu = 2 }
              DropdownMenu(menu == 2, { menu = 0 }) {
                listOf(0.75f, 1f, 1.25f, 1.5f).forEach { r -> DropdownMenuItem({ Text("السرعة ${r}x") }, { player.rate = r; menu = 0 }) }
                player.audioTracks?.forEach { t -> DropdownMenuItem({ Text("الصوت: ${t.name}") }, { player.audioTrack = t.id; menu = 0 }) }
              } }
            Box { Icon("CC") { menu = 1 }
              DropdownMenu(menu == 1, { menu = 0 }) {
                player.spuTracks?.forEach { t -> DropdownMenuItem({ Text(t.name) }, { player.spuTrack = t.id; menu = 0 }) } } }
            val ep = now("episode")
            Text(x("name") + if (ep.isEmpty()) "" else " - الموسم ${now("season")} الحلقة $ep", Modifier.weight(1f), color = Color.White,
              textAlign = TextAlign.Right, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 18.sp)
            Icon("⌄", 30) { finish() }
          }
          Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(48.dp), Alignment.CenterVertically) {
            Icon("⏮︎", 36, index > 0) { skip(-1) }
            Icon(if (playing) "❚❚" else "▶︎", 44) { if (player.isPlaying) player.pause() else player.play(); playing = !playing }
            Icon("⏭︎", 36, index < eps.length() - 1) { skip(1) }
          }
          Column(Modifier.align(Alignment.BottomCenter).padding(24.dp, 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text("${clock(time)} / ${clock(length)}", color = Color.White)
              Spacer(Modifier.weight(1f))
              Icon(if (muted) "🔇" else "🔊") { muted = !muted; player.volume = if (muted) 0 else 100 }
              Icon("⤢", 26) { fill = !fill; player.videoScale = if (fill) MediaPlayer.ScaleType.SURFACE_FILL else MediaPlayer.ScaleType.SURFACE_BEST_FIT }
            }
            Slider(drag ?: if (length > 0) time.toFloat() / length else 0f, { drag = it; touched++ },
              onValueChangeFinished = { drag?.let { player.time = (it * length).toLong() }; drag = null })
          }
        }
      }
    }
  }
  override fun finish() {
    setResult(RESULT_OK, Intent().putExtra("pos", player.time / 1000).putExtra("dur", player.length / 1000)
      .putExtra("url", now("url")).putExtra("season", now("season")).putExtra("episode", now("episode")).putExtra("index", "$index"))
    super.finish()
  }
  override fun onStop() { super.onStop(); player.pause() }
  override fun onDestroy() { super.onDestroy(); request++; player.setEventListener(null); player.stop(); player.detachViews(); player.release(); vlc.release() }
}
