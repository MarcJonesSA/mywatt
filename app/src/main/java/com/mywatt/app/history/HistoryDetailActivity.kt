package com.mywatt.app.history

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.mywatt.app.R
import com.mywatt.app.ui.showAverages
import com.mywatt.app.engine.Trace
import com.mywatt.app.data.history.HistoryDatabase
import com.mywatt.app.data.history.SessionWithReps
import com.mywatt.app.databinding.ActivityHistoryDetailBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mywatt.app.data.SessionFiles
import com.mywatt.app.ui.ResultsTable
import com.mywatt.app.ui.ShareImage
import com.mywatt.app.ui.shareFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import com.mywatt.app.ui.padForSystemBars
import kotlinx.coroutines.launch

/**
 * One past session: when, at what FTP and recovery setting, its verdict and its results
 * table; under it, the all-time best power for each duration.
 */
class HistoryDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryDetailBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityHistoryDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        val id = intent.getLongExtra(EXTRA_ID, -1L)
        lifecycleScope.launch {
            val dao = HistoryDatabase.get(this@HistoryDetailActivity).dao()
            val loaded = runCatching { dao.sessionWithReps(id) to dao.allTimeBests() }.getOrNull()
            val entry = loaded?.first
            if (entry == null) {
                finish()
                return@launch
            }
            render(entry)
            val bests = loaded.second.associate { it.seconds to it.watts }
            binding.curveLabel.isVisible = bests.isNotEmpty()
            binding.powerCurve.isVisible = bests.isNotEmpty()
            binding.powerCurve.setBests(bests)
        }
    }

    private fun render(entry: SessionWithReps) {
        val session = entry.session
        binding.detailTitle.text = session.sessionName
        binding.detailMeta.text = buildList {
            add(HistoryActivity.formatDate(session.startedAtMs))
            session.ftpWatts?.let { add(getString(R.string.ftp_button, it)) }
            add(getString(R.string.results_recovery_setting, entry.recoverySetting.label))
            add(getString(if (session.completed) R.string.history_completed else R.string.history_ended_early))
        }.joinToString(" · ")
        binding.detailVerdict.text = session.verdict
        binding.averages.showAverages(session.averages?.lines(entry.repResults).orEmpty())
        ResultsTable.render(binding.resultsTable, entry.repResults)
        binding.shareButton.setOnClickListener { share(entry) }
    }

    /** Image for social, this session's ride CSV, or its Bluetooth log, through the share sheet. */
    private fun share(entry: SessionWithReps) {
        val session = entry.session
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.action_share)
            .setItems(arrayOf(getString(R.string.share_image), getString(R.string.share_csv), getString(R.string.share_log))) { _, which ->
                lifecycleScope.launch {
                    val (files, type) = withContext(Dispatchers.IO) {
                        val dir = File(filesDir, "ride_logs")
                        val names = dir.list()?.toList().orEmpty()
                        when (which) {
                            0 -> listOf(
                                ShareImage.write(
                                    this@HistoryDetailActivity, session.sessionName,
                                    HistoryActivity.formatDate(session.startedAtMs), session.verdict, session.completed,
                                    entry.repResults, session.averages,
                                    Trace.decode(session.powerTrace), Trace.decode(session.targetTrace),
                                ),
                            ) to "image/png"
                            1 -> SessionFiles.csvs(names, session.sessionId, session.startedAtMs, session.endedAtMs)
                                .map { File(dir, it) } to "text/csv"
                            else -> SessionFiles.logs(names, session.startedAtMs, session.endedAtMs)
                                .map { File(dir, it) } to "text/plain"
                        }
                    }
                    shareFiles(this@HistoryDetailActivity, files, type)
                }
            }
            .show()
    }

    companion object {
        const val EXTRA_ID = "session_record_id"
    }
}
