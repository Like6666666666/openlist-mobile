package com.like666.openlistmobile.transfer

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.like666.openlistmobile.OpenListApp
import com.like666.openlistmobile.R
import com.like666.openlistmobile.data.OpenListApi
import com.like666.openlistmobile.data.SessionStore
import com.like666.openlistmobile.ui.TransfersActivity
import com.like666.openlistmobile.util.Paths
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Foreground service executing upload / download jobs sequentially. */
class TransferService : Service() {

    private val executor = Executors.newSingleThreadExecutor()
    private val pending = AtomicInteger(0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action != ACTION_UPLOAD && action != ACTION_DOWNLOAD) {
            stopSelf()
            return START_NOT_STICKY
        }
        val server = intent.getStringExtra(EXTRA_SERVER_ID)?.let { SessionStore.get(it) }
        if (server == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val task: TransferTask = if (action == ACTION_UPLOAD) {
            val uri = Uri.parse(intent.getStringExtra(EXTRA_URI) ?: return START_NOT_STICKY)
            val dir = intent.getStringExtra(EXTRA_DIR) ?: "/"
            val (name, size) = queryNameAndSize(uri)
            TransferTask(
                id = TransferCenter.nextId(),
                type = TYPE_UPLOAD,
                serverId = server.id,
                serverName = server.name,
                remotePath = Paths.join(dir, name),
                dir = dir,
                uri = uri.toString(),
                name = name,
                total = size,
                dest = "上传到 ${Paths.join(dir, name)}"
            )
        } else {
            val path = intent.getStringExtra(EXTRA_PATH) ?: return START_NOT_STICKY
            val name = intent.getStringExtra(EXTRA_NAME) ?: Paths.name(path)
            val size = intent.getLongExtra(EXTRA_SIZE, 0L)
            TransferTask(
                id = TransferCenter.nextId(),
                type = TYPE_DOWNLOAD,
                serverId = server.id,
                serverName = server.name,
                remotePath = path,
                dir = Paths.parent(path),
                uri = "",
                name = name,
                total = size,
                dest = "下载/OpenList/$name"
            )
        }

        TransferCenter.add(task)
        if (pending.incrementAndGet() == 1) {
            startForegroundCompat(buildNotification(task, "准备传输…", indeterminate = true))
        }

        executor.execute {
            try {
                if (task.type == TYPE_UPLOAD) runUpload(task) else runDownload(task)
            } catch (e: Exception) {
                task.status = "失败"
                task.error = e.message ?: e.javaClass.simpleName
                TransferCenter.notifyChanged()
            } finally {
                val left = pending.decrementAndGet()
                if (left <= 0) {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun queryNameAndSize(uri: Uri): Pair<String, Long> {
        var name = "upload_${System.currentTimeMillis()}"
        var size = -1L
        try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (ni >= 0) c.getString(ni)?.let { name = it }
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        } catch (_: Exception) {
        }
        return name to size
    }

    private fun runUpload(task: TransferTask) {
        val server = SessionStore.get(task.serverId) ?: throw Exception("服务器配置不存在")
        val api = OpenListApi(server)
        task.status = "传输中"
        TransferCenter.notifyChanged()
        var lastNotify = 0L
        var lastDone = 0L
        val input = contentResolver.openInputStream(Uri.parse(task.uri)) ?: throw Exception("无法读取所选文件")
        input.use { stream ->
            api.upload(
                remotePath = task.remotePath,
                stream = stream,
                length = if (task.total > 0) task.total else null,
                onProgress = { done ->
                    task.done = done
                    val now = System.currentTimeMillis()
                    if (now - lastNotify > 250) {
                        lastNotify = now
                        lastDone = done
                        TransferCenter.notifyChanged()
                        notifyProgress(task)
                    }
                }
            )
        }
        if (task.total > 0) task.done = task.total
        task.status = "已完成"
        task.error = null
        TransferCenter.notifyChanged()
        updateNotification(buildNotification(task, "上传完成", indeterminate = false, percent = 100))
        lastDone = lastDone
    }

    private fun runDownload(task: TransferTask) {
        val server = SessionStore.get(task.serverId) ?: throw Exception("服务器配置不存在")
        val api = OpenListApi(server, readTimeoutSec = 0)
        task.status = "解析下载链接"
        TransferCenter.notifyChanged()
        val url = kotlinx.coroutines.runBlocking { api.resolveDownloadUrl(task.remotePath) }

        val resp = api.openStream(url, withAuth = true)
        resp.use { r ->
            val body = r.body ?: throw Exception("空响应")
            val total = if (task.total > 0) task.total else body.contentLength()
            val mime = r.header("Content-Type")?.substringBefore(';')?.takeIf { it.isNotBlank() }
                ?: Paths.mimeOf(task.name)

            var mediaUri: Uri? = null
            var file: File? = null
            val output: java.io.OutputStream
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, task.name)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OpenList")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw Exception("无法在系统下载目录创建文件")
                mediaUri = uri
                output = contentResolver.openOutputStream(uri) ?: throw Exception("无法写入下载目录")
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "OpenList")
                if (!dir.exists()) dir.mkdirs()
                val existing = dir.list()?.toSet() ?: emptySet()
                val f = File(dir, Paths.uniqueName(task.name, existing))
                file = f
                output = FileOutputStream(f)
            }

            try {
                output.use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastNotify = 0L
                        var lastPercent = -1
                        task.status = "传输中"
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            out.write(buf, 0, n)
                            done += n
                            task.done = done
                            val now = System.currentTimeMillis()
                            if (now - lastNotify > 300) {
                                lastNotify = now
                                TransferCenter.notifyChanged()
                                notifyProgress(task)
                            }
                            lastPercent = lastPercent
                        }
                        out.flush()
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaUri != null) {
                    val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    contentResolver.update(mediaUri, done, null, null)
                }
                if (total > 0) task.done = total
                task.status = "已完成"
                task.error = null
                TransferCenter.notifyChanged()
                updateNotification(buildNotification(task, "下载完成", indeterminate = false, percent = 100))
            } catch (e: Exception) {
                try {
                    if (mediaUri != null) contentResolver.delete(mediaUri, null, null)
                    file?.delete()
                } catch (_: Exception) {
                }
                throw e
            }
        }
    }

    private fun notifyProgress(task: TransferTask) {
        updateNotification(buildNotification(task, task.status, indeterminate = task.total <= 0, percent = percentOf(task)))
    }

    private fun percentOf(task: TransferTask): Int {
        if (task.total <= 0) return 0
        return ((task.done * 100) / task.total).toInt().coerceIn(0, 100)
    }

    private fun buildNotification(task: TransferTask, status: String, indeterminate: Boolean, percent: Int = -1): Notification {
        val openIntent = Intent(this, TransfersActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val verb = if (task.isUpload) "上传" else "下载"
        val p = if (percent >= 0) percent else if (task.total > 0) percentOf(task) else 0
        val detail = when {
            task.total > 0 -> "${Paths.formatSize(task.done)} / ${Paths.formatSize(task.total)}  ·  $p%"
            task.done > 0 -> Paths.formatSize(task.done)
            else -> status
        }
        return NotificationCompat.Builder(this, OpenListApp.CHANNEL_TRANSFER)
            .setSmallIcon(if (task.isUpload) android.R.drawable.stat_sys_upload else android.R.drawable.stat_sys_download)
            .setContentTitle("$verb ${task.name}")
            .setContentText(status)
            .setSubText(detail)
            .setProgress(100, p, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
    }

    private fun updateNotification(n: Notification) {
        try {
            androidx.core.app.NotificationManagerCompat.from(this).notify(NOTIF_ID, n)
        } catch (_: SecurityException) {
        }
    }

    private fun startForegroundCompat(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    companion object {
        const val ACTION_UPLOAD = "com.like666.openlistmobile.action.UPLOAD"
        const val ACTION_DOWNLOAD = "com.like666.openlistmobile.action.DOWNLOAD"
        const val EXTRA_SERVER_ID = "server_id"
        const val EXTRA_DIR = "dir"
        const val EXTRA_URI = "uri"
        const val EXTRA_PATH = "path"
        const val EXTRA_NAME = "name"
        const val EXTRA_SIZE = "size"
        private const val NOTIF_ID = 4242

        fun startUpload(context: Context, serverId: String, dir: String, uri: Uri) {
            val i = Intent(context, TransferService::class.java).apply {
                action = ACTION_UPLOAD
                putExtra(EXTRA_SERVER_ID, serverId)
                putExtra(EXTRA_DIR, dir)
                putExtra(EXTRA_URI, uri.toString())
            }
            ContextCompat.startForegroundService(context, i)
        }

        fun startDownload(context: Context, serverId: String, path: String, name: String, size: Long) {
            val i = Intent(context, TransferService::class.java).apply {
                action = ACTION_DOWNLOAD
                putExtra(EXTRA_SERVER_ID, serverId)
                putExtra(EXTRA_PATH, path)
                putExtra(EXTRA_NAME, name)
                putExtra(EXTRA_SIZE, size)
            }
            ContextCompat.startForegroundService(context, i)
        }
    }
}