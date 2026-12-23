package com.project.atlas

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.project.atlas.core.BrowserTools
import com.project.atlas.core.MediaResource
import com.project.atlas.core.NetworkLogStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class ResourceDetectorActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TAB_ID = "extra_tab_id"
        const val EXTRA_PAGE_URL = "extra_page_url"
        const val EXTRA_USER_AGENT = "extra_user_agent"
        const val EXTRA_PLAY_URL = "extra_play_url"
    }

    private lateinit var recycler: RecyclerView
    private lateinit var emptyState: TextView
    private var tabId: String = ""
    private var pageUrl: String = ""
    private var userAgent: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_resource_detector)

        val rootView = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        if (rootView != null) {
            val initL = rootView.paddingLeft
            val initT = rootView.paddingTop
            val initR = rootView.paddingRight
            val initB = rootView.paddingBottom
            ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                v.setPadding(initL + bars.left, initT + bars.top, initR + bars.right, initB + bars.bottom)
                insets
            }
        }

        tabId = intent.getStringExtra(EXTRA_TAB_ID).orEmpty()
        pageUrl = intent.getStringExtra(EXTRA_PAGE_URL).orEmpty()
        userAgent = intent.getStringExtra(EXTRA_USER_AGENT).orEmpty()

        recycler = findViewById(R.id.recyclerResources)
        emptyState = findViewById(R.id.emptyResourcesState)
        recycler.layoutManager = LinearLayoutManager(this)

        findViewById<ImageButton>(R.id.btnBackDetector).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.btnClearResources).setOnClickListener {
            if (tabId.isNotEmpty()) NetworkLogStore.clearTab(tabId) else NetworkLogStore.clear()
            render()
        }

        render()
    }

    private fun render() {
        val items = NetworkLogStore.snapshotMedia(tabId.ifEmpty { null }, includeImages = false)
        if (items.isEmpty()) {
            recycler.visibility = View.GONE
            emptyState.visibility = View.VISIBLE
        } else {
            recycler.visibility = View.VISIBLE
            emptyState.visibility = View.GONE
        }
        recycler.adapter = ResourceAdapter(
            items = items,
            onClick = { item -> showItemActions(item) },
            onDownload = { item ->
                val mime = BrowserTools.guessMimeType(item)
                BrowserTools.enqueueMediaDownload(this, item.url, mime, userAgent, pageUrl)
            }
        )
    }

    private fun showItemActions(item: MediaResource) {
        val mime = BrowserTools.guessMimeType(item)
        val options = arrayOf("Reproduzir", "Baixar", "Copiar URL", "Player externo")
        MaterialAlertDialogBuilder(this)
            .setTitle("${item.ext.uppercase(Locale.ROOT)} · ${item.host}")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_PLAY_URL, item.url))
                        finish()
                    }
                    1 -> BrowserTools.enqueueMediaDownload(this, item.url, mime, userAgent, pageUrl)
                    2 -> BrowserTools.copyUrl(this, item.url)
                    3 -> BrowserTools.openExternalPlayer(this, item.url, mime)
                }
            }
            .show()
    }

    private class ResourceAdapter(
        private val items: List<MediaResource>,
        private val onClick: (MediaResource) -> Unit,
        private val onDownload: (MediaResource) -> Unit
    ) : RecyclerView.Adapter<ResourceAdapter.VH>() {

        private val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val time: TextView = v.findViewById(R.id.txtTime)
            val kind: TextView = v.findViewById(R.id.badgeKind)
            val ext: TextView = v.findViewById(R.id.badgeExt)
            val url: TextView = v.findViewById(R.id.txtUrl)
            val btnDownload: TextView = v.findViewById(R.id.btnDownloadResource)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_resource_row, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val (cat, ext) = NetworkLogStore.badgeLabels(item)
            holder.time.text = fmt.format(Date(item.timestampMs))
            holder.kind.text = cat
            holder.ext.text = ext
            holder.url.text = item.url
            holder.btnDownload.setOnClickListener { onDownload(item) }
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
