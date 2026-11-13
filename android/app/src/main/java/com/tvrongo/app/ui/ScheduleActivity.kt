package com.tvrongo.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.tvrongo.app.R
import com.tvrongo.app.data.AppDatabase
import com.tvrongo.app.data.ProgramItem
import com.tvrongo.app.data.TvroApiClient
import com.tvrongo.app.data.TvronParser
import com.tvrongo.app.databinding.ActivityScheduleBinding
import com.tvrongo.app.notify.NotificationHelper
import com.tvrongo.app.notify.ReminderManager
import kotlinx.coroutines.launch

/** Grila de programe a unui canal (extrasă din tvron.me) + remindere. */
class ScheduleActivity : AppCompatActivity() {

    private lateinit var binding: ActivityScheduleBinding
    private lateinit var channelKey: String
    private lateinit var channelName: String

    private val adapter = ScheduleAdapter(
        onBellClick = { item -> toggleReminder(item) }
    )

    private val notifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(this, R.string.notif_permission_denied, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityScheduleBinding.inflate(layoutInflater)
        setContentView(binding.root)

        channelKey = intent.getStringExtra(EXTRA_KEY).orEmpty()
        channelName = intent.getStringExtra(EXTRA_NAME).orEmpty()
        if (channelKey.isEmpty()) {
            finish()
            return
        }

        supportActionBar?.title = getString(R.string.schedule_title, channelName)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.recycler.layoutManager = LinearLayoutManager(this)
        binding.recycler.adapter = adapter
        binding.btnOpenWeb.setOnClickListener {
            startActivity(
                Intent(this, WebViewActivity::class.java)
                    .putExtra(WebViewActivity.EXTRA_URL, channelKey)
            )
        }

        if (Build.VERSION.SDK_INT >= 33 && !NotificationHelper.hasPermission(this)) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        load()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun load() {
        binding.progress.visibility = View.VISIBLE
        binding.empty.visibility = View.GONE
        lifecycleScope.launch {
            val html = TvroApiClient.fetchPage(channelKey)
            val items = html?.let { TvronParser.extractSchedule(it) }.orEmpty()
            binding.progress.visibility = View.GONE
            adapter.submit(items, channelKey, channelName)
            if (items.isEmpty()) {
                binding.empty.visibility = View.VISIBLE
                binding.emptyText.text = getString(R.string.schedule_empty)
            }
        }
    }

    private fun toggleReminder(item: ProgramItem) {
        val start = item.startEpochMs
        if (start == null) {
            Toast.makeText(this, R.string.schedule_no_time, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val scheduled = ReminderManager.isScheduled(this@ScheduleActivity, channelKey, item.title, start)
            if (scheduled) {
                val dao = AppDatabase.get(this@ScheduleActivity).reminderDao()
                val existing = dao.between(start - 60_000, start + 60_000)
                    .firstOrNull { it.channelKey == channelKey && it.programTitle == item.title }
                existing?.let { ReminderManager.cancel(this@ScheduleActivity, it.id) }
                Toast.makeText(this@ScheduleActivity, R.string.reminder_cancelled, Toast.LENGTH_SHORT).show()
            } else {
                ReminderManager.schedule(this@ScheduleActivity, channelKey, channelName, item.title, start)
                Toast.makeText(this@ScheduleActivity, R.string.reminder_set, Toast.LENGTH_SHORT).show()
            }
            adapter.notifyDataSetChanged()
        }
    }

    companion object {
        const val EXTRA_KEY = "channel_key"
        const val EXTRA_NAME = "channel_name"
    }
}
