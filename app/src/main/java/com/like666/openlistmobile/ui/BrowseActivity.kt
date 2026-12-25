package com.like666.openlistmobile.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.like666.openlistmobile.R
import com.like666.openlistmobile.data.FileItem
import com.like666.openlistmobile.data.OpenListApi
import com.like666.openlistmobile.data.ServerConfig
import com.like666.openlistmobile.data.SessionStore
import com.like666.openlistmobile.databinding.ActivityBrowseBinding
import com.like666.openlistmobile.databinding.ItemFileBinding
import com.like666.openlistmobile.databinding.ItemFooterBinding
import com.like666.openlistmobile.transfer.TransferService
import com.like666.openlistmobile.util.Paths
import com.like666.openlistmobile.util.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BrowseActivity : AppCompatActivity() {

    private lateinit var b: ActivityBrowseBinding
    private lateinit var server: ServerConfig
    private lateinit var api: OpenListApi

    private val items = ArrayList<FileItem>()
    private var total = 0
    private var loadedPage = 0
    private val perPage = 200

    private val selection = LinkedHashSet<String>()
    private var currentPath = "/"
    private val pathHistory = ArrayList<String>()

    private var searchKeyword: String? = null
    private var orderBy = "name"
    private var order = "asc"

    private var loadingJob: Job? = null
    private val adapter = FileAdapter()

    private val openDocs =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            if (uris.isEmpty()) return@registerForActivityResult
            uris.forEach { TransferService.startUpload(this, server.id, currentPath, it) }
            toast("已加入上传队列：${uris.size} 个文件")
        }

    private val storagePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) doDownloadSelected() else toast("需要存储权限才能保存到系统下载目录")
        }

    private val showFooter: Boolean
        get() = searchKeyword == null && loadedPage > 0 && items.size < total && items.isNotEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityBrowseBinding.inflate(layoutInflater)
        setContentView(b.root)
        setSupportActionBar(b.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        b.toolbar.setNavigationOnClickListener { goUp() }

        val serverId = intent.getStringExtra("server_id") ?: SessionStore.getActiveId()
        val s = serverId?.let { SessionStore.get(it) } ?: SessionStore.active()
        if (s == null) {
            toast("请先添加服务器")
            finish()
            return
        }
        server = s
        api = OpenListApi(server)

        b.recycler.layoutManager = LinearLayoutManager(this)
        b.recycler.adapter = adapter
        b.recycler.addItemDecoration(DividerItemDecoration(this, DividerItemDecoration.VERTICAL))

        b.swipe.setColorSchemeColors(ContextCompat.getColor(this, R.color.primary))
        b.swipe.setOnRefreshListener { reloadCurrent() }
        b.btnRetry.setOnClickListener { reloadCurrent() }

        b.fab.setOnClickListener { showFabMenu() }

        b.btnSelectAll.setOnClickListener { toggleSelectAll() }
        b.btnDownload.setOnClickListener { downloadSelected() }
        b.btnRename.setOnClickListener { renameSelected() }
        b.btnMove.setOnClickListener { moveOrCopy(isMove = true) }
        b.btnCopy.setOnClickListener { moveOrCopy(isMove = false) }
        b.btnDelete.setOnClickListener { deleteSelected() }
        b.btnCancelSelection.setOnClickListener {
            selection.clear()
            updateSelectionUi()
        }

        onBackPressedDispatcher.addCallback(this) { goUp() }

        updateSelectionUi()
        load("/")
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.browse_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_search -> inputDialog("搜索文件", searchKeyword ?: "", "输入关键词") { kw ->
                if (kw.isNotEmpty()) doSearch(kw)
            }
            R.id.action_sort -> showSortDialog()
            R.id.action_refresh -> reloadCurrent()
            R.id.action_new_folder -> showNewFolderDialog()
            R.id.action_upload -> openDocs.launch(arrayOf("*/*"))
            R.id.action_webdav -> showWebDavDialog()
            R.id.action_switch_server -> showSwitchServerDialog()
            R.id.action_transfers -> startActivity(Intent(this, TransfersActivity::class.java))
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    // ---------------------------------------------------------------- data loading

    private fun load(path: String, refresh: Boolean = false, append: Boolean = false, page: Int = 1) {
        loadingJob?.cancel()
        loadingJob = lifecycleScope.launch {
            val target = Paths.normalize(path)
            if (!append) {
                searchKeyword = null
                showEmpty(null)
                showLoading(true)
            }
            try {
                val res = withContext(Dispatchers.IO) {
                    api.list(target, page, perPage, orderBy, order, refresh)
                }
                if (!append) {
                    items.clear()
                    selection.clear()
                    currentPath = target
                }
                items.addAll(res.content)
                total = res.total
                loadedPage = page
                if (items.isEmpty()) showEmpty("这个文件夹是空的") else showEmpty(null)
                b.swipe.isRefreshing = false
                showLoading(false)
                updateSelectionUi()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                b.swipe.isRefreshing = false
                showLoading(false)
                if (append) {
                    toast(e.message ?: "加载失败")
                } else {
                    items.clear()
                    total = 0
                    loadedPage = 0
                    selection.clear()
                    showEmpty(errorText(e), retry = true)
                    updateSelectionUi()
                }
            }
        }
    }

    private fun doSearch(keyword: String) {
        loadingJob?.cancel()
        selection.clear()
        loadingJob = lifecycleScope.launch {
            showEmpty(null)
            showLoading(true)
            try {
                val res = withContext(Dispatchers.IO) { api.search(currentPath, keyword, 1, 50) }
                searchKeyword = keyword
                items.clear()
                items.addAll(res.items)
                total = res.total
                loadedPage = 1
                if (items.isEmpty()) showEmpty("没有找到匹配「$keyword」的文件") else showEmpty(null)
                showLoading(false)
                updateSelectionUi()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                searchKeyword = null
                items.clear()
                total = 0
                loadedPage = 0
                showLoading(false)
                showEmpty(errorText(e), retry = false)
                updateSelectionUi()
            }
        }
    }

    private fun reloadCurrent() {
        val kw = searchKeyword
        if (kw != null) doSearch(kw) else load(currentPath, refresh = true)
    }

    private fun loadMore() {
        if (searchKeyword != null || items.size >= total) return
        load(currentPath, append = true, page = loadedPage + 1)
    }

    private fun exitSearch() {
        searchKeyword = null
        load(currentPath)
    }

    private fun goUp() {
        if (selection.isNotEmpty()) {
            selection.clear()
            updateSelectionUi()
            return
        }
        if (searchKeyword != null) {
            exitSearch()
            return
        }
        if (pathHistory.isNotEmpty()) {
            val prev = pathHistory.removeAt(pathHistory.size - 1)
            load(prev)
        } else {
            finish()
        }
    }

    private fun navigateTo(target: String) {
        val normalized = Paths.normalize(target)
        if (normalized == currentPath && searchKeyword == null) return
        pathHistory.add(currentPath)
        load(normalized)
    }

    private fun errorText(e: Exception): String = e.message ?: "加载失败，请检查网络或服务器状态"

    private fun showLoading(on: Boolean) {
        b.loading.visibility = if (on && items.isEmpty()) View.VISIBLE else View.GONE
        b.topProgress.visibility = if (on && items.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun showEmpty(message: String?, retry: Boolean = false) {
        if (message == null) {
            b.emptyBox.visibility = View.GONE
            return
        }
        b.emptyBox.visibility = View.VISIBLE
        b.tvEmpty.text = message
        b.btnRetry.visibility = if (retry) View.VISIBLE else View.GONE
    }

    // ---------------------------------------------------------------- title & breadcrumb

    private fun updateTitleAndBreadcrumb() {
        val bar = supportActionBar
        if (selection.isNotEmpty()) {
            bar?.title = "已选择 ${selection.size} 项"
            bar?.subtitle = null
        } else if (searchKeyword != null) {
            bar?.title = "搜索：$searchKeyword"
            bar?.subtitle = "共 $total 个结果"
        } else {
            bar?.title = if (currentPath == "/") server.name else Paths.name(currentPath)
            bar?.subtitle = "${server.name} · $currentPath"
        }
        val searching = searchKeyword != null
        b.breadcrumbScroll.visibility = if (searching) View.GONE else View.VISIBLE
        if (!searching) rebuildBreadcrumb()
    }

    private fun rebuildBreadcrumb() {
        b.breadcrumb.removeAllViews()
        val primary = ContextCompat.getColor(this, R.color.primary)
        val normal = ContextCompat.getColor(this, R.color.onSurfaceVariant)

        fun addCrumb(text: String, target: String, isCurrent: Boolean) {
            val tv = TextView(this)
            tv.text = text
            tv.textSize = 14f
            tv.setTextColor(if (isCurrent) primary else normal)
            tv.setPadding(dp(6), dp(3), dp(6), dp(3))
            tv.setOnClickListener { navigateTo(target) }
            b.breadcrumb.addView(tv)
        }

        addCrumb("根目录", "/", currentPath == "/")
        var acc = ""
        for (seg in Paths.segments(currentPath)) {
            val sep = TextView(this)
            sep.text = "/"
            sep.textSize = 13f
            sep.setTextColor(normal)
            sep.setPadding(0, dp(3), 0, dp(3))
            b.breadcrumb.addView(sep)
            acc += "/$seg"
            addCrumb(seg, acc, acc == currentPath)
        }
        b.breadcrumbScroll.post { b.breadcrumbScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    // ---------------------------------------------------------------- selection

    private fun updateSelectionUi(changed: Boolean = true) {
        val selecting = selection.isNotEmpty()
        b.selectionBar.visibility = if (selecting) View.VISIBLE else View.GONE
        b.fab.visibility = if (selecting) View.GONE else View.VISIBLE
        b.btnRename.isEnabled = selection.size == 1
        b.btnRename.alpha = if (selection.size == 1) 1f else 0.35f
        val allSelected = items.isNotEmpty() && items.all { selection.contains(it.absPath(currentPath)) }
        b.btnSelectAll.text = if (selecting && allSelected) "取消全选" else "全选"
        if (changed) adapter.notifyDataSetChanged()
        updateTitleAndBreadcrumb()
    }

    private fun toggleSelection(path: String) {
        if (selection.contains(path)) selection.remove(path) else selection.add(path)
        updateSelectionUi()
    }

    private fun selectedItems(): List<FileItem> =
        items.filter { selection.contains(it.absPath(currentPath)) }

    private fun toggleSelectAll() {
        val paths = items.map { it.absPath(currentPath) }
        val allSelected = paths.isNotEmpty() && paths.all { selection.contains(it) }
        selection.clear()
        if (!allSelected) selection.addAll(paths)
        updateSelectionUi()
    }

    // ---------------------------------------------------------------- file actions

    private fun downloadSelected() {
        val files = selectedItems().filter { !it.isDir }
        if (files.isEmpty()) {
            toast("请选择要下载的文件（文件夹请进入后再选择）")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        doDownloadSelected()
    }

    private fun doDownloadSelected() {
        val files = selectedItems().filter { !it.isDir }
        if (files.isEmpty()) return
        files.forEach {
            TransferService.startDownload(this, server.id, it.absPath(currentPath), it.name, it.size)
        }
        toast("已加入下载队列：${files.size} 个文件，保存在「下载/OpenList」")
        selection.clear()
        updateSelectionUi()
    }

    private fun renameSelected() {
        val sel = selectedItems()
        if (sel.size != 1) return
        val item = sel[0]
        val fullPath = item.absPath(currentPath)
        inputDialog("重命名", item.name, "新名称") { newName ->
            if (newName.isEmpty()) return@inputDialog
            if (newName.contains('/')) {
                toast("名称不能包含 /")
                return@inputDialog
            }
            if (newName == item.name) return@inputDialog
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) { api.rename(fullPath, newName) }
                    toast("已重命名为 $newName")
                    selection.clear()
                    updateSelectionUi()
                    reloadCurrent()
                } catch (e: Exception) {
                    toast("重命名失败：${e.message}")
                }
            }
        }
    }

    private fun deleteSelected() {
        val sel = selectedItems()
        if (sel.isEmpty()) return
        MaterialAlertDialogBuilder(this)
            .setTitle("删除确认")
            .setMessage("确定删除选中的 ${sel.size} 项？\n此操作不可恢复，文件会从服务器/存储中移除。")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ ->
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            sel.groupBy({ Paths.parent(it.absPath(currentPath)) }, { it.name })
                                .forEach { (dir, names) -> api.remove(dir, names) }
                        }
                        toast("已删除 ${sel.size} 项")
                        selection.clear()
                        updateSelectionUi()
                        reloadCurrent()
                    } catch (e: Exception) {
                        toast("删除失败：${e.message}")
                    }
                }
            }
            .show()
    }

    private fun moveOrCopy(isMove: Boolean) {
        val sel = selectedItems()
        if (sel.isEmpty()) return
        FolderPicker.show(this, api, currentPath) { dest ->
            val dst = Paths.normalize(dest)
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        sel.groupBy({ Paths.parent(it.absPath(currentPath)) }, { it.name })
                            .forEach { (srcDir, names) ->
                                if (isMove) api.move(srcDir, dst, names) else api.copy(srcDir, dst, names)
                            }
                    }
                    toast((if (isMove) "已移动到 " else "已复制到 ") + dst)
                    selection.clear()
                    updateSelectionUi()
                    reloadCurrent()
                } catch (e: Exception) {
                    toast((if (isMove) "移动失败：" else "复制失败：") + e.message)
                }
            }
        }
    }

    // ---------------------------------------------------------------- dialogs

    private fun showFabMenu() {
        val popup = PopupMenu(this, b.fab)
        popup.menu.add("上传文件")
        popup.menu.add("新建文件夹")
        popup.setOnMenuItemClickListener { item ->
            when (item.title.toString()) {
                "上传文件" -> openDocs.launch(arrayOf("*/*"))
                else -> showNewFolderDialog()
            }
            true
        }
        popup.show()
    }

    private fun showNewFolderDialog() {
        inputDialog("新建文件夹", "", "文件夹名称") { name ->
            if (name.isEmpty()) return@inputDialog
            if (name.contains('/')) {
                toast("名称不能包含 /")
                return@inputDialog
            }
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) { api.mkdir(Paths.join(currentPath, name)) }
                    toast("已创建 $name")
                    reloadCurrent()
                } catch (e: Exception) {
                    toast("创建失败：${e.message}")
                }
            }
        }
    }

    private fun showSortDialog() {
        val options = listOf(
            Triple("名称 ↑", "name", "asc"),
            Triple("名称 ↓", "name", "desc"),
            Triple("大小 ↑", "size", "asc"),
            Triple("大小 ↓", "size", "desc"),
            Triple("修改时间 ↑", "modified", "asc"),
            Triple("修改时间 ↓", "modified", "desc")
        )
        val labels = options.map { it.first }.toTypedArray()
        val checked = options.indexOfFirst { it.second == orderBy && it.third == order }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle("排序方式")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                orderBy = options[which].second
                order = options[which].third
                dialog.dismiss()
                reloadCurrent()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showWebDavDialog() {
        val dav = "${server.url.trimEnd('/')}/dav"
        MaterialAlertDialogBuilder(this)
            .setTitle("WebDAV 地址")
            .setMessage(
                "地址：$dav\n用户名：${server.username}\n密码：服务器密码\n\n" +
                    "在 OpenMount 挂载器或 RaiDrive 中选择 WebDAV，填入以上信息即可挂载为本地磁盘。"
            )
            .setNeutralButton("复制地址") { _, _ ->
                val cm = getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("webdav", dav))
                toast("已复制 WebDAV 地址")
            }
            .setPositiveButton("关闭", null)
            .show()
    }

    private fun showSwitchServerDialog() {
        val list = SessionStore.load()
        val names = list.map { it.name + if (it.id == server.id) "（当前）" else "" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("切换服务器")
            .setItems(names) { _, which ->
                val s = list[which]
                if (s.id == server.id) return@setItems
                SessionStore.setActiveId(s.id)
                server = s
                api = OpenListApi(s)
                pathHistory.clear()
                selection.clear()
                searchKeyword = null
                currentPath = "/"
                items.clear()
                total = 0
                loadedPage = 0
                updateSelectionUi()
                load("/")
            }
            .show()
    }

    private fun inputDialog(title: String, initial: String, hintText: String, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(initial)
            hint = hintText
            isSingleLine = true
            setSelection(initial.length)
        }
        val container = FrameLayout(this).apply {
            val pad = dp(20)
            setPadding(pad, pad / 2, pad, 0)
            addView(
                input,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
            )
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(container)
            .setNegativeButton("取消", null)
            .setPositiveButton("确定") { _, _ -> onOk(input.text.toString().trim()) }
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ---------------------------------------------------------------- adapter

    private inner class FileAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private val typeItem = 0
        private val typeFooter = 1

        inner class ItemHolder(val b: ItemFileBinding) : RecyclerView.ViewHolder(b.root)
        inner class FooterHolder(val b: ItemFooterBinding) : RecyclerView.ViewHolder(b.root)

        override fun getItemCount(): Int = items.size + if (showFooter) 1 else 0

        override fun getItemViewType(position: Int): Int =
            if (showFooter && position == items.size) typeFooter else typeItem

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == typeFooter) FooterHolder(ItemFooterBinding.inflate(inflater, parent, false))
            else ItemHolder(ItemFileBinding.inflate(inflater, parent, false))
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is FooterHolder) {
                holder.b.tvFooter.text = "加载更多（已加载 ${items.size} / 共 $total 项）"
                holder.b.tvFooter.setOnClickListener { loadMore() }
                return
            }
            val item = items[position]
            val vb = (holder as ItemHolder).b
            val path = item.absPath(currentPath)

            vb.tvIcon.text = Paths.kindOf(item.name, item.isDir).emoji
            vb.tvName.text = item.name
            val meta = if (item.isDir) "文件夹" else Paths.formatSize(item.size)
            val time = Paths.formatTime(item.modified)
            val prefix = if (searchKeyword != null && item.parent.isNotEmpty()) "${item.parent} · " else ""
            vb.tvSub.text = prefix + meta + if (time.isNotEmpty()) " · $time" else ""

            val selecting = selection.isNotEmpty()
            vb.cbSelect.visibility = if (selecting) View.VISIBLE else View.GONE
            vb.cbSelect.isChecked = selection.contains(path)

            vb.root.setOnClickListener { onItemClick(item, path) }
            vb.root.setOnLongClickListener {
                if (!selection.contains(path)) toggleSelection(path)
                true
            }
        }
    }

    private fun onItemClick(item: FileItem, path: String) {
        if (selection.isNotEmpty()) {
            toggleSelection(path)
            return
        }
        if (item.isDir) {
            if (searchKeyword != null) {
                searchKeyword = null
                pathHistory.add(currentPath)
                selection.clear()
                load(path)
            } else {
                pathHistory.add(currentPath)
                load(path)
            }
        } else {
            startActivity(
                Intent(this, ViewerActivity::class.java)
                    .putExtra("server_id", server.id)
                    .putExtra("path", path)
                    .putExtra("name", item.name)
                    .putExtra("size", item.size)
            )
        }
    }
}