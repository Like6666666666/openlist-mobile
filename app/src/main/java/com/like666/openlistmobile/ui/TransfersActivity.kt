package com.like666.openlistmobile.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.like666.openlistmobile.databinding.ActivityTransfersBinding
import com.like666.openlistmobile.databinding.ItemTransferBinding
import com.like666.openlistmobile.transfer.TransferCenter
import com.like666.openlistmobile.transfer.TransferTask
import com.like666.openlistmobile.util.Paths

class TransfersActivity : AppCompatActivity() {

    private lateinit var b: ActivityTransfersBinding
    private val adapter = TransferAdapter()
    private val listener: () -> Unit = {
        runOnUiThread {
            if (!isDestroyed) render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityTransfersBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.toolbar.setNavigationOnClickListener { finish() }
        b.recycler.layoutManager = LinearLayoutManager(this)
        b.recycler.adapter = adapter
        b.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == com.like666.openlistmobile.R.id.action_clear) {
                TransferCenter.clearFinished()
                render()
                true
            } else false
        }
        b.toolbar.inflateMenu(com.like666.openlistmobile.R.menu.transfers_menu)
    }

    override fun onStart() {
        super.onStart()
        TransferCenter.listen(listener)
        render()
    }

    override fun onStop() {
        super.onStop()
        TransferCenter.unlisten(listener)
    }

    private fun render() {
        adapter.notifyDataSetChanged()
        val empty = TransferCenter.tasks.isEmpty()
        b.emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        b.recycler.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private inner class TransferAdapter : RecyclerView.Adapter<TransferAdapter.VH>() {
        inner class VH(val b: ItemTransferBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemTransferBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = TransferCenter.tasks.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val t: TransferTask = TransferCenter.tasks[position]
            val vb = holder.b
            vb.tvKind.text = if (t.isUpload) "⬆" else "⬇"
            vb.tvName.text = t.name
            vb.tvStatus.text = t.status
            vb.tvSub.text = buildString {
                append(t.dest)
                if (t.total > 0) {
                    append(" · ")
                    append(Paths.formatSize(t.done))
                    append(" / ")
                    append(Paths.formatSize(t.total))
                }
            }
            val indeterminate = t.total <= 0 && !t.isFinished
            vb.progressBar.isIndeterminate = indeterminate
            if (!indeterminate) {
                val pct = if (t.isFinished && t.status == "已完成") 100
                else if (t.total > 0) ((t.done * 100) / t.total).toInt().coerceIn(0, 100) else 0
                vb.progressBar.progress = pct
            }
            vb.tvError.visibility = if (t.error != null) View.VISIBLE else View.GONE
            vb.tvError.text = t.error
        }
    }
}