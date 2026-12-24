package com.project.atlas

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

/**
 * Lightweight native PDF viewer backed by Android's built-in PdfRenderer (API 26+).
 */
class PdfViewerActivity : AppCompatActivity() {

    private var fileDescriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var recyclerView: RecyclerView? = null
    private var pdfAdapter: PdfPagesAdapter? = null
    private var pdfUri: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        pdfUri = intent?.data ?: intent?.getStringExtra(EXTRA_URI)?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val titleText = intent?.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: pdfUri?.lastPathSegment?.substringAfterLast('/')
            ?: "PDF"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1016"))
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#141922"))
            val p = (12 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
        }

        val backBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { finish() }
        }

        val titleView = TextView(this).apply {
            text = titleText
            setTextColor(Color.WHITE)
            textSize = 16f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (12 * resources.displayMetrics.density).toInt()
            }
        }

        val pageCounter = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#9BA6B8"))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = (8 * resources.displayMetrics.density).toInt()
            }
        }

        val openExternalBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_open_external)
            setColorFilter(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Abrir em app externo"
            val p = (6 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
            setOnClickListener {
                val u = pdfUri ?: return@setOnClickListener
                runCatching {
                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(u, "application/pdf")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(viewIntent, "Abrir PDF com"))
                }.onFailure {
                    Toast.makeText(this@PdfViewerActivity, "Nenhum app externo encontrado para PDF", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val shareBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_share)
            setColorFilter(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Compartilhar PDF"
            val p = (6 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
            setOnClickListener {
                val u = pdfUri ?: return@setOnClickListener
                runCatching {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, u)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(shareIntent, "Compartilhar PDF"))
                }
            }
        }

        bar.addView(backBtn)
        bar.addView(titleView)
        bar.addView(pageCounter)
        bar.addView(openExternalBtn)
        bar.addView(shareBtn)
        root.addView(bar)

        val recycler = RecyclerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setBackgroundColor(Color.parseColor("#0D1016"))
        }
        val lm = LinearLayoutManager(this)
        recycler.layoutManager = lm
        root.addView(recycler)
        setContentView(root)

        val target = pdfUri
        if (target == null) {
            Toast.makeText(this, "Arquivo PDF inválido", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val opened = runCatching {
            val pfd = if (target.scheme == "file") {
                ParcelFileDescriptor.open(File(target.path.orEmpty()), ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                contentResolver.openFileDescriptor(target, "r")
            } ?: error("Não foi possível abrir o PDF")
            fileDescriptor = pfd
            PdfRenderer(pfd).also { renderer = it }
        }.getOrElse {
            Toast.makeText(this, "Erro ao abrir PDF: ${it.message}", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val total = opened.pageCount
        pageCounter.text = if (total > 0) "1 / $total" else "0 / 0"

        val adapter = PdfPagesAdapter(opened, resources.displayMetrics.widthPixels)
        pdfAdapter = adapter
        recyclerView = recycler
        recycler.adapter = adapter
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val first = lm.findFirstVisibleItemPosition()
                if (first >= 0 && total > 0) {
                    pageCounter.text = "${first + 1} / $total"
                }
            }
        })
    }

    override fun onDestroy() {
        pdfAdapter?.markClosing()
        recyclerView?.let { rv ->
            for (i in 0 until rv.childCount) {
                val vh = rv.getChildViewHolder(rv.getChildAt(i)) as? PdfPagesAdapter.PageVH
                if (vh != null) pdfAdapter?.recycleHolder(vh)
            }
            rv.adapter = null
            rv.recycledViewPool.clear()
        }
        recyclerView = null
        pdfAdapter = null
        renderer?.let { r ->
            synchronized(r) {
                runCatching { r.close() }
            }
        }
        runCatching { fileDescriptor?.close() }
        renderer = null
        fileDescriptor = null
        super.onDestroy()
    }

    private class PdfPagesAdapter(
        private val renderer: PdfRenderer,
        private val targetWidth: Int
    ) : RecyclerView.Adapter<PdfPagesAdapter.PageVH>() {

        @Volatile
        private var closing = false

        fun markClosing() {
            closing = true
        }

        class PageVH(
            val container: FrameLayout,
            val image: ImageView,
            var renderedBitmap: Bitmap? = null
        ) : RecyclerView.ViewHolder(container)

        fun recycleHolder(holder: PageVH) {
            holder.image.setImageDrawable(null)
            val bmp = holder.renderedBitmap
            holder.renderedBitmap = null
            if (bmp != null && !bmp.isRecycled) {
                bmp.recycle()
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageVH {
            val pad = (8 * parent.resources.displayMetrics.density).toInt()
            val frame = FrameLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setPadding(pad, pad / 2, pad, pad / 2)
            }
            val iv = ImageView(parent.context).apply {
                adjustViewBounds = true
                setBackgroundColor(Color.WHITE)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            frame.addView(iv)
            return PageVH(frame, iv)
        }

        override fun getItemCount(): Int = if (closing) 0 else runCatching { renderer.pageCount }.getOrDefault(0)

        override fun onBindViewHolder(holder: PageVH, position: Int) {
            recycleHolder(holder)
            if (closing) return
            runCatching {
                synchronized(renderer) {
                    if (closing) return
                    val page = renderer.openPage(position)
                    try {
                        val pageW = page.width.coerceAtLeast(1)
                        val pageH = page.height.coerceAtLeast(1)
                        var width = targetWidth.coerceIn(720, 1280)
                        var height = (width.toFloat() * pageH / pageW).toInt().coerceAtLeast(1)
                        if (height > MAX_RENDER_HEIGHT) {
                            val scale = MAX_RENDER_HEIGHT.toFloat() / height.toFloat()
                            height = MAX_RENDER_HEIGHT
                            width = (width * scale).toInt().coerceAtLeast(1)
                        }
                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        holder.renderedBitmap = bmp
                        holder.image.setImageBitmap(bmp)
                    } finally {
                        page.close()
                    }
                }
            }
        }

        override fun onViewRecycled(holder: PageVH) {
            recycleHolder(holder)
            super.onViewRecycled(holder)
        }

        override fun onFailedToRecycleView(holder: PageVH): Boolean {
            recycleHolder(holder)
            return true
        }

        companion object {
            private const val MAX_RENDER_HEIGHT = 2600
        }
    }

    companion object {
        const val EXTRA_URI = "extra_pdf_uri"
        const val EXTRA_TITLE = "extra_pdf_title"
    }
}
