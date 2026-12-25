package com.like666.openlistmobile.transfer

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

data class TransferTask(
    val id: Long,
    val type: String,
    val serverId: String,
    val serverName: String,
    val remotePath: String,
    val dir: String,
    val uri: String,
    val name: String,
    val total: Long,
    val dest: String = "",
    @Volatile var done: Long = 0,
    @Volatile var status: String = "排队中",
    @Volatile var error: String? = null
) {
    val isFinished: Boolean get() = status == "已完成" || status == "失败"
    val isUpload: Boolean get() = type == TYPE_UPLOAD
}

const val TYPE_UPLOAD = "upload"
const val TYPE_DOWNLOAD = "download"

/** In-memory list of transfer tasks (surfaced by TransfersActivity and notifications). */
object TransferCenter {
    private val seq = AtomicLong(System.currentTimeMillis())
    val tasks = CopyOnWriteArrayList<TransferTask>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun nextId(): Long = seq.incrementAndGet()

    fun add(task: TransferTask) {
        tasks.add(0, task)
        notifyChanged()
    }

    fun notifyChanged() {
        for (l in listeners) {
            try {
                l()
            } catch (_: Exception) {
            }
        }
    }

    fun listen(l: () -> Unit) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun unlisten(l: () -> Unit) {
        listeners.remove(l)
    }

    fun clearFinished() {
        tasks.removeAll { it.isFinished }
        notifyChanged()
    }

    fun noop() = Unit
}