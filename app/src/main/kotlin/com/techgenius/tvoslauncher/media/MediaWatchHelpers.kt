package com.techgenius.tvoslauncher.media

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.MediaWatchService.Companion.MAIN_HANDLER
import com.techgenius.tvoslauncher.MediaWatchService.Companion.notifyActiveMediaChanged
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.HashSet
import org.json.JSONArray
import org.json.JSONObject

internal fun MediaWatchService.onSessions(list: List<MediaController?>?) {
    if (list == null) return
    for (mc in list) {
        if (mc == null || mc.getSessionToken() == null) continue
        if (!tracked.containsKey(mc.getSessionToken())) {
            val cb =
                object : MediaController.Callback() {
                    public override fun onMetadataChanged(m: MediaMetadata?) {
                        Store.record(
                            this@onSessions,
                            mc.getPackageName(),
                            m,
                            mc.getPlaybackState(),
                            mc.getQueueTitle(),
                        )
                        notifyActiveMediaChanged()
                    }

                    public override fun onPlaybackStateChanged(s: PlaybackState?) {
                        Store.record(
                            this@onSessions,
                            mc.getPackageName(),
                            mc.getMetadata(),
                            s,
                            mc.getQueueTitle(),
                        )
                        notifyActiveMediaChanged()
                    }

                    public override fun onSessionDestroyed() {
                        tracked.remove(mc.getSessionToken())
                        notifyActiveMediaChanged()
                    }
                }
            try {
                mc.registerCallback(cb, MAIN_HANDLER)
                tracked.put(mc.getSessionToken(), cb)
            } catch (ignored: Throwable) {}
        }
        Store.record(
            this,
            mc.getPackageName(),
            mc.getMetadata(),
            mc.getPlaybackState(),
            mc.getQueueTitle(),
        )
    }
    notifyActiveMediaChanged()
}
