package com.sajjad.videodownloader

import android.Manifest
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.view.WindowManager
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PROCESS_ID = "video-download"
        private const val FOLDER = "VideoDownloader"
        private val URL_REGEX = Regex("""https?://\S+""")

        @Volatile private var initialized = false
        private val initLock = Mutex()
        private var updateJob: Deferred<Unit>? = null
        private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    private lateinit var urlInput: TextInputEditText
    private lateinit var qualitySpinner: Spinner
    private lateinit var downloadBtn: MaterialButton
    private lateinit var cancelBtn: MaterialButton
    private lateinit var pasteBtn: MaterialButton
    private lateinit var progress: LinearProgressIndicator
    private lateinit var statusText: TextView
    private lateinit var loginBtn: MaterialButton

    private var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        urlInput = findViewById(R.id.urlInput)
        qualitySpinner = findViewById(R.id.qualitySpinner)
        downloadBtn = findViewById(R.id.downloadBtn)
        cancelBtn = findViewById(R.id.cancelBtn)
        pasteBtn = findViewById(R.id.pasteBtn)
        progress = findViewById(R.id.progress)
        statusText = findViewById(R.id.statusText)
        loginBtn = findViewById(R.id.loginBtn)

        loginBtn.setOnClickListener {
            if (LoginActivity.cookiesFile(this).exists()) {
                LoginActivity.logout(this)
                refreshLoginButton()
                Toast.makeText(this, "تم تسجيل الخروج", Toast.LENGTH_SHORT).show()
            } else {
                startActivity(Intent(this, LoginActivity::class.java))
            }
        }

        pasteBtn.setOnClickListener { pasteFromClipboard() }
        downloadBtn.setOnClickListener { startDownload() }
        cancelBtn.setOnClickListener {
            YoutubeDL.getInstance().destroyProcessById(PROCESS_ID)
            job?.cancel()
        }

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1
            )
        }

        handleShareIntent(intent)
        lifecycleScope.launch { ensureInit() }
    }

    override fun onResume() {
        super.onResume()
        refreshLoginButton()
    }

    private fun refreshLoginButton() {
        loginBtn.text = if (LoginActivity.cookiesFile(this).exists())
            "✅ مسجل دخول (اضغط للخروج)"
        else
            "🔑 تسجيل دخول انستغرام / فيسبوك"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    /** لما المستخدم يشارك رابط من تطبيق ثاني */
    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            URL_REGEX.find(text)?.value?.let {
                urlInput.setText(it)
                if (job?.isActive != true) startDownload()
            }
        }
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val url = URL_REGEX.find(text)?.value
        if (url != null) urlInput.setText(url)
        else Toast.makeText(this, "ماكو رابط بالحافظة", Toast.LENGTH_SHORT).show()
    }

    /** تهيئة المحرك (أول مرة تاخذ ثواني) + تحديث yt-dlp لآخر نسخة حتى يبقى يشتغل ويا المواقع */
    private suspend fun ensureInit() {
        initLock.withLock {
            if (!initialized) {
                setStatus("جاري تجهيز المحرك لأول مرة…")
                withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().init(applicationContext)
                    FFmpeg.getInstance().init(applicationContext)
                }
                initialized = true
            }
            if (updateJob == null) {
                val ctx = applicationContext
                updateJob = appScope.async {
                    try {
                        YoutubeDL.getInstance()
                            .updateYoutubeDL(ctx, YoutubeDL.UpdateChannel.STABLE)
                    } catch (_: Exception) {
                        // بدون انترنت أو فشل التحديث: نكمل بالنسخة الموجودة
                    }
                    Unit
                }
            }
        }
        // ننتظر التحديث (لحد دقيقتين) قبل أول تنزيل، لأن النسخة القديمة ممكن ما تشتغل ويا انستغرام
        if (updateJob?.isCompleted != true) {
            setStatus("جاري تحديث محرك التنزيل…")
            withTimeoutOrNull(120_000) { updateJob?.await() }
        }
        val v = withContext(Dispatchers.IO) {
            YoutubeDL.getInstance().versionName(applicationContext)
                ?: YoutubeDL.getInstance().version(applicationContext)
        }
        if (job?.isActive != true) setStatus("جاهز ✅  (yt-dlp $v)")
    }

    /** نشيل الإضافات من رابط انستغرام (?igsh= , ?cnvx= …) */
    private fun cleanUrl(url: String): String =
        if (url.contains("instagram.com")) url.substringBefore("?") else url

    private fun formatArgs(position: Int): List<String> {
        val height = when (position) {
            1 -> 2160
            2 -> 1440
            3 -> 1080
            4 -> 720
            5 -> 480
            else -> null
        }
        if (position == 6) {
            return listOf("-f", "bestaudio/best", "-x", "--audio-format", "mp3", "--audio-quality", "0")
        }
        val h = height?.let { "[height<=$it]" } ?: ""
        return listOf(
            "-f", "bv*$h+ba/b$h/bv*+ba/b",
            // أعلى دقة أولاً، وتجنب AV1 حتى يشتغل على كل التلفونات
            "-S", "res,fps,vcodec:vp9,acodec:m4a",
            "--merge-output-format", "mp4"
        )
    }

    private fun startDownload() {
        val raw = urlInput.text?.toString()?.trim().orEmpty()
        if (!URL_REGEX.matches(raw)) {
            Toast.makeText(this, "حط رابط صحيح", Toast.LENGTH_SHORT).show()
            return
        }
        val position = qualitySpinner.selectedItemPosition
        val audioOnly = position == 6

        setBusy(true)
        job = lifecycleScope.launch {
            val workDir = File(cacheDir, "dl_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                ensureInit()
                setStatus("جاري جلب معلومات الفيديو…")
                val url = cleanUrl(raw)
                val cookies = LoginActivity.cookiesFile(this@MainActivity)

                val request = YoutubeDLRequest(url).apply {
                    if (cookies.exists()) addOption("--cookies", cookies.absolutePath)
                    addOption("-o", "${workDir.absolutePath}/%(title).120B [%(id)s].%(ext)s")
                    addOption("--no-playlist")
                    addOption("--no-mtime")
                    addOption("--retries", "10")
                    addOption("--fragment-retries", "10")
                    addOption("-N", "4")
                    formatArgs(position).let { args ->
                        var i = 0
                        while (i < args.size) {
                            val key = args[i]
                            val next = args.getOrNull(i + 1)
                            if (next != null && !next.startsWith("-")) {
                                addOption(key, next); i += 2
                            } else {
                                addOption(key); i += 1
                            }
                        }
                    }
                }

                withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().execute(request, PROCESS_ID) { pct, eta, _ ->
                        runOnUiThread {
                            if (pct > 0) {
                                progress.isIndeterminate = false
                                progress.setProgressCompat(pct.toInt(), true)
                                val etaText = if (eta > 0) " – باقي ${eta}ث" else ""
                                statusText.text = "جاري التنزيل… ${"%.1f".format(pct)}%$etaText"
                            } else {
                                statusText.text = "جاري المعالجة والدمج…"
                            }
                        }
                    }
                }

                setStatus("جاري الحفظ…")
                val file = workDir.listFiles()
                    ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                    ?.maxByOrNull { it.length() }
                    ?: throw IllegalStateException("ما لكيت الملف بعد التنزيل")

                val savedTo = withContext(Dispatchers.IO) { saveToPublic(file, audioOnly) }
                progress.setProgressCompat(100, true)
                setStatus("✅ تم الحفظ:\n${file.name}\n📁 $savedTo")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException ||
                    e.javaClass.simpleName == "CanceledException"
                ) {
                    setStatus("تم الإلغاء")
                } else {
                    val full = e.message ?: e.toString()
                    val msg = full.lines().lastOrNull { it.contains("ERROR") } ?: full
                    val needsLogin = listOf("login", "log in", "cookies", "rate-limit", "private", "not available")
                        .any { msg.contains(it, ignoreCase = true) }
                    val hint = if (needsLogin && !LoginActivity.cookiesFile(this@MainActivity).exists())
                        "\n\n💡 هذا الموقع يطلب تسجيل دخول. اضغط زر «تسجيل دخول» وسجل بحسابك وبعدها جرب مرة ثانية."
                    else ""
                    setStatus("❌ صار خطأ:\n${msg.take(400)}$hint")
                }
            } finally {
                workDir.deleteRecursively()
                setBusy(false)
            }
        }
    }

    /** ينقل الملف لمجلد Movies أو Music حتى يطلع بالمعرض */
    private fun saveToPublic(file: File, audio: Boolean): String {
        val ext = file.extension.lowercase()
        val mime = when (ext) {
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            else -> if (audio) "audio/*" else "video/*"
        }
        val baseDir = if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        val relative = "$baseDir/$FOLDER"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (audio)
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(collection, values)
                ?: throw IllegalStateException("ما گدرت أحفظ الملف")
            contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(baseDir), FOLDER)
            dir.mkdirs()
            val dest = File(dir, file.name)
            file.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(this, arrayOf(dest.absolutePath), arrayOf(mime), null)
        }
        return relative
    }

    private fun setBusy(busy: Boolean) {
        downloadBtn.isEnabled = !busy
        pasteBtn.isEnabled = !busy
        loginBtn.isEnabled = !busy
        qualitySpinner.isEnabled = !busy
        cancelBtn.visibility = if (busy) View.VISIBLE else View.GONE
        if (busy) {
            progress.visibility = View.VISIBLE
            progress.isIndeterminate = true
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun setStatus(text: String) {
        runOnUiThread { statusText.text = text }
    }
}
