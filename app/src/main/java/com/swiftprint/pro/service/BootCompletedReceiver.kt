package com.swiftprint.pro.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.swiftprint.pro.data.db.SwiftPrintDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Ensures any queued or interrupted background print jobs survive phone restarts
 * and resume cleanly without losing track of printed pages.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = SwiftPrintDatabase.getInstance(context.applicationContext)
                val nextQueued = db.printJobDao().getNextQueuedJob()
                val interrupted = db.printJobDao().getInterruptedOrPausedJobs()
                if (nextQueued != null || interrupted.isNotEmpty()) {
                    PrintQueueForegroundService.sendCommand(
                        context.applicationContext,
                        PrintQueueForegroundService.ACTION_START_QUEUE
                    )
                }
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }
}
