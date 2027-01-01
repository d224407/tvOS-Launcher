package com.techgenius.tvoslauncher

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
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.hasWriteSecureSettings
import com.techgenius.tvoslauncher.adb.repairPermissionsViaSecureSettings
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.getHiddenNotificationPackages
import com.techgenius.tvoslauncher.media.Store
import com.techgenius.tvoslauncher.media.onSessions
import com.techgenius.tvoslauncher.profile.PinLock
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

/**
 * Builds the Continue Watching list. Android's own Watch Next list is reserved for system
 * launchers, so instead this listens to the media sessions apps publish while they play (title,
 * artwork, position) and remembers the latest per title. Requires notification-listener access: adb
 * shell cmd notification allow_listener
 * com.techgenius.tvoslauncher/com.techgenius.tvoslauncher.MediaWatchService
 */
class MediaWatchService : NotificationListenerService() {

    var msm: MediaSessionManager? = null
    val tracked: MutableMap<MediaSession.Token?, MediaController.Callback?> =
        HashMap<MediaSession.Token?, MediaController.Callback?>()
    val sessions: MediaSessionManager.OnActiveSessionsChangedListener? =
        MediaSessionManager.OnActiveSessionsChangedListener({ this.onSessions(it) })

    class NotifItem(
        val key: String?,
        val pkg: String?,
        val appName: String?,
        val title: String?,
        val text: String?,
        val postTime: Long,
        val clearable: Boolean,
        val ongoing: Boolean,
        val autoCancel: Boolean,
        val contentIntent: PendingIntent?,
    )

    fun interface NotificationsListener {
        fun onNotificationsChanged()
    }

    fun interface ActiveMediaListener {
        fun onActiveMediaChanged()
    }

    class ActiveMedia(
        val pkg: String?,
        val appName: String?,
        val title: String?,
        val subtitle: String?,
        val playing: Boolean,
        val artwork: Bitmap?,
        val controller: MediaController?,
        val token: MediaSession.Token?,
    )

    public override fun onListenerConnected() {
        instance = this
        trackedAppCtx = getApplicationContext()
        try {
            msm = getSystemService(MediaSessionManager::class.java)
            if (msm != null) {
                val me = ComponentName(this, MediaWatchService::class.java)
                msm!!.addOnActiveSessionsChangedListener(sessions!!, me)
                onSessions(msm!!.getActiveSessions(me))
            }
        } catch (e: Throwable) {
            android.util.Log.w("tvOSLauncher", "media sessions: " + e)
        }

        notifyNotificationsChanged()
        notifyActiveMediaChanged()
    }

    public override fun onListenerDisconnected() {
        instance = null
        try {
            if (msm != null) msm!!.removeOnActiveSessionsChangedListener(sessions!!)
        } catch (ignored: Throwable) {}

        tracked.clear()
        notifyNotificationsChanged()
        notifyActiveMediaChanged()
    }

    public override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) {
            pollActiveSessionsAsync(this)
            notifyNotificationsChanged()
            notifyActiveMediaChanged()
        }
    }

    public override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        notifyNotificationsChanged()
        notifyActiveMediaChanged()
    }

    companion object {

        /**
         * Live instance while the listener is connected (Control Center uses it for Do Not
         * Disturb).
         */
        var instance: MediaWatchService? = null

        internal var notifListener: NotificationsListener? = null
        internal var activeMediaListener: ActiveMediaListener? = null
        internal val NOTIF_CHANGED_DISPATCH = Runnable {
            val l = notifListener
            if (l != null) {
                l.onNotificationsChanged()
            }
        }
        internal val MEDIA_CHANGED_DISPATCH = Runnable {
            val l = activeMediaListener
            if (l != null) {
                l.onActiveMediaChanged()
            }
        }

        fun setNotificationsListener(l: NotificationsListener?) {
            notifListener = l
            if (l == null) {
                MAIN_HANDLER.removeCallbacks(NOTIF_CHANGED_DISPATCH)
            }
        }

        fun setActiveMediaListener(l: ActiveMediaListener?) {
            activeMediaListener = l
            if (l == null) {
                MAIN_HANDLER.removeCallbacks(MEDIA_CHANGED_DISPATCH)
            }
        }

        fun notifyNotificationsChanged() {
            if (notifListener == null) return
            MAIN_HANDLER.removeCallbacks(NOTIF_CHANGED_DISPATCH)
            MAIN_HANDLER.postDelayed(NOTIF_CHANGED_DISPATCH, 150L)
        }

        internal fun notifyActiveMediaChanged() {
            if (activeMediaListener == null) return
            MAIN_HANDLER.removeCallbacks(MEDIA_CHANGED_DISPATCH)
            MAIN_HANDLER.postDelayed(MEDIA_CHANGED_DISPATCH, 120L)
        }

        internal val MAIN_HANDLER = android.os.Handler(android.os.Looper.getMainLooper())
        internal var fallbackMsm: MediaSessionManager? = null
        internal val fallbackTracked = HashMap<MediaSession.Token?, MediaController.Callback?>()
        internal var fallbackListenerRegistered = false
        internal var periodicPollScheduled = false
        internal var lastPollMs = 0L
        internal var trackedAppCtx: Context? = null
        internal val fallbackSessionsListener =
            android.media.session.MediaSessionManager.OnActiveSessionsChangedListener { list ->
                if (trackedAppCtx != null) {
                    syncControllersStatic(trackedAppCtx, list)
                }
            }
        internal val PERIODIC_POLL_TICK =
            object : Runnable {
                public override fun run() {
                    MAIN_HANDLER.removeCallbacks(this)
                    if (trackedAppCtx == null) {
                        periodicPollScheduled = false
                        return
                    }
                    try {
                        if (!isListenerConnected) {
                            val pm =
                                trackedAppCtx!!.getSystemService(
                                    android.os.PowerManager::class.java
                                )
                            if (pm == null || pm.isInteractive()) {
                                pollActiveSessionsImmediate(trackedAppCtx)
                            }
                        }
                    } catch (ignored: Throwable) {}

                    MAIN_HANDLER.postDelayed(this, 30_000L)
                }
            }

        /**
         * Ensures active MediaSession tracking is running even on low-RAM Android TVs (where
         * NotificationManagerService refuses to bind NotificationListenerService in the background,
         * yet MediaSessionManager.getActiveSessions() works as long as
         * enabled_notification_listeners is set).
         */
        fun ensureSessionTracking(c: Context?) {
            if (c == null) return
            val appCtx = c.getApplicationContext()
            trackedAppCtx = appCtx
            MAIN_HANDLER.post({
                try {
                    if (!granted(appCtx) && LocalAdb.hasWriteSecureSettings(appCtx)) {
                        LocalAdb.repairPermissionsViaSecureSettings(appCtx)
                    }
                    if (!granted(appCtx)) return@post

                    if (instance == null && android.os.Build.VERSION.SDK_INT >= 24) {
                        try {
                            NotificationListenerService.requestRebind(
                                ComponentName(appCtx, MediaWatchService::class.java)
                            )
                        } catch (ignored: Throwable) {}
                    }

                    if (!periodicPollScheduled) {
                        periodicPollScheduled = true
                        MAIN_HANDLER.postDelayed(PERIODIC_POLL_TICK, 30_000L)
                    }

                    val me = ComponentName(appCtx, MediaWatchService::class.java)
                    if (instance != null && instance!!.msm != null) {
                        instance!!.onSessions(instance!!.msm!!.getActiveSessions(me))
                        return@post
                    }

                    if (fallbackMsm == null) {
                        fallbackMsm = appCtx!!.getSystemService(MediaSessionManager::class.java)
                    }
                    if (fallbackMsm != null) {
                        if (!fallbackListenerRegistered) {
                            try {
                                fallbackMsm!!.addOnActiveSessionsChangedListener(
                                    fallbackSessionsListener,
                                    me,
                                    MAIN_HANDLER,
                                )
                                fallbackListenerRegistered = true
                            } catch (ignored: Throwable) {}
                        }
                        val active = fallbackMsm!!.getActiveSessions(me)
                        syncControllersStatic(appCtx, active)
                    }
                } catch (ignored: Throwable) {}
            })
        }

        fun pollActiveSessionsAsync(c: Context?) {
            if (c == null) return
            val now = SystemClock.uptimeMillis()
            if (now - lastPollMs < 1500L) return
            lastPollMs = now
            ensureSessionTracking(c)
        }

        fun pollActiveSessionsImmediate(c: Context?) {
            if (c == null) return
            val now = SystemClock.uptimeMillis()
            if (now - lastPollMs < 250L) return
            lastPollMs = now
            ensureSessionTracking(c)
        }

        internal fun syncControllersStatic(appCtx: Context?, list: List<MediaController?>?) {
            if (appCtx == null || list == null) return
            for (mc in list) {
                if (mc == null || mc.getSessionToken() == null) continue
                if (!fallbackTracked.containsKey(mc.getSessionToken())) {
                    val cb =
                        object : MediaController.Callback() {
                            public override fun onMetadataChanged(m: MediaMetadata?) {
                                Store.record(
                                    appCtx,
                                    mc.getPackageName(),
                                    m,
                                    mc.getPlaybackState(),
                                    mc.getQueueTitle(),
                                )
                                notifyActiveMediaChanged()
                            }

                            public override fun onPlaybackStateChanged(s: PlaybackState?) {
                                Store.record(
                                    appCtx,
                                    mc.getPackageName(),
                                    mc.getMetadata(),
                                    s,
                                    mc.getQueueTitle(),
                                )
                                notifyActiveMediaChanged()
                            }

                            public override fun onSessionDestroyed() {
                                fallbackTracked.remove(mc.getSessionToken())
                                notifyActiveMediaChanged()
                            }
                        }
                    try {
                        mc.registerCallback(cb, MAIN_HANDLER)
                        fallbackTracked.put(mc.getSessionToken(), cb)
                    } catch (ignored: Throwable) {}
                }
                Store.record(
                    appCtx,
                    mc.getPackageName(),
                    mc.getMetadata(),
                    mc.getPlaybackState(),
                    mc.getQueueTitle(),
                )
            }
            notifyActiveMediaChanged()
        }

        fun granted(c: Context?): Boolean {
            if (instance != null) return true
            if (c == null) return false
            try {
                val flat =
                    android.provider.Settings.Secure.getString(
                        c.getContentResolver(),
                        "enabled_notification_listeners",
                    )
                if (flat != null && !flat.isEmpty()) {
                    val cn = ComponentName(c, MediaWatchService::class.java)
                    if (
                        flat.contains(cn.flattenToString()) ||
                            flat.contains(cn.flattenToShortString())
                    ) {
                        return true
                    }
                }
            } catch (ignored: Throwable) {}

            if (android.os.Build.VERSION.SDK_INT >= 27) {
                try {
                    val nm = c.getSystemService(android.app.NotificationManager::class.java)
                    return nm != null &&
                        nm.isNotificationListenerAccessGranted(
                            ComponentName(c, MediaWatchService::class.java)
                        )
                } catch (ignored: Throwable) {}
            }
            return false
        }

        val isListenerConnected: Boolean
            get() {
                return instance != null
            }

        internal fun extractCharSeq(extras: Bundle?, vararg keys: String?): String {
            if (extras == null) return ""
            for (k in keys) {
                try {
                    val cs = extras.getCharSequence(k)
                    if (cs != null) {
                        val trimmed = cs.toString().trim({ it <= ' ' })
                        if (!trimmed.isEmpty()) return trimmed
                    }
                } catch (ignored: Throwable) {}
            }
            return ""
        }

        fun getActiveNotificationsList(c: Context?): List<NotifItem?> {
            if (c == null) return emptyList<NotifItem?>()
            val svc = instance
            if (svc == null) {
                if (granted(c) && Build.VERSION.SDK_INT >= 24) {
                    try {
                        NotificationListenerService.requestRebind(
                            ComponentName(c.getApplicationContext(), MediaWatchService::class.java)
                        )
                    } catch (ignored: Throwable) {}
                }
                return emptyList<NotifItem?>()
            }
            val raw: Array<StatusBarNotification?>?
            try {
                raw = svc.getActiveNotifications()
            } catch (t: Throwable) {
                return emptyList<NotifItem?>()
            }

            if (raw == null || raw.size == 0) return emptyList<NotifItem?>()

            val selfPkg = c.getPackageName()
            val hiddenPkgs = ControlPanelOverlay.getHiddenNotificationPackages(c)
            val childGroupKeys = HashSet<String?>()
            for (sbn in raw) {
                if (sbn == null || sbn.getNotification() == null) continue
                if (selfPkg == sbn.getPackageName() || hiddenPkgs.contains(sbn.getPackageName()))
                    continue
                val n = sbn.getNotification()
                if (
                    (n!!.flags and Notification.FLAG_GROUP_SUMMARY) == 0 &&
                        sbn.getGroupKey() != null
                ) {
                    childGroupKeys.add(sbn.getGroupKey())
                }
            }

            val pm = c.getPackageManager()
            val appNameCache = HashMap<String?, String?>()
            val out = ArrayList<NotifItem?>()
            for (sbn in raw) {
                if (sbn == null || sbn.getNotification() == null) continue
                val pkg = sbn.getPackageName()
                if (pkg == null || selfPkg == pkg || hiddenPkgs.contains(pkg)) continue
                val n = sbn.getNotification()
                if (
                    ((n!!.flags and Notification.FLAG_GROUP_SUMMARY) != 0 &&
                        sbn.getGroupKey() != null &&
                        childGroupKeys.contains(sbn.getGroupKey()))
                ) {
                    continue
                }
                val extras = n.extras
                val title =
                    extractCharSeq(extras, Notification.EXTRA_TITLE_BIG, Notification.EXTRA_TITLE)
                val text =
                    extractCharSeq(
                        extras,
                        Notification.EXTRA_BIG_TEXT,
                        Notification.EXTRA_TEXT,
                        Notification.EXTRA_SUB_TEXT,
                    )
                if (title.isEmpty() && text.isEmpty()) continue

                var appName = appNameCache.get(pkg)
                if (appName == null) {
                    appName = pkg
                    try {
                        val ai = pm!!.getApplicationInfo(pkg, 0)
                        val lbl = pm.getApplicationLabel(ai)
                        if (lbl != null && lbl.length > 0) appName = lbl.toString()
                    } catch (ignored: Throwable) {}

                    appNameCache.put(pkg, appName)
                }
                val clearable = sbn.isClearable()
                val ongoing = sbn.isOngoing() || (n.flags and Notification.FLAG_NO_CLEAR) != 0
                val autoCancel = (n.flags and Notification.FLAG_AUTO_CANCEL) != 0
                out.add(
                    NotifItem(
                        sbn.getKey(),
                        pkg,
                        appName,
                        title,
                        text,
                        sbn.getPostTime(),
                        clearable,
                        ongoing,
                        autoCancel,
                        n.contentIntent,
                    )
                )
            }

            Collections.sort<NotifItem?>(
                out,
                { a, b -> java.lang.Long.compare(b!!.postTime, a!!.postTime) },
            )
            if (out.size > 30) {
                return ArrayList<NotifItem?>(out.subList(0, 30))
            }
            return out
        }

        fun getActiveNotificationSourceApps(c: Context?): Map<String?, String?>? {
            val sources = java.util.LinkedHashMap<String?, String?>()
            if (c == null || instance == null) return sources
            val raw: Array<StatusBarNotification?>?
            try {
                raw = instance!!.getActiveNotifications()
            } catch (t: Throwable) {
                return sources
            }

            if (raw == null) return sources
            val selfPkg = c.getPackageName()
            val pm = c.getPackageManager()
            for (sbn in raw) {
                if (sbn == null || sbn.getNotification() == null) continue
                val pkg = sbn.getPackageName()
                if (pkg == null || pkg.isEmpty() || selfPkg == pkg || sources.containsKey(pkg))
                    continue
                var label = pkg
                try {
                    val ai = pm!!.getApplicationInfo(pkg, 0)
                    val cs = pm.getApplicationLabel(ai)
                    if (cs != null && cs.length > 0) label = cs.toString()
                } catch (ignored: Throwable) {}

                sources.put(pkg, label)
            }
            return sources
        }

        fun dismissNotification(key: String?): Boolean {
            val svc = instance
            if (svc == null || key == null || key.isEmpty()) return false
            try {
                svc.cancelNotification(key)
                notifyNotificationsChanged()
                return true
            } catch (ignored: Throwable) {
                return false
            }
        }

        fun clearAllNotifications() {
            val svc = instance
            if (svc == null) return
            try {
                svc.cancelAllNotifications()
                notifyNotificationsChanged()
            } catch (ignored: Throwable) {}
        }

        fun openNotification(c: Context?, item: NotifItem?): Boolean {
            if (c == null || item == null) return false
            if (PinLock.isAppLocked(c, item.pkg)) {
                PinLock.guardAppLaunch(
                    c,
                    item.pkg,
                    item.appName,
                    { openNotificationInternal(c, item) },
                )
                return true
            }
            return openNotificationInternal(c, item)
        }

        internal fun openNotificationInternal(c: Context?, item: NotifItem): Boolean {
            if (item.contentIntent != null) {
                try {
                    if (Build.VERSION.SDK_INT >= 34) {
                        val opts =
                            ActivityOptions.makeBasic()!!
                                .setPendingIntentBackgroundActivityStartMode(
                                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                                )
                                .toBundle()
                        item.contentIntent.send(c, 0, null, null, null, null, opts)
                    } else {
                        item.contentIntent.send()
                    }
                    if (item.autoCancel && item.clearable) {
                        dismissNotification(item.key)
                    }
                    return true
                } catch (ignored: Throwable) {}
            }
            if (item.pkg != null && !item.pkg.isEmpty()) {
                try {
                    val pm = c!!.getPackageManager()
                    var launch = pm!!.getLeanbackLaunchIntentForPackage(item.pkg)
                    if (launch == null) launch = pm.getLaunchIntentForPackage(item.pkg)
                    if (launch != null) {
                        launch.addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                        )
                        c.startActivity(launch)
                        if (item.autoCancel && item.clearable) {
                            dismissNotification(item.key)
                        }
                        return true
                    }
                } catch (ignored: Throwable) {}
            }
            return false
        }

        internal fun scaleArtworkBitmap(src: Bitmap?): Bitmap? {
            if (src == null || src.isRecycled()) return null
            val w = src.getWidth()
            val h = src.getHeight()
            if (w <= 0 || h <= 0) return null
            if (w <= 128 && h <= 128) return src
            val ratio = Math.min(128f / w, 128f / h)
            val dw = Math.max(1, Math.round(w * ratio))
            val dh = Math.max(1, Math.round(h * ratio))
            try {
                return Bitmap.createScaledBitmap(src, dw, dh, true)
            } catch (ignored: Throwable) {
                return src
            }
        }

        internal fun extractNotifArtwork(c: Context?, n: Notification?): Bitmap? {
            if (c == null || n == null || Build.VERSION.SDK_INT < 23) return null
            try {
                val large = n.getLargeIcon()
                if (large == null) return null
                val d = large.loadDrawable(c)
                if (d == null) return null
                if (d is BitmapDrawable) {
                    val b = (d as BitmapDrawable).getBitmap()
                    if (b != null && !b.isRecycled()) return scaleArtworkBitmap(b)
                }
                val w = Math.min(128, Math.max(64, d.getIntrinsicWidth()))
                val h = Math.min(128, Math.max(64, d.getIntrinsicHeight()))
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val cv = Canvas(out)
                d.setBounds(0, 0, w, h)
                d.draw(cv)
                return out
            } catch (ignored: Throwable) {
                return null
            }
        }

        fun getActiveMedia(c: Context?): ActiveMedia? {
            if (c == null) return null
            val selfPkg = c.getPackageName()
            val controllers = ArrayList<MediaController?>()
            val seenTokens = HashSet<MediaSession.Token?>()

            try {
                val mgr =
                    if ((instance != null && instance!!.msm != null)) instance!!.msm
                    else
                        (if (fallbackMsm != null) fallbackMsm
                        else c.getSystemService(MediaSessionManager::class.java))
                if (mgr != null) {
                    val me = ComponentName(c, MediaWatchService::class.java)
                    val active = mgr.getActiveSessions(me)
                    if (active != null) {
                        for (mc in active) {
                            if (mc == null || mc.getSessionToken() == null) continue
                            if (seenTokens.add(mc.getSessionToken())) {
                                controllers.add(mc)
                            }
                        }
                    }
                }
            } catch (ignored: Throwable) {}

            val pkgNotifs = HashMap<String?, Notification?>()
            val svc = instance
            if (svc != null) {
                try {
                    val raw = svc.getActiveNotifications()
                    if (raw != null) {
                        for (sbn in raw) {
                            if (sbn == null || sbn.getNotification() == null) continue
                            val pkg = sbn.getPackageName()
                            if (pkg == null || selfPkg == pkg) continue
                            val n = sbn.getNotification()
                            if (
                                !pkgNotifs.containsKey(pkg) ||
                                    n!!.extras!!.containsKey(Notification.EXTRA_MEDIA_SESSION)
                            ) {
                                pkgNotifs.put(pkg, n)
                            }
                            try {
                                val tok =
                                    n!!
                                        .extras!!
                                        .getParcelable<MediaSession.Token?>(
                                            Notification.EXTRA_MEDIA_SESSION
                                        )
                                if (tok != null && seenTokens.add(tok)) {
                                    controllers.add(MediaController(c, tok))
                                }
                            } catch (ignored: Throwable) {}
                        }
                    }
                } catch (ignored: Throwable) {}
            }

            if (controllers.isEmpty()) return null

            var chosen: MediaController? = null
            var chosenPlaying = false
            for (mc in controllers) {
                val pkg = mc!!.getPackageName()
                if (pkg == null || selfPkg == pkg) continue
                val ps: PlaybackState?
                try {
                    ps = mc.getPlaybackState()
                } catch (ignored: Throwable) {
                    continue
                }

                if (ps == null) continue
                val st = ps.getState()
                if (
                    st == PlaybackState.STATE_STOPPED ||
                        st == PlaybackState.STATE_NONE ||
                        st == PlaybackState.STATE_ERROR
                ) {
                    continue
                }
                val isPlaying =
                    ((st == PlaybackState.STATE_PLAYING ||
                        st == PlaybackState.STATE_BUFFERING ||
                        st == PlaybackState.STATE_FAST_FORWARDING ||
                        st == PlaybackState.STATE_REWINDING ||
                        st == PlaybackState.STATE_SKIPPING_TO_NEXT ||
                        st == PlaybackState.STATE_SKIPPING_TO_PREVIOUS))
                if (!isPlaying && st != PlaybackState.STATE_PAUSED) continue

                if (chosen == null || (isPlaying && !chosenPlaying)) {
                    chosen = mc
                    chosenPlaying = isPlaying
                    if (chosenPlaying) break
                }
            }

            if (chosen == null) return null

            val pkg = chosen.getPackageName()
            var appName = pkg
            try {
                val pm = c.getPackageManager()
                val ai = pm!!.getApplicationInfo(pkg, 0)
                val lbl = pm.getApplicationLabel(ai)
                if (lbl != null && lbl.length > 0) appName = lbl.toString()
            } catch (ignored: Throwable) {}

            var meta: MediaMetadata? = null
            try {
                meta = chosen.getMetadata()
            } catch (ignored: Throwable) {}

            var title: String? = ""
            var subtitle: String? = ""
            var art: Bitmap? = null
            if (meta != null) {
                title =
                    Store.text(
                        meta,
                        MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
                        MediaMetadata.METADATA_KEY_TITLE,
                        MediaMetadata.METADATA_KEY_ALBUM,
                        MediaMetadata.METADATA_KEY_ARTIST,
                    )
                subtitle =
                    Store.text(
                        meta,
                        MediaMetadata.METADATA_KEY_ARTIST,
                        MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                        MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                        MediaMetadata.METADATA_KEY_WRITER,
                    )
                for (k in
                    arrayOf<String?>(
                        MediaMetadata.METADATA_KEY_ALBUM_ART,
                        MediaMetadata.METADATA_KEY_ART,
                        MediaMetadata.METADATA_KEY_DISPLAY_ICON,
                    )) {
                    try {
                        val b = meta.getBitmap(k)
                        if (b != null && !b.isRecycled()) {
                            art = scaleArtworkBitmap(b)
                            if (art != null) break
                        }
                    } catch (ignored: Throwable) {}
                }
            }

            if (title!!.isEmpty()) {
                val n = pkgNotifs.get(pkg)
                if (n != null && n.extras != null) {
                    title =
                        extractCharSeq(
                            n.extras,
                            Notification.EXTRA_TITLE_BIG,
                            Notification.EXTRA_TITLE,
                        )
                    if (subtitle!!.isEmpty()) {
                        subtitle =
                            extractCharSeq(
                                n.extras,
                                Notification.EXTRA_TEXT,
                                Notification.EXTRA_SUB_TEXT,
                            )
                    }
                }
            }
            if (art == null) {
                art = extractNotifArtwork(c, pkgNotifs.get(pkg))
            }

            if (title.isEmpty()) title = appName
            if (subtitle!!.isEmpty()) subtitle = appName

            return ActiveMedia(
                pkg,
                appName,
                title,
                subtitle,
                chosenPlaying,
                art,
                chosen,
                chosen.getSessionToken(),
            )
        }

        fun mediaPlayPause(c: Context?, am: ActiveMedia?) {
            if (am == null || am.controller == null) return
            try {
                val tc = am.controller.getTransportControls()
                if (tc != null) {
                    if (am.playing) tc.pause() else tc.play()
                    MAIN_HANDLER.postDelayed(MEDIA_CHANGED_DISPATCH, 180L)
                }
            } catch (ignored: Throwable) {}
        }

        fun mediaPrevious(c: Context?, am: ActiveMedia?) {
            if (am == null || am.controller == null) return
            try {
                val tc = am.controller.getTransportControls()
                if (tc != null) {
                    tc.skipToPrevious()
                    MAIN_HANDLER.postDelayed(MEDIA_CHANGED_DISPATCH, 220L)
                }
            } catch (ignored: Throwable) {}
        }

        fun mediaNext(c: Context?, am: ActiveMedia?) {
            if (am == null || am.controller == null) return
            try {
                val tc = am.controller.getTransportControls()
                if (tc != null) {
                    tc.skipToNext()
                    MAIN_HANDLER.postDelayed(MEDIA_CHANGED_DISPATCH, 220L)
                }
            } catch (ignored: Throwable) {}
        }

        fun openActiveMediaApp(c: Context?, am: ActiveMedia?): Boolean {
            if (c == null || am == null) return false
            if (PinLock.isAppLocked(c, am.pkg)) {
                PinLock.guardAppLaunch(c, am.pkg, am.appName, { openActiveMediaAppInternal(c, am) })
                return true
            }
            return openActiveMediaAppInternal(c, am)
        }

        internal fun openActiveMediaAppInternal(c: Context?, am: ActiveMedia): Boolean {
            if (am.controller != null) {
                try {
                    val pi = am.controller.getSessionActivity()
                    if (pi != null) {
                        if (Build.VERSION.SDK_INT >= 34) {
                            val opts =
                                ActivityOptions.makeBasic()!!
                                    .setPendingIntentBackgroundActivityStartMode(
                                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                                    )
                                    .toBundle()
                            pi.send(c, 0, null, null, null, null, opts)
                        } else {
                            pi.send()
                        }
                        return true
                    }
                } catch (ignored: Throwable) {}
            }
            if (am.pkg != null && !am.pkg.isEmpty()) {
                try {
                    val pm = c!!.getPackageManager()
                    var launch = pm!!.getLeanbackLaunchIntentForPackage(am.pkg)
                    if (launch == null) launch = pm.getLaunchIntentForPackage(am.pkg)
                    if (launch != null) {
                        launch.addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                        )
                        c.startActivity(launch)
                        return true
                    }
                } catch (ignored: Throwable) {}
            }
            return false
        }
    }
}
