package com.tvrongo.tv.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.tvrongo.tv.R
import com.tvrongo.tv.data.Channel
import com.tvrongo.tv.data.ChannelDetail
import com.tvrongo.tv.data.ProgramItem
import com.tvrongo.tv.db.Reminder
import com.tvrongo.tv.util.Bg

/**
 * Grila de program a unui canal, cu posibilitatea de a programa amintiri.
 *
 * Amintirile sunt păstrate local și declanșate cu `AlarmManager`;
 * notificarea apare cu 5 minute înainte de începerea emisiunii.
 */
class GuideActivity : Activity() {

    private lateinit var app: com.tvrongo.tv.TvroApplication
    private lateinit var listView: ListView
    private lateinit var titleView: TextView
    private lateinit var statusView: TextView
    private lateinit var reminderChip: TextView
    private lateinit var emptyView: TextView

    private var channel: Channel? = null
    private var programs: List<ProgramItem> = emptyList()
    private var selectedPosition = 0

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = programs.size
        override fun getItem(position: Int): ProgramItem = programs[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = convertView as? LinearLayout ?: buildRow()
            val program = programs[position]
            val timeView = row.getChildAt(0) as TextView
            val titleView = row.getChildAt(1) as TextView
            val badgeView = row.getChildAt(2) as TextView
            timeView.text = "${program.startLabel} - ${program.endLabel}"
            titleView.text = program.title
            badgeView.visibility = if (program.isNow) View.VISIBLE else View.INVISIBLE
            val active = position == selectedPosition
            row.background = TvUi.rounded(
                if (active) Color.parseColor("#FF1F3A45") else Color.TRANSPARENT,
                12,
                if (active) Color.parseColor("#FF00E5C7") else Color.TRANSPARENT,
                if (active) 2 else 0,
            )
            titleView.setTextColor(
                if (program.isNow) Color.parseColor("#FF00E5C7") else Color.parseColor("#FFF3F7FA"),
            )
            return row
        }

        private fun buildRow(): LinearLayout {
            val context = this@GuideActivity
            val time = TvUi.label(context, "", 14f, Color.parseColor("#FF9AACBB"), bold = true).apply {
                minWidth = 130.dp()
                gravity = Gravity.CENTER_VERTICAL
            }
            val title = TvUi.label(context, "", 17f, Color.parseColor("#FFF3F7FA"), maxLines = 2).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
            val badge = TvUi.badge(context, getString(R.string.now_badge), Color.parseColor("#FFE5484D"), Color.WHITE)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(18.dp(), 16.dp(), 18.dp(), 16.dp())
                isFocusable = true
                isFocusableInTouchMode = true
                layoutParams = AbsListView.LayoutParams(
                    AbsListView.LayoutParams.MATCH_PARENT,
                    AbsListView.LayoutParams.WRAP_CONTENT,
                )
                addView(time)
                addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(badge)
            }
            return row
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = com.tvrongo.tv.TvroApplication.from(this)
        val pageUrl = intent.getStringExtra(EXTRA_PAGE_URL).orEmpty()
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        val logo = intent.getStringExtra(EXTRA_LOGO).orEmpty()
        channel = Channel(
            id = pageUrl.trimEnd('/').substringAfterLast('/'),
            name = name,
            logoUrl = logo.takeIf { it.isNotBlank() },
            pageUrl = pageUrl,
            categoryId = "",
        )
        setContentView(buildUi(name, logo))
        loadDetail()
    }

    private fun Int.dp(): Int = TvUi.px(this@GuideActivity, this)

    private fun buildUi(name: String, logo: String): View {
        val context = this
        titleView = TvUi.label(context, name, 22f, Color.WHITE, bold = true)
        statusView = TvUi.label(context, getString(R.string.loading_programs), 14f, Color.parseColor("#FF9AACBB"))

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                ImageView(context).apply {
                    if (logo.isNotBlank()) app.images.load(logo, this)
                    layoutParams = LinearLayout.LayoutParams(56.dp(), 56.dp())
                },
            )
            addView(View(context), LinearLayout.LayoutParams(14.dp(), 1))
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(titleView)
                    addView(statusView)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
        }

        reminderChip = TvUi.chip(
            context,
            getString(R.string.reminder_off),
            Color.parseColor("#FF1C2734"),
            Color.parseColor("#FF00E5C7"),
            Color.parseColor("#FF00201C"),
            R.drawable.ic_bell,
        ).apply {
            id = ViewIds.guideReminderButton
            setOnClickListener { toggleReminderForSelection() }
        }

        listView = ListView(context).apply {
            divider = null
            dividerHeight = 0
            clipToPadding = false
            setPadding(0, 8.dp(), 0, 24.dp())
            setSelector(android.R.color.transparent)
            adapter = this@GuideActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                selectedPosition = position
                this@GuideActivity.adapter.notifyDataSetChanged()
                updateReminderChip()
            }
        }

        emptyView = TvUi.label(
            context,
            getString(R.string.no_schedule),
            15f,
            Color.parseColor("#FF9AACBB"),
            maxLines = 3,
        ).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FF070B10"))
            setPadding(48.dp(), 32.dp(), 48.dp(), 24.dp())
            addView(header)
            addView(View(context), LinearLayout.LayoutParams(1, 20.dp()))
            addView(reminderChip)
            addView(View(context), LinearLayout.LayoutParams(1, 16.dp()))
            addView(
                FrameLayout(context).apply {
                    addView(
                        emptyView,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            Gravity.CENTER,
                        ),
                    )
                    addView(
                        listView,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT,
                        ),
                    )
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
            )
        }
        return root
    }

    private fun loadDetail() {
        val current = channel ?: return
        listView.visibility = View.GONE
        Bg.compute(
            task = { app.repository.loadDetail(current) },
            onResult = { detail -> showDetail(detail) },
        )
    }

    private fun showDetail(detail: ChannelDetail) {
        programs = detail.programs
        adapter.notifyDataSetChanged()
        val currentIndex = programs.indexOfFirst { it.isNow }
        selectedPosition = if (currentIndex >= 0) currentIndex else 0
        listView.visibility = if (programs.isEmpty()) View.GONE else View.VISIBLE
        emptyView.visibility = if (programs.isEmpty()) View.VISIBLE else View.GONE
        statusView.text = if (programs.isEmpty()) {
            getString(R.string.no_schedule)
        } else {
            getString(R.string.programs_count, programs.size)
        }
        if (programs.isNotEmpty()) {
            listView.post {
                listView.setSelection(selectedPosition)
                listView.requestFocus()
            }
        }
        updateReminderChip()
    }

    private fun updateReminderChip() {
        val program = programs.getOrNull(selectedPosition)
        val existing = if (program != null) {
            app.reminderStore.find(channel?.key.orEmpty(), program.title)
        } else {
            null
        }
        reminderChip.text = getString(
            if (existing != null) R.string.reminder_on else R.string.reminder_off,
        )
    }

    private fun toggleReminderForSelection() {
        val current = channel ?: return
        val program = programs.getOrNull(selectedPosition)
        if (program == null) {
            Toast.makeText(this, R.string.no_schedule, Toast.LENGTH_SHORT).show()
            return
        }
        val existing = app.reminderStore.find(current.key, program.title)
        if (existing != null) {
            app.reminderManager.cancel(existing)
            Toast.makeText(this, R.string.reminder_cancelled, Toast.LENGTH_SHORT).show()
        } else {
            val startMillis = program.startMillis ?: System.currentTimeMillis()
            val reminder = Reminder(
                channelKey = current.key,
                channelName = current.name,
                programTitle = program.title,
                startMillis = startMillis,
            )
            val triggerAt = app.reminderManager.schedule(reminder)
            val minutes = ((triggerAt - System.currentTimeMillis()) / 60000L).toInt()
            Toast.makeText(
                this,
                getString(R.string.reminder_set, program.startLabel, minutes),
                Toast.LENGTH_LONG,
            ).show()
        }
        updateReminderChip()
    }

    override fun onResume() {
        super.onResume()
        updateReminderChip()
    }

    companion object {
        const val EXTRA_PAGE_URL = "page_url"
        const val EXTRA_NAME = "name"
        const val EXTRA_LOGO = "logo"
    }
}
