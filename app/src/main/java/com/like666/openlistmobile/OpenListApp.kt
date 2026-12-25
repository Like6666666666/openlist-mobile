package com.like666.openlistmobile

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.like666.openlistmobile.data.SessionStore

class OpenListApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        SessionStore.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(
            CHANNEL_TRANSFER,
            getString(R.string.transfer_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        ch.description = getString(R.string.transfer_channel_desc)
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    companion object {
        const val CHANNEL_TRANSFER = "transfers"
        lateinit var instance: OpenListApp
            private set
    }
}