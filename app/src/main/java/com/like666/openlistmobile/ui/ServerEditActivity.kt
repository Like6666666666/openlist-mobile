package com.like666.openlistmobile.ui

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.like666.openlistmobile.data.OpenListApi
import com.like666.openlistmobile.data.ServerConfig
import com.like666.openlistmobile.data.SessionStore
import com.like666.openlistmobile.databinding.ActivityServerEditBinding
import com.like666.openlistmobile.util.Paths
import com.like666.openlistmobile.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class ServerEditActivity : AppCompatActivity() {

    private lateinit var b: ActivityServerEditBinding
    private var existing: ServerConfig? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityServerEditBinding.inflate(layoutInflater)
        setContentView(b.root)

        val serverId = intent.getStringExtra("server_id")
        existing = serverId?.let { SessionStore.get(it) }
        b.toolbar.title = if (existing != null) "编辑服务器" else "添加服务器"
        b.toolbar.setNavigationOnClickListener { finish() }

        existing?.let { s ->
            b.etName.setText(s.name)
            b.etUrl.setText(s.url)
            b.etUsername.setText(s.username)
            b.etPassword.setText(s.password)
            b.swInsecure.isChecked = s.insecureTls
        }

        b.btnTest.setOnClickListener { attempt(testOnly = true) }
        b.btnSave.setOnClickListener { attempt(testOnly = false) }
    }

    private fun setBusy(on: Boolean) {
        busy = on
        b.btnTest.isEnabled = !on
        b.btnSave.isEnabled = !on
        b.btnTest.text = if (on) "连接中…" else "测试连接"
    }

    private fun attempt(testOnly: Boolean) {
        if (busy) return
        val url = Paths.normalizeServerUrl(b.etUrl.text?.toString().orEmpty())
        val username = b.etUsername.text?.toString().orEmpty().trim()
        val password = b.etPassword.text?.toString().orEmpty()
        val insecure = b.swInsecure.isChecked

        if (url.isEmpty()) {
            b.tilUrl.error = "请填写服务器地址"
            return
        }
        if (username.isEmpty()) {
            b.tilUsername.error = "请填写用户名"
            return
        }
        b.tilUrl.error = null
        b.tilUsername.error = null

        setBusy(true)
        lifecycleScope.launch {
            try {
                val token = withContext(Dispatchers.IO) {
                    OpenListApi.login(url, username, password, insecure)
                }
                setBusy(false)
                if (testOnly) {
                    toast("连接成功，登录正常 ✓")
                } else {
                    save(url, username, password, insecure, token)
                }
            } catch (e: Exception) {
                setBusy(false)
                if (testOnly) {
                    toast("连接失败：${e.message}")
                } else {
                    MaterialAlertDialogBuilder(this@ServerEditActivity)
                        .setTitle("登录验证失败")
                        .setMessage("${e.message}\n\n仍要保存该服务器吗？（保存后需重新登录成功才能浏览文件）")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("仍然保存") { _, _ ->
                            save(url, username, password, insecure, existing?.token.orEmpty())
                        }
                        .show()
                }
            }
        }
    }

    private fun save(url: String, username: String, password: String, insecure: Boolean, token: String) {
        val name = b.etName.text?.toString()?.trim().orEmpty().ifEmpty {
            url.substringAfter("://").substringBefore('/').ifEmpty { "OpenList" }
        }
        val server = ServerConfig(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = name,
            url = url,
            username = username,
            password = password,
            token = token,
            insecureTls = insecure
        )
        SessionStore.upsert(server)
        SessionStore.setActiveId(server.id)
        toast("已保存：${server.name}")
        setResult(RESULT_OK)
        finish()
    }
}