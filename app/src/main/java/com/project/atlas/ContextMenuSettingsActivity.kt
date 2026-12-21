package com.project.atlas

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.project.atlas.core.ContextMenuItemSpec
import com.project.atlas.core.ContextMenuStore
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Tela "Customize context menu" (Via 7.6.1 — print 65612.jpg).
 * Cabeçalho com seta voltar + título + botão REDEFINIR; lista com ícone outline,
 * rótulo em fonte regular do sistema e toggle circular azul à direita.
 */
class ContextMenuSettingsActivity : AppCompatActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var adapter: ContextToggleAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_context_menu_settings)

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

        findViewById<ImageButton>(R.id.btnBackContextMenu).setOnClickListener {
            finish()
        }

        findViewById<TextView>(R.id.btnResetContextMenu).setOnClickListener {
            ContextMenuStore.reset(this)
            adapter.notifyDataSetChanged()
            Toast.makeText(this, "Menu de contexto redefinido", Toast.LENGTH_SHORT).show()
        }

        recycler = findViewById(R.id.contextMenuRecycler)
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = ContextToggleAdapter(ContextMenuStore.ITEMS) { item ->
            ContextMenuStore.toggle(this, item.id)
        }
        recycler.adapter = adapter
    }

    private class ContextToggleAdapter(
        private val items: List<ContextMenuItemSpec>,
        private val onToggle: (ContextMenuItemSpec) -> Boolean
    ) : RecyclerView.Adapter<ContextToggleAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.ctxItemIcon)
            val label: TextView = v.findViewById(R.id.ctxItemLabel)
            val toggleDot: View = v.findViewById(R.id.ctxItemToggle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_context_toggle, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val ctx = holder.itemView.context
            holder.icon.setImageResource(item.iconRes)
            holder.label.text = item.label
            val enabled = ContextMenuStore.isEnabled(ctx, item.id)
            holder.toggleDot.isSelected = enabled

            holder.itemView.setOnClickListener {
                val nowEnabled = onToggle(item)
                holder.toggleDot.isSelected = nowEnabled
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
