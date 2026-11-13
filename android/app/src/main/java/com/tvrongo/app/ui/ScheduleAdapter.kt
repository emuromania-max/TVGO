package com.tvrongo.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.tvrongo.app.R
import com.tvrongo.app.data.ProgramItem
import com.tvrongo.app.databinding.ItemProgramBinding
import com.tvrongo.app.notify.ReminderManager
import kotlinx.coroutines.launch

/** Lista de programe din grilă, cu clopoțel pentru reminder. */
class ScheduleAdapter(
    private val onBellClick: (ProgramItem) -> Unit
) : RecyclerView.Adapter<ScheduleAdapter.VH>() {

    private val items = ArrayList<ProgramItem>()
    private var channelKey: String = ""
    private var channelName: String = ""
    private val reminderState = HashMap<String, Boolean>()

    fun submit(newItems: List<ProgramItem>, key: String, name: String) {
        items.clear()
        items.addAll(newItems)
        channelKey = key
        channelName = name
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemProgramBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val b = holder.b
        b.time.text = item.time
        b.title.text = item.title

        val stateKey = "${item.time}|${item.title}"
        val scheduled = reminderState[stateKey]
        b.bell.setImageResource(
            if (scheduled == true) R.drawable.ic_bell else R.drawable.ic_bell_outline
        )
        if (scheduled == null && item.startEpochMs != null) {
            val ctx = b.root.context
            val appCtx = ctx.applicationContext
            kotlinx.coroutines.MainScope().launch {
                val s = ReminderManager.isScheduled(appCtx, channelKey, item.title, item.startEpochMs)
                reminderState[stateKey] = s
                b.bell.setImageResource(if (s) R.drawable.ic_bell else R.drawable.ic_bell_outline)
            }
        }
        b.bell.setOnClickListener { onBellClick(item) }
        b.root.setOnClickListener { onBellClick(item) }
    }

    inner class VH(val b: ItemProgramBinding) : RecyclerView.ViewHolder(b.root)
}
