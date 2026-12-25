package com.like666.openlistmobile.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.like666.openlistmobile.data.OpenListApi
import com.like666.openlistmobile.data.ServerConfig
import com.like666.openlistmobile.data.SessionStore
import com.like666.openlistmobile.databinding.ActivityServerListBinding
import com.like666.openlistmobile.databinding.ItemServerBinding
import com.like666.openlistmobile.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ServerListActivity : AppCompatActivity() {

    private lateinit var b: ActivityServerListBinding
    private val adapter = ServerAdapter()
    private val notifyPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityServerListBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.recycler.layoutManager = LinearLayoutManager(this)
        b.recycler.adapter = adapter
        b.fabAdd.setOnClickListener {
            startActivity(Intent(this, ServerEditActivity::class.java))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val list = SessionStore.load()
        adapter.update(list, SessionStore.getActiveId())
        val empty = list.isEmpty()
        b.emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        b.recycler.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private fun open(server: ServerConfig) {
        SessionStore.setActiveId(server.id)
        startActivity(Intent(this, BrowseActivity::class.java).putExtra("server_id", server.id))
    }

    private fun showServerMenu(server: ServerConfig) {
        val options = arrayOf("编辑", "测试连接", "设为当前并打开", "复制 WebDAV 地址", "删除")
        MaterialAlertDialogBuilder(this)
            .setTitle(server.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> startActivity(
                        Intent(this, ServerEditActivity::class.java).putExtra("server_id", server.id)
                    )
                    1 -> testConnection(server)
                    2 -> open(server)
                    3 -> {
                        val url = "${server.url.trimEnd('/')}/dav"
                        val cm = getSystemService(android.content.ClipboardManager::class.java)
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("webdav", url))
                        toast("已复制：$url")
                    }
                    4 -> MaterialAlertDialogBuilder(this)
                        .setTitle("删除服务器")
                        .setMessage("确定删除「${server.name}」？仅删除本机保存的配置，不会影响服务器数据。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除") { _, _ ->
                            SessionStore.delete(server.id)
                            refresh()
                        }.show()
                }
            }
            .show()
    }

    private fun testConnection(server: ServerConfig) {
        toast("正在测试连接…")
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    try {
                        OpenListApi(server).list("/", perPage = 1)
                    } catch (e: Exception) {
                        // Token may have expired: try logging in again with the saved password.
                        val token = OpenListApi.login(server.url, server.username, server.password, server.insecureTls)
                        SessionStore.updateToken(server.id, token)
                    }
                }
                toast("连接成功 ✓")
                refresh()
            } catch (e: Exception) {
                toast("连接失败：${e.message}")
            }
        }
    }

    private inner class ServerAdapter : RecyclerView.Adapter<ServerAdapter.VH>() {
        private var list: List<ServerConfig> = emptyList()
        private var activeId: String = ""

        fun update(l: List<ServerConfig>, active: String) {
            list = l
            activeId = active
            notifyDataSetChanged()
        }

        inner class VH(val b: ItemServerBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemServerBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = list.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val s = list[position]
            val vb = holder.b
            vb.tvAvatar.text = s.name.trim().take(1).uppercase().ifEmpty { "O" }
            vb.tvName.text = s.name
            val isActive = s.id == activeId
            vb.tvActive.visibility = if (isActive) View.VISIBLE else View.GONE
            vb.tvUrl.text = s.url
            vb.tvUser.text = "用户：${s.username}${if (s.insecureTls) " · 已忽略证书" else ""}"
            vb.root.setOnClickListener { open(s) }
            vb.root.setOnLongClickListener {
                showServerMenu(s)
                true
            }
        }
    }
}