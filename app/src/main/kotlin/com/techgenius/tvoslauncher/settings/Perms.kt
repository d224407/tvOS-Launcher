package com.techgenius.tvoslauncher.settings

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SetupActivity
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.grantAllPermissions
import com.techgenius.tvoslauncher.adb.hasWriteSecureSettings
import com.techgenius.tvoslauncher.adb.repairPermissionsViaSecureSettings
import com.techgenius.tvoslauncher.adb.setDefaultLauncherViaAdb
import com.techgenius.tvoslauncher.clean.CleanYourTv
import com.techgenius.tvoslauncher.clean.showDisableSystemLaunchersDialog
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.setup.list
import com.techgenius.tvoslauncher.setup.openDefaultHomeSubMenu
import com.techgenius.tvoslauncher.setup.show
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n

/**
 * Permissions, asked for on screen wherever the TV allows it; adb is only the last resort.
 * - Location (Wi-Fi name): the normal runtime prompt.
 * - Notification access (Continue Watching, Do Not Disturb): the system's notification-access
 *   screen (Android 11+ opens tvOS Launcher's own switch directly).
 */
object Perms {
    val REQ_LOCATION = 41

    // ---------------------------------------------------------------- default home screen

    val stockTvHomePackages: Array<String?> =
        arrayOf<String?>(
            "com.google.android.tvlauncher",
            "com.google.android.apps.tv.launcherx",
            "com.google.android.leanbacklauncher",
            "org.droidtv.ui.home",
            "org.droidtv.home",
            "com.tpvision.home",
            "com.tcl.cyberui",
            "com.tcl.tv.launcher",
            "com.tcl.launcher",
            "com.falcon.launcher",
            "com.ffalcon.launcher",
            "com.hisense.tv.launcher",
            "com.mi.tv.launcher",
            "com.mitv.tvhome",
            "com.sony.dtv.homemenu",
            "com.skyworth.tvos.launcher",
            "com.coocaa.tv.launcher",
            "com.haier.tv.launcher",
            "com.homwee.launcher",
            "com.zeasn.whaleos.launcher",
            "com.sdmc.launcher",
            "com.droidlogic.mboxlauncher",
            "com.amazon.tv.launcher",
            "com.amazon.firehomestarter",
        )

    @Volatile private var cachedHomePackages: Set<String?>? = null
    @Volatile private var cachedHomePackagesTimeMs = 0L

    fun listener(a: Activity?): ComponentName {
        return ComponentName(a!!, MediaWatchService::class.java)
    }

    fun hasLocation(a: Activity?): Boolean {
        try {
            return a != null &&
                a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
        } catch (t: Throwable) {
            return false
        }
    }

    fun accessibilityScreen(a: Activity?): Intent? {
        if (a == null) return null
        try {
            val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            val cn = i.resolveActivity(a.getPackageManager())
            if (cn == null || cn.getClassName() == null || cn.getClassName().contains("Stub")) {
                return null
            }
            return i
        } catch (t: Throwable) {
            return null
        }
    }

    /**
     * Checks whether Notification / MediaSession listener can be enabled on this TV. Even on
     * low-RAM Android TVs (where ro.config.low_ram=true), MediaSessionManager.getActiveSessions()
     * works when enabled_notification_listeners is set via WRITE_SECURE_SETTINGS or ADB.
     */
    fun listenerSupported(a: Activity?): Boolean {
        return a != null
    }

    fun hasListener(a: Activity?): Boolean {
        try {
            return MediaWatchService.granted(a)
        } catch (t: Throwable) {
            return false
        }
    }

    fun requestLocation(a: Activity?) {
        if (!hasLocation(a))
            a!!.requestPermissions(
                arrayOf<String?>(Manifest.permission.ACCESS_FINE_LOCATION),
                REQ_LOCATION,
            )
    }

    fun requestListener(a: Activity?) {
        if (hasListener(a)) {
            MediaWatchService.ensureSessionTracking(a)
            return
        }
        if (
            LocalAdb.hasWriteSecureSettings(a) &&
                LocalAdb.repairPermissionsViaSecureSettings(a) &&
                hasListener(a)
        ) {
            MediaWatchService.ensureSessionTracking(a)
            return
        }
        if (Build.VERSION.SDK_INT >= 30) {
            val detail =
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        listener(a).flattenToString(),
                    )
            if (tryStart(a, detail)) return
        }
        if (tryStart(a, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) return
        if (tryStart(a, Intent("android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS"))) return
        lastResort(
            a,
            I18n.resourceString(a, R.string.text_continue_watching_do_not_disturb),
            "adb shell cmd notification allow_listener com.techgenius.tvoslauncher/com.techgenius.tvoslauncher.MediaWatchService",
        )
    }

    /**
     * Starts a system screen if the TV really has it (many TVs map settings actions to empty
     * stubs).
     */
    private fun tryStart(a: Activity?, i: Intent?): Boolean {
        if (a == null || i == null) return false
        try {
            val cn = i.resolveActivity(a.getPackageManager())
            if (cn == null || cn.getClassName() == null || cn.getClassName().contains("Stub"))
                return false
            a.startActivity(i)
            return true
        } catch (e: Throwable) {
            return false
        }
    }

    fun isAnySystemLauncherPackage(c: android.content.Context?, pkg: String?): Boolean {
        if (c == null || pkg == null || pkg.isEmpty()) return false
        if (pkg == c.getPackageName() || pkg.contains("settings")) return false
        for (stock in stockTvHomePackages) {
            if (stock == pkg) return true
        }
        val now = android.os.SystemClock.uptimeMillis()
        var set = cachedHomePackages
        if (set == null || (now - cachedHomePackagesTimeMs) > 60_000L) {
            val fresh = java.util.HashSet<String?>()
            try {
                val pm = c.getPackageManager()
                val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                val list = pm!!.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                if (list != null) {
                    for (ri in list) {
                        if (
                            ri != null &&
                                ri.activityInfo != null &&
                                ri.activityInfo!!.packageName != null
                        ) {
                            val p = ri.activityInfo!!.packageName
                            if (p != c.getPackageName() && !p!!.contains("settings")) {
                                fresh.add(p)
                            }
                        }
                    }
                }
            } catch (ignored: Throwable) {}

            cachedHomePackages = fresh
            cachedHomePackagesTimeMs = now
            set = fresh
        }
        return set.contains(pkg)
    }

    /**
     * Returns true when Android has no active user Home (or resolves to FallbackHome /
     * ResolverActivity), such as on Xiaomi MIUI TV after disabling com.mitv.tvhome.
     */
    fun isFallbackHomeActive(c: android.content.Context?): Boolean {
        if (c == null) return false
        try {
            val pm = c.getPackageManager()
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val ri = pm!!.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            if (ri == null || ri.activityInfo == null) return true
            val pkg = ri.activityInfo!!.packageName
            val cls =
                if (ri.activityInfo!!.name != null)
                    ri.activityInfo!!.name!!.lowercase(java.util.Locale.US)
                else ""
            return ("android" == pkg ||
                cls.contains("fallbackhome") ||
                cls.contains("resolveractivity"))
        } catch (ignored: Throwable) {
            return false
        }
    }

    fun hasEnabledStockLauncher(c: android.content.Context?): Boolean {
        if (c == null) return false
        val pm = c.getPackageManager()
        for (pkg in stockTvHomePackages) {
            try {
                val ai = pm!!.getApplicationInfo(pkg!!, 0)
                if (ai != null && ai.enabled) {
                    val state = pm.getApplicationEnabledSetting(pkg)
                    if (
                        (state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
                            state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER)
                    ) {
                        return true
                    }
                }
            } catch (ignored: Throwable) {}
        }
        return false
    }

    private fun isOemLockedHomeTv(c: android.content.Context?): Boolean {
        val brand = (if (Build.BRAND != null) Build.BRAND else "").lowercase(java.util.Locale.US)
        val manuf =
            (if (Build.MANUFACTURER != null) Build.MANUFACTURER else "").lowercase(
                java.util.Locale.US
            )
        val model = (if (Build.MODEL != null) Build.MODEL else "").lowercase(java.util.Locale.US)
        if (
            (brand.contains("philips") ||
                manuf.contains("philips") ||
                brand.contains("tpvision") ||
                manuf.contains("tpvision") ||
                brand.contains("tpv") ||
                manuf.contains("tpv") ||
                brand.contains("tcl") ||
                manuf.contains("tcl") ||
                model.contains("tcl"))
        ) {
            return true
        }
        if (c != null) {
            val pm = c.getPackageManager()
            val oemPkgs =
                arrayOf<String?>(
                    "org.droidtv.ui.home",
                    "org.droidtv.home",
                    "org.droidtv.settings",
                    "com.tpvision.home",
                    "com.tcl.cyberui",
                    "com.tcl.tv.launcher",
                )
            for (p in oemPkgs) {
                try {
                    if (pm!!.getApplicationInfo(p!!, 0) != null) return true
                } catch (ignored: Throwable) {}
            }
        }
        return false
    }

    fun isDefaultHome(a: Activity?): Boolean {
        return isDefaultHome(a as android.content.Context?)
    }

    fun isDefaultHome(c: android.content.Context?): Boolean {
        if (c == null) return false
        try {
            // If Home Button Fix is enabled in Button Mapper and Accessibility is active, Home
            // opens tvOS Launcher.
            if (ButtonMapper.isHomeFixEnabled(c) && ButtonMapper.isServiceEnabled(c)) {
                return true
            }
            val pm = c.getPackageManager()
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val ri = pm!!.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            val resolvedToUs =
                (ri != null &&
                    ri.activityInfo != null &&
                    c.getPackageName() == ri.activityInfo!!.packageName)
            if (!resolvedToUs) {
                return false
            }
            // On Android 10+ (API 29+), also verify RoleManager.ROLE_HOME
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = c.getSystemService(android.app.role.RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME)) {
                    if (!rm.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) {
                        return false
                    }
                }
            }
            // On TCL and Philips Android 11/12 TVs, the firmware intercepts HOME and launches the
            // stock
            // Android TV / Google TV / OEM launcher as long as that stock launcher package remains
            // enabled.
            if (Build.VERSION.SDK_INT >= 30 && isOemLockedHomeTv(c) && hasEnabledStockLauncher(c)) {
                return false
            }
            return true
        } catch (t: Throwable) {
            return false
        }
    }

    /**
     * Become the home screen: offers reliable methods for all Android TVs including TCL & Philips
     * Android 11/12 TVs where standard RoleManager / Home Settings UI is stripped or ignored.
     */
    fun requestDefaultHome(a: Activity?) {
        if (a == null) return
        // If inside SettingsActivity or SetupActivity, open the native Default Home setup sub-menu
        if (a is SettingsActivity) {
            (a as SettingsActivity).openDefaultHomeSubMenu()
            return
        }
        if (a is SetupActivity) {
            (a as SetupActivity).openDefaultHomeSubMenu()
            return
        }

        val items =
            arrayOf<String?>(
                I18n.resourceString(a, R.string.text_set_default_via_local_adb_recommended),
                I18n.resourceString(a, R.string.text_disable_stock_tv_launchers_tcl_philips_g),
                I18n.resourceString(a, R.string.text_enable_home_button_fix_accessibility_rem),
                I18n.resourceString(a, R.string.text_open_android_default_home_settings),
            )

        GlassChoices(a, I18n.resourceString(a, R.string.text_set_default_home_launcher))
            .setItems(
                items,
                { d, which ->
                    when (which) {
                        0 ->
                            LocalAdb.setDefaultLauncherViaAdb(
                                a,
                                { ok, msg ->
                                    a.runOnUiThread({
                                        if (a.isFinishing()) return@runOnUiThread
                                        if (ok) {
                                            android.widget.Toast.makeText(
                                                    a,
                                                    I18n.resourceString(
                                                        a,
                                                        R.string
                                                            .text_default_home_launcher_set_via_adb,
                                                    ),
                                                    android.widget.Toast.LENGTH_SHORT,
                                                )!!
                                                .show()
                                            if (hasEnabledStockLauncher(a)) {
                                                CleanYourTv.showDisableSystemLaunchersDialog(
                                                    a,
                                                    null,
                                                )
                                            }
                                        } else {
                                            lastResort(
                                                a,
                                                I18n.resourceString(a, R.string.text_home_screen),
                                                ("adb shell cmd role add-role-holder --user 0 android.app.role.HOME com.techgenius.tvoslauncher\n" +
                                                    "adb shell cmd package set-home-activity com.techgenius.tvoslauncher/.MainActivity\n" +
                                                    "adb shell pm disable-user --user 0 com.google.android.tvlauncher"),
                                            )
                                        }
                                    })
                                },
                            )
                        1 -> CleanYourTv.showDisableSystemLaunchersDialog(a, null)
                        2 -> {
                            ButtonMapper.setHomeFixEnabled(a, true)
                            if (!ButtonMapper.isServiceEnabled(a)) {
                                if (
                                    LocalAdb.hasWriteSecureSettings(a) &&
                                        LocalAdb.repairPermissionsViaSecureSettings(a)
                                ) {
                                    android.widget.Toast.makeText(
                                            a,
                                            I18n.resourceString(
                                                a,
                                                R.string.text_home_button_fix_accessibility_enabled,
                                            ),
                                            android.widget.Toast.LENGTH_SHORT,
                                        )!!
                                        .show()
                                    return@setItems
                                }
                                val acc = accessibilityScreen(a)
                                if (acc != null && tryStart(a, acc)) {
                                    return@setItems
                                }
                                LocalAdb.grantAllPermissions(a, null)
                            }
                            android.widget.Toast.makeText(
                                    a,
                                    I18n.resourceString(
                                        a,
                                        R.string.text_home_button_fix_enabled_d7a9be,
                                    ),
                                    android.widget.Toast.LENGTH_SHORT,
                                )!!
                                .show()
                        }
                        3 -> openSystemHomeSettingsUi(a)
                    }
                },
            )
            .setNegativeButton(I18n.resourceString(a, R.string.text_cancel), null)
            .show()
    }

    fun openSystemHomeSettingsUi(a: Activity?) {
        if (a == null) return
        if (tryStart(a, Intent(Settings.ACTION_HOME_SETTINGS))) return
        if (
            Build.VERSION.SDK_INT >= 24 &&
                tryStart(a, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        )
            return
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val rm = a.getSystemService(android.app.role.RoleManager::class.java)
                if (
                    (rm != null &&
                        rm.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) &&
                        !rm.isRoleHeld(android.app.role.RoleManager.ROLE_HOME))
                ) {
                    val roleIntent =
                        rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME)
                    if (roleIntent != null) {
                        a.startActivityForResult(roleIntent, 42)
                        return
                    }
                }
            } catch (ignored: Throwable) {}
        }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        if (
            tryStart(
                a,
                Intent.createChooser(home, I18n.resourceString(a, R.string.text_select_home_app)),
            )
        )
            return
        tryStart(
            a,
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + a.getPackageName()!!),
            ),
        )
    }

    /**
     * Only when the TV has no screen for it: explain plainly, with the command for whoever installs
     * the TV.
     */
    private fun lastResort(a: Activity?, what: String?, cmd: String?) {
        AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(what)!!
            .setMessage(
                I18n.resourceString(a, R.string.text_this_tv_s_settings_have_no_switch_for_th) +
                    cmd!!
            )!!
            .setPositiveButton(I18n.resourceString(a, R.string.text_ok), null)!!
            .setNeutralButton(
                I18n.resourceString(a, R.string.text_app_info_3cd62b),
                { d, w ->
                    tryStart(
                        a,
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + a!!.getPackageName()!!),
                        ),
                    )
                },
            )!!
            .show()
    }
}
