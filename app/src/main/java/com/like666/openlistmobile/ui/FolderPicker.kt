package com.like666.openlistmobile.ui

import android.widget.ArrayAdapter
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.like666.openlistmobile.data.OpenListApi
import com.like666.openlistmobile.databinding.DialogPathPickerBinding
import com.like666.openlistmobile.util.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Simple remote folder picker: lists only directories and lets the user walk up / down. */
object FolderPicker {

    private const val UP_LABEL = "⬆ 返回上一级"
    private const val DIR_PREFIX = "📁  "

    fun show(
        activity: AppCompatActivity,
        api: OpenListApi,
        startPath: String,
        onPicked: (String) -> Unit
    ) {
        val binding = DialogPathPickerBinding.inflate(activity.layoutInflater)
        var path = Paths.normalize(startPath)
        val dirs = ArrayList<String>()
        val adapter = ArrayAdapter(activity, android.R.layout.simple_list_item_1, dirs)
        binding.lvDirs.adapter = adapter

        fun load(p: String) {
            path = p
            binding.tvPickerPath.text = p
            dirs.clear()
            dirs.add("正在加载…")
            adapter.notifyDataSetChanged()
            activity.lifecycleScope.launch {
                try {
                    val res = withContext(Dispatchers.IO) { api.list(p, page = 1, perPage = 500) }
                    if (path != p) return@launch
                    dirs.clear()
                    dirs.add(UP_LABEL)
                    res.content.filter { it.isDir }.forEach { dirs.add(DIR_PREFIX + it.name) }
                    if (dirs.size == 1) dirs.add("（此目录下没有子文件夹）")
                    adapter.notifyDataSetChanged()
                } catch (e: Exception) {
                    if (path != p) return@launch
                    dirs.clear()
                    dirs.add(UP_LABEL)
                    dirs.add("（加载失败：${e.message}）")
                    adapter.notifyDataSetChanged()
                }
            }
        }

        val dialog: AlertDialog = MaterialAlertDialogBuilder(activity)
            .setTitle("选择目标文件夹")
            .setView(binding.root)
            .setNegativeButton("取消", null)
            .setPositiveButton("选择当前目录", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val target = path
                dialog.dismiss()
                onPicked(target)
            }
        }
        binding.lvDirs.setOnItemClickListener { _, _, position, _ ->
            val label = dirs.getOrNull(position) ?: return@setOnItemClickListener
            when {
                label == UP_LABEL -> load(Paths.parent(path))
                label.startsWith("（") -> Unit
                label.startsWith(DIR_PREFIX) -> load(Paths.join(path, label.removePrefix(DIR_PREFIX)))
            }
        }
        load(path)
        dialog.show()
    }
}