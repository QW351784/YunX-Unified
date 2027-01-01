// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 YunX-Unified contributors
// AI-4：Android 后台保活前台服务（下载进行中由 UI 启动，进程被杀后下载队列仍由任务库恢复为“已暂停”）。
package com.yunx.android.platform.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/** 轻量前台服务：只负责保证下载期间进程存活；实际调度在 [AndroidDownloadManagerHolder]。 */
class YunXDownloadKeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AndroidDownloadManagerHolder.init(applicationContext)
        startForegroundCompat()
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startForegroundCompat() {
        val channelId = "yunx_download_keepalive"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(channelId, "下载保活", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("云析下载")
            .setContentText("下载任务运行中")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        startForeground(NOTIFICATION_ID, builder.build())
    }

    companion object {
        const val ACTION_STOP = "com.yunx.android.download.STOP"
        private const val NOTIFICATION_ID = 4104

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, YunXDownloadKeepAliveService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                else context.startService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                val intent = Intent(context, YunXDownloadKeepAliveService::class.java).setAction(ACTION_STOP)
                context.startService(intent)
            }
        }
    }
}
