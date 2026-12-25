package com.like666.openlistmobile.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.like666.openlistmobile.data.ApiClient
import com.like666.openlistmobile.data.OpenListApi
import com.like666.openlistmobile.data.ServerConfig
import com.like666.openlistmobile.data.SessionStore
import com.like666.openlistmobile.databinding.ActivityViewerBinding
import com.like666.openlistmobile.transfer.TransferService
import com.like666.openlistmobile.util.FileKind
import com.like666.openlistmobile.util.Paths
import com.like666.openlistmobile.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

class ViewerActivity : AppCompatActivity() {

    private lateinit var b: ActivityViewerBinding
    private var player: ExoPlayer? = null
    private var server: ServerConfig? = null
    private var api: OpenListApi? = null
    private var remotePath: String = ""
    private var fileName: String = ""
    private var fileSize: Long = 0
    private var kind: FileKind = FileKind.FILE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityViewerBinding.inflate(layoutInflater)
        setContentView(b.root)

        val serverId = intent.getStringExtra("server_id")
        server = serverId?.let { SessionStore.get(it) }
        remotePath = intent.getStringExtra("path").orEmpty()
        fileName = intent.getStringExtra("name") ?: Paths.name(remotePath)
        fileSize = intent.getLongExtra("size", 0L)
        val s = server
        if (s == null || remotePath.isEmpty()) {
            toast("缺少文件信息")
            finish()
            return
        }
        api = OpenListApi(s, readTimeoutSec = 0)

        b.toolbar.title = fileName
        b.toolbar.subtitle = Paths.formatSize(fileSize)
        b.toolbar.setNavigationOnClickListener { finish() }

        kind = Paths.kindOf(fileName, false)
        when (kind) {
            FileKind.IMAGE, FileKind.VIDEO, FileKind.AUDIO, FileKind.TEXT -> resolveAndShow()
            FileKind.PDF -> showUnsupported()
            else -> showUnsupported()
        }
    }

    private fun resolveAndShow() {
        b.loading.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val url = withContext(Dispatchers.IO) { api!!.resolveDownloadUrl(remotePath) }
                when (kind) {
                    FileKind.IMAGE -> loadImage(url)
                    FileKind.VIDEO, FileKind.AUDIO -> playMedia(url)
                    FileKind.TEXT -> loadText(url)
                    else -> showUnsupported()
                }
            } catch (e: Exception) {
                showError("加载失败：${e.message}")
            }
        }
    }

    private fun loadImage(url: String) {
        lifecycleScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    api!!.openStream(url).use { r ->
                        val bytes = r.body?.bytes() ?: throw Exception("空响应")
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        var sample = 1
                        val maxDim = 2048
                        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: throw Exception("无法解码图片")
                    }
                }
                b.loading.visibility = View.GONE
                b.imageView.setImageBitmap(bitmap)
                b.imageView.visibility = View.VISIBLE
            } catch (e: Exception) {
                showError("图片加载失败：${e.message}")
            }
        }
    }

    private fun playMedia(url: String) {
        val s = server ?: return
        val p = ExoPlayer.Builder(this).build()
        player = p
        b.playerView.player = p
        b.playerView.visibility = View.VISIBLE
        val client = ApiClient.httpFor(s, 0)
        val headers = HashMap<String, String>()
        if (s.token.isNotEmpty()) headers["Authorization"] = s.token
        val dataSourceFactory = OkHttpDataSource.Factory(client).setDefaultRequestProperties(headers)
        val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
            .createMediaSource(MediaItem.fromUri(url))
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) b.loading.visibility = View.GONE
                if (state == Player.STATE_ENDED) b.loading.visibility = View.GONE
            }

            override fun onPlayerError(error: PlaybackException) {
                showError("播放失败：${error.message ?: error.errorCodeName}")
            }
        })
        p.setMediaSource(mediaSource)
        p.prepare()
        p.playWhenReady = true
    }

    private fun loadText(url: String) {
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    api!!.openStream(url).use { r ->
                        val input = r.body?.byteStream() ?: throw Exception("空响应")
                        input.use {
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(16 * 1024)
                            val limit = 512 * 1024
                            var total = 0
                            var truncated = false
                            while (true) {
                                val want = minOf(buf.size, limit - total)
                                if (want <= 0) {
                                    truncated = true
                                    break
                                }
                                val n = it.read(buf, 0, want)
                                if (n == -1) break
                                out.write(buf, 0, n)
                                total += n
                            }
                            String(out.toByteArray(), Charsets.UTF_8) to truncated
                        }
                    }
                }
                b.loading.visibility = View.GONE
                b.tvText.text = buildString {
                    append(result.first)
                    if (result.second) append("\n\n……（文件较大，仅显示前 512 KB）")
                }
                b.textScroll.visibility = View.VISIBLE
            } catch (e: Exception) {
                showError("读取失败：${e.message}")
            }
        }
    }

    private fun showUnsupported() {
        b.loading.visibility = View.GONE
        b.unsupportedBox.visibility = View.VISIBLE
        b.tvUnsupportedIcon.text = kind.emoji
        b.tvUnsupported.text = "「$fileName」（${Paths.formatSize(fileSize)}）\n此文件类型不支持应用内预览"
        b.btnDownloadHere.setOnClickListener {
            val s = server ?: return@setOnClickListener
            TransferService.startDownload(this, s.id, remotePath, fileName, fileSize)
            toast("已加入下载队列")
        }
        b.btnOpenExternal.setOnClickListener { confirmOpenExternal() }
    }

    private fun confirmOpenExternal() {
        if (fileSize > 300L * 1024 * 1024) {
            MaterialAlertDialogBuilder(this)
                .setTitle("文件较大")
                .setMessage("该文件约 ${Paths.formatSize(fileSize)}，需要先完整下载到缓存才能用其他应用打开。继续吗？")
                .setNegativeButton("取消", null)
                .setPositiveButton("继续") { _, _ -> openExternal() }
                .show()
        } else {
            openExternal()
        }
    }

    private fun openExternal() {
        b.loading.visibility = View.VISIBLE
        b.btnOpenExternal.isEnabled = false
        b.btnDownloadHere.isEnabled = false
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val url = api!!.resolveDownloadUrl(remotePath)
                    val dir = File(cacheDir, "preview").apply { mkdirs() }
                    val safeName = fileName.replace('/', '_')
                    val f = File(dir, safeName)
                    api!!.openStream(url).use { r ->
                        val input = r.body?.byteStream() ?: throw Exception("空响应")
                        input.use { inp -> f.outputStream().use { out -> inp.copyTo(out) } }
                    }
                    f
                }
                val uri = FileProvider.getUriForFile(this@ViewerActivity, "${packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, Paths.mimeOf(fileName))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(intent, "用其他应用打开"))
            } catch (e: Exception) {
                toast("打开失败：${e.message}")
            } finally {
                b.loading.visibility = View.GONE
                b.btnOpenExternal.isEnabled = true
                b.btnDownloadHere.isEnabled = true
            }
        }
    }

    private fun showError(message: String) {
        b.loading.visibility = View.GONE
        b.imageView.visibility = View.GONE
        b.textScroll.visibility = View.GONE
        b.unsupportedBox.visibility = View.GONE
        b.playerView.visibility = View.GONE
        b.tvError.text = message
        b.tvError.visibility = View.VISIBLE
    }

    private fun releasePlayer() {
        player?.let {
            b.playerView.player = null
            it.release()
        }
        player = null
    }

    override fun onStop() {
        super.onStop()
        releasePlayer()
    }
}