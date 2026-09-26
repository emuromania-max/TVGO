package com.tvrongo.tv.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.tvrongo.tv.R
import com.tvrongo.tv.databinding.ItemDiagBinding

/** Starea unui test de diagnosticare. */
enum class DiagState { RUNNING, OK, FAIL }

/** Un test din ecranul de diagnostică. */
data class DiagItem(
    val name: String,
    val detail: String = "",
    val state: DiagState = DiagState.RUNNING,
)

/** Lista de teste, actualizată pe măsură ce rulează. */
class DiagnosticsAdapter : RecyclerView.Adapter<DiagnosticsAdapter.DiagViewHolder>() {

    private var items: List<DiagItem> = emptyList()

    fun submitItems(newItems: List<DiagItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun update(index: Int, item: DiagItem) {
        if (index !in items.indices) return
        items = items.toMutableList().apply { this[index] = item }
        notifyItemChanged(index)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DiagViewHolder {
        val binding = ItemDiagBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return DiagViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DiagViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class DiagViewHolder(
        private val binding: ItemDiagBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: DiagItem) {
            binding.diagName.text = item.name
            binding.diagDetail.text = item.detail

            val (icon, label, color) = when (item.state) {
                DiagState.RUNNING -> Triple(
                    R.drawable.bg_circle_running,
                    R.string.diag_running_state,
                    R.color.tv_text_secondary,
                )

                DiagState.OK -> Triple(R.drawable.bg_circle_ok, R.string.diag_ok, R.color.tv_success)
                DiagState.FAIL -> Triple(R.drawable.bg_circle_fail, R.string.diag_fail, R.color.tv_error)
            }

            binding.diagStatus.setImageResource(icon)
            binding.diagState.setText(label)
            binding.diagState.setTextColor(binding.root.context.getColor(color))
        }
    }
}
