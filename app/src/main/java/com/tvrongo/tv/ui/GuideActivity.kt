package com.tvrongo.tv.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.tvrongo.tv.R
import com.tvrongo.tv.appGraph
import com.tvrongo.tv.data.Channel
import com.tvrongo.tv.data.ProgramItem
import com.tvrongo.tv.databinding.ActivityGuideBinding
import com.tvrongo.tv.db.ReminderEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Grila de program (ghid TV) pentru un canal.
 *
 * Sus: banda cu canale, pentru comutare rapidă cu stânga/dreapta.
 * Jos: programele zilei, cu clopoțel de amintire pe fiecare.
 */
class GuideActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGuideBinding
    private lateinit var guideAdapter: GuideAdapter
    private lateinit var stripAdapter: ChannelCardAdapter

    private val repository by lazy { appGraph.repository }
    private val reminderManager by lazy { appGraph.reminderManager }

    private var channel: Channel? = null
    private var channels: List<Channel> = emptyList()
    private var loadJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGuideBinding.inflate(layoutInflater)
        setContentView(binding.root)

        channel = PlayerActivity.readChannel(intent)
        if (channel == null) {
            finish()
            return
        }

        guideAdapter = GuideAdapter(
            onPlay = { openPlayer() },
            onReminderToggle = ::toggleReminder,
        )
        binding.programsRecycler.apply {
            layoutManager = LinearLayoutManager(this@GuideActivity)
            adapter = guideAdapter
            setHasFixedSize(false)
            itemAnimator = null
        }

        stripAdapter = ChannelCardAdapter(
            onClick = ::selectChannel,
            onFocus = { _, _ -> },
        )
        binding.channelStrip.apply {
            layoutManager = LinearLayoutManager(this@GuideActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = stripAdapter
            setHasFixedSize(true)
            itemAnimator = null
        }

        lifecycleScope.launch {
            channels = repository.loadCatalog().channels
            stripAdapter.submitList(channels)
            scrollStripTo(channel)
        }

        lifecycleScope.launch {
            reminderManager.reminders.collect { reminders ->
                guideAdapter.submitScheduled(reminders.map { it.id }.toSet())
            }
        }

        loadGuide(channel!!)
    }

    private fun selectChannel(selected: Channel) {
        if (selected.pageUrl == channel?.pageUrl) return
        channel = selected
        loadGuide(selected)
        scrollStripTo(selected)
    }

    private fun scrollStripTo(target: Channel?) {
        if (target == null) return
        val index = channels.indexOfFirst { it.pageUrl == target.pageUrl }
        if (index >= 0) {
            binding.channelStrip.post {
                binding.channelStrip.smoothScrollToPosition(index)
            }
        }
    }

    private fun loadGuide(target: Channel) {
        binding.guideChannelName.text = target.name
        binding.guideProgress.visibility = View.VISIBLE
        binding.guideEmpty.visibility = View.GONE
        guideAdapter.submitItems(target.key, emptyList())

        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val detail = repository.loadDetail(target)
            binding.guideProgress.visibility = View.GONE
            guideAdapter.submitItems(target.key, detail.programs)
            binding.guideEmpty.visibility =
                if (detail.programs.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun openPlayer() {
        val current = channel ?: return
        startActivity(PlayerActivity.intent(this, current))
    }

    private fun toggleReminder(program: ProgramItem) {
        val current = channel ?: return
        val startMillis = program.startMillis ?: return
        val reminder = ReminderEntity(
            id = ReminderEntity.idFor(current.key, startMillis),
            channelKey = current.key,
            channelName = current.name,
            channelPageUrl = current.pageUrl,
            logoUrl = current.logoUrl,
            programTitle = program.title,
            startTimeMillis = startMillis,
        )
        lifecycleScope.launch {
            val added = reminderManager.toggle(reminder)
            val message = if (added) {
                getString(R.string.reminder_set, program.startLabel)
            } else {
                getString(R.string.reminder_cancelled)
            }
            Toast.makeText(this@GuideActivity, message, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        fun intent(context: Context, channel: Channel): Intent =
            PlayerActivity.intent(context, channel)
                .setClass(context, GuideActivity::class.java)
    }
}
