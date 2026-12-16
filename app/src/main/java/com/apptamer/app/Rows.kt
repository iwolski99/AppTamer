package com.apptamer.app

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.apptamer.app.databinding.ItemAppBinding

data class Row(
    val key: String,
    val pkg: String?,
    val title: String,
    val subtitle: String,
    val value: String = "",
    val icon: Drawable? = null,
    val bar: Int? = null,      // 0..1000
    val dim: Boolean = false,  // greyed out (frozen / removed)
)

class RowAdapter(
    private val onClick: (Row) -> Unit,
    private val onLongClick: ((Row) -> Unit)? = null,
) : RecyclerView.Adapter<RowAdapter.VH>() {

    var rows: List<Row> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(val b: ItemAppBinding) : RecyclerView.ViewHolder(b.root)

    private val grey = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount() = rows.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val r = rows[pos]
        h.b.title.text = r.title
        h.b.subtitle.text = r.subtitle
        h.b.value.text = r.value
        h.b.icon.setImageDrawable(r.icon)
        h.b.icon.colorFilter = if (r.dim) grey else null
        h.b.icon.alpha = if (r.dim) 0.5f else 1f
        h.b.title.alpha = if (r.dim) 0.6f else 1f
        if (r.bar != null) {
            h.b.bar.visibility = View.VISIBLE
            h.b.bar.progress = r.bar
        } else h.b.bar.visibility = View.GONE
        h.b.root.setOnClickListener { onClick(r) }
        h.b.root.setOnLongClickListener { onLongClick?.invoke(r); onLongClick != null }
    }
}
