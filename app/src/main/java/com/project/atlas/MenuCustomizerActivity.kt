package com.project.atlas

import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.project.atlas.core.MenuActionSpec
import com.project.atlas.core.MenuLayoutStore
import java.util.Collections
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class MenuCustomizerActivity : AppCompatActivity() {

    private val activeList = mutableListOf<MenuActionSpec>()
    private val extraList = mutableListOf<MenuActionSpec>()
    private lateinit var activeAdapter: TileAdapter
    private lateinit var extraAdapter: TileAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_menu_customizer)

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

        findViewById<ImageButton>(R.id.btnBackCustomizer).setOnClickListener { finish() }
        findViewById<TextView>(R.id.btnResetMenu).setOnClickListener {
            MenuLayoutStore.reset(this)
            reloadLists()
            Toast.makeText(this, "Menu redefinido para o padrão", Toast.LENGTH_SHORT).show()
        }

        val activeGrid = findViewById<RecyclerView>(R.id.activeMenuGrid)
        val extraGrid = findViewById<RecyclerView>(R.id.extraMenuGrid)
        activeGrid.layoutManager = GridLayoutManager(this, 5)
        extraGrid.layoutManager = GridLayoutManager(this, 5)

        activeAdapter = TileAdapter(activeList) { pos ->
            if (activeList.size <= 1) {
                Toast.makeText(this, "Mantenha pelo menos 1 item", Toast.LENGTH_SHORT).show()
                return@TileAdapter
            }
            val item = activeList.removeAt(pos)
            extraList.add(0, item)
            activeAdapter.notifyDataSetChanged()
            extraAdapter.notifyDataSetChanged()
            persist()
        }
        extraAdapter = TileAdapter(extraList) { pos ->
            val item = extraList.removeAt(pos)
            activeList.add(item)
            activeAdapter.notifyDataSetChanged()
            extraAdapter.notifyDataSetChanged()
            persist()
        }

        activeGrid.adapter = activeAdapter
        extraGrid.adapter = extraAdapter

        val helper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
            0
        ) {
            override fun onMove(
                rv: RecyclerView,
                vh: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = vh.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION || from == to) return false
                if (from < to) {
                    for (i in from until to) Collections.swap(activeList, i, i + 1)
                } else {
                    for (i in from downTo to + 1) Collections.swap(activeList, i, i - 1)
                }
                activeAdapter.notifyItemMoved(from, to)
                rv.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                return true
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, dir: Int) {}

            override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(vh, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    vh?.itemView?.animate()?.scaleX(1.08f)?.scaleY(1.08f)?.alpha(0.9f)?.setDuration(100)?.start()
                }
            }

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                vh.itemView.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(100).start()
                persist()
            }
        })
        helper.attachToRecyclerView(activeGrid)

        reloadLists()
    }

    private fun reloadLists() {
        activeList.clear()
        activeList.addAll(MenuLayoutStore.activeSpecs(this))
        extraList.clear()
        extraList.addAll(MenuLayoutStore.extraSpecs(this))
        activeAdapter.notifyDataSetChanged()
        extraAdapter.notifyDataSetChanged()
    }

    private fun persist() {
        MenuLayoutStore.saveActiveIds(this, activeList.map { it.id })
    }

    private class TileAdapter(
        private val items: List<MenuActionSpec>,
        private val onTap: (Int) -> Unit
    ) : RecyclerView.Adapter<TileAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.menuTileIcon)
            val label: TextView = v.findViewById(R.id.menuTileLabel)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_menu_tile, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val spec = items[position]
            holder.icon.setImageResource(spec.iconRes)
            holder.label.setText(spec.labelRes)
            holder.itemView.setOnClickListener {
                val p = holder.bindingAdapterPosition
                if (p != RecyclerView.NO_POSITION) onTap(p)
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
