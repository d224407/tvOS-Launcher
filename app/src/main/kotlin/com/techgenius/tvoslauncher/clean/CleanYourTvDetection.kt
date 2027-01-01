package com.techgenius.tvoslauncher.clean

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.clean.CleanYourTv.HardwareMatchResult
import com.techgenius.tvoslauncher.clean.CleanYourTv.ModelEntry
import com.techgenius.tvoslauncher.clean.CleanYourTv.ModelMatch
import com.techgenius.tvoslauncher.clean.CleanYourTv.SpacedRowItem
import com.techgenius.tvoslauncher.ui.I18n
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap
import java.util.LinkedHashSet
import java.util.Locale
import java.util.regex.Pattern

internal fun CleanYourTv.packageMatchReason(c: Context?, matched: Int, total: Int, detail: String?): String? {
    val label = (detail).toString()
    return I18n.resourceString(c, R.string.cyt_package_match_reason, matched, total, label)
}

internal fun CleanYourTv.hasSelectedModelFileOnDisk(c: Context?): Boolean {
    val slug = getSelectedModelSlug(c)
    if (slug!!.isEmpty()) return false
    val f = resolveDebloatFileForModel(c, slug)
    return f != null && f.isFile()
}

internal fun CleanYourTv.parseDebloatTxtToModelEntry(slug: String?, debloatFile: File?): ModelEntry? {
    if (debloatFile == null || !debloatFile.isFile()) return null
    var title: String? = ""
    val metaSb = StringBuilder()
    val pkgs = ArrayList<String?>()
    try {
        BufferedReader(
                java.io.InputStreamReader(
                    java.io.FileInputStream(debloatFile),
                    StandardCharsets.UTF_8,
                )
            )
            .use({ br ->
                var raw: String?
                var commentLineIdx = 0
                while (br.readLine().also { raw = it } != null) {
                    val line = raw!!.trim({ it <= ' ' })
                    if (line.isEmpty()) continue
                    if (line.startsWith("#")) {
                        val after = line.substring(1).trim({ it <= ' ' })
                        if (!after.isEmpty()) {
                            commentLineIdx++
                            if (commentLineIdx == 1) {
                                title = after
                            } else if (
                                commentLineIdx <= 6 &&
                                    !after.startsWith("Apply:") &&
                                    !after.startsWith("Undo:")
                            ) {
                                if (metaSb.length > 0) metaSb.append(" ")
                                metaSb.append(after)
                            }
                        }
                        continue
                    }
                    val h = line.indexOf('#')
                    val pkg = (if (h >= 0) line.substring(0, h) else line).trim({ it <= ' ' })
                    if (looksLikePackageName(pkg) && !pkgs.contains(pkg)) {
                        pkgs.add(pkg)
                    }
                }
            })
    } catch (ignored: Throwable) {}

    if (title!!.isEmpty()) title = slug
    return ModelEntry(slug, title, metaSb.toString(), pkgs)
}

internal fun CleanYourTv.findModelBySlug(c: Context?, slug: String?): ModelEntry? {
    if (slug == null || slug.isEmpty()) return null
    val cached = cachedModels
    if (cached != null) {
        for (m in cached) {
            if (m!!.slug!!.equals(slug, ignoreCase = true)) return m
        }
    }
    val f = resolveDebloatFileForModel(c, slug)
    if (f != null && f.isFile()) {
        return parseDebloatTxtToModelEntry(slug, f)
    }
    for (m in loadIndex(c)) {
        if (m!!.slug!!.equals(slug, ignoreCase = true)) return m
    }
    return null
}

internal fun CleanYourTv.getSelectedModelSlug(c: Context?): String? {
    return prefs(c!!)!!.getString(KEY_MODEL_SLUG, "")
}

internal fun CleanYourTv.getSelectedModelSummary(c: Context?): String? {
    val slug = getSelectedModelSlug(c)
    if (!slug!!.isEmpty() && !hasSelectedModelFileOnDisk(c)) {
        return I18n.resourceString(
            c,
            R.string.message_selected_tv_files_missing_1_s_download_cleanyour,
            slug,
        )
    }
    if (!hasCleanYourTvFiles(c)) {
        return I18n.resourceString(c, R.string.text_download_cleanyourtv_first)
    }
    if (slug.isEmpty()) {
        return I18n.resourceString(c, R.string.text_tap_to_detect_select)
    }
    var savedTitle = prefs(c!!)!!.getString(KEY_MODEL_TITLE, slug)
    if (savedTitle == null || savedTitle.isEmpty()) savedTitle = slug
    return savedTitle + " (" + slug + ")"
}

/**
 * Maps a package name to its OEM/vendor family (e.g. "tcl", "philips", "sony", "xiaomi",
 * "hisense", "skyworth", "haier", "changhong", "vestel", "cvte", "zeasn", "sdmc", "realtek",
 * "amlogic", "mediatek").
 */
internal fun CleanYourTv.detectOemFamilyFromPackage(pkg: String?): String {
    if (pkg == null || pkg.isEmpty()) return ""
    val low = pkg.lowercase(Locale.US)
    if (
        (low.startsWith("com.tcl.") ||
            low.startsWith("cn.tcl.") ||
            low.startsWith("com.falcon.") ||
            low.startsWith("com.ffalcon.") ||
            low.startsWith("com.tcltv.") ||
            low.contains(".tcl."))
    ) {
        return "tcl"
    }
    if (
        (low.startsWith("org.droidtv.") ||
            low.startsWith("com.tpvision.") ||
            low.startsWith("com.philips.") ||
            low.contains(".droidtv.") ||
            low.contains(".tpvision."))
    ) {
        return "philips"
    }
    if (low.startsWith("com.sony.") || low.contains(".bravia.") || low.contains(".sonydtv.")) {
        return "sony"
    }
    if (
        (low.startsWith("com.xiaomi.") ||
            low.startsWith("com.mitv.") ||
            low.startsWith("com.miui.") ||
            low.startsWith("com.mi.tv.") ||
            low.startsWith("com.duokan."))
    ) {
        return "xiaomi"
    }
    if (
        low.startsWith("com.hisense.") ||
            low.startsWith("com.jamdeo.") ||
            low.contains(".hisense.")
    ) {
        return "hisense"
    }
    if (
        (low.startsWith("com.skyworth.") ||
            low.startsWith("com.coocaa.") ||
            low.startsWith("com.tianci.") ||
            low.startsWith("com.sdt."))
    ) {
        return "skyworth"
    }
    if (
        low.startsWith("com.haier.") ||
            low.startsWith("com.haierubic.") ||
            low.startsWith("com.homwee.")
    ) {
        return "haier"
    }
    if (
        low.startsWith("com.changhong.") ||
            low.startsWith("com.gdch.") ||
            low.startsWith("cn.changhong.")
    ) {
        return "changhong"
    }
    if (
        (low.startsWith("com.vestel.") ||
            low.startsWith("com. Cabot.") ||
            low.startsWith("com.beko.") ||
            low.startsWith("com.arcelik."))
    ) {
        return "vestel"
    }
    if (
        low.startsWith("com.cvte.") ||
            low.startsWith("cn.cvte.") ||
            low.startsWith("com.cultraview.")
    ) {
        return "cvte"
    }
    if (
        low.startsWith("com.zeasn.") ||
            low.startsWith("cn.zeasn.") ||
            low.startsWith("com.whaleos.")
    ) {
        return "zeasn"
    }
    if (
        low.startsWith("com.sdmc.") || low.startsWith("com.nes.") || low.startsWith("com.sei.")
    ) {
        return "sdmc"
    }
    if (
        (low.startsWith("com.apps.") ||
            low.startsWith("com.mk.tv.") ||
            low.startsWith("com.oceanwing.") ||
            low.startsWith("com.zhixin."))
    ) {
        return "scbc"
    }
    if (
        low.startsWith("com.amazon.tv.") ||
            low.startsWith("com.amazon.fireos") ||
            low.startsWith("com.amazon.device.")
    ) {
        return "amazon"
    }
    if (low.startsWith("com.realtek.") || low.startsWith("com.rtk.")) {
        return "realtek"
    }
    if (
        low.startsWith("com.droidlogic.") ||
            low.startsWith("com.amlogic.") ||
            low.startsWith("com.meson.")
    ) {
        return "amlogic"
    }
    if (
        low.startsWith("com.mediatek.") ||
            low.startsWith("com.mstar.") ||
            low.startsWith("com.mtk.")
    ) {
        return "mediatek"
    }
    return ""
}

internal fun CleanYourTv.detectOemFamiliesForModel(entry: ModelEntry): Set<String?> {
    val families = HashSet<String?>()
    val text = (entry.slug + " " + entry.title + " " + entry.headerMeta).lowercase(Locale.US)
    if (
        text.contains("tcl") ||
            text.contains("ffalcon") ||
            text.contains("thomson") ||
            text.contains("ifalcon")
    )
        families.add("tcl")
    if (
        text.contains("philips") ||
            text.contains("tpvision") ||
            text.contains("droidtv") ||
            text.contains("pus") ||
            text.contains("pml") ||
            text.contains("oled")
    ) {
        if (text.contains("philips") || text.contains("tpvision") || text.contains("droidtv"))
            families.add("philips")
    }
    if (text.contains("sony") || text.contains("bravia")) families.add("sony")
    if (
        text.contains("xiaomi") ||
            text.contains("mitv") ||
            text.contains("mi-tv") ||
            text.contains("mi-box") ||
            text.contains("redmi")
    )
        families.add("xiaomi")
    if (text.contains("hisense") || text.contains("toshiba") || text.contains("jamdeo"))
        families.add("hisense")
    if (
        text.contains("skyworth") ||
            text.contains("coocaa") ||
            text.contains("strong") ||
            text.contains("metz")
    )
        families.add("skyworth")
    if (text.contains("haier") || text.contains("homwee")) families.add("haier")
    if (text.contains("changhong") || text.contains("chiq")) families.add("changhong")
    if (
        text.contains("vestel") ||
            text.contains("beko") ||
            text.contains("grundig") ||
            text.contains("arcelik") ||
            text.contains("jvc") ||
            text.contains("hitachi") ||
            text.contains("telefunken")
    )
        families.add("vestel")
    if (text.contains("sharp") || text.contains("onn") || text.contains("walmart"))
        families.add("sdmc")
    for (pkg in entry.packages!!) {
        val f = detectOemFamilyFromPackage(pkg)
        if (!f.isEmpty()) families.add(f)
    }
    return families
}

/**
 * Searches the 341 CleanYourTV profiles for exact or similar TV model/brand/device/product
 * matches.
 */
internal fun CleanYourTv.findHardwareMatches(c: Context?): HardwareMatchResult {
    val model = if (Build.MODEL != null) Build.MODEL!!.trim({ it <= ' ' }) else ""
    val brand = if (Build.BRAND != null) Build.BRAND!!.trim({ it <= ' ' }) else ""
    val manufacturer =
        if (Build.MANUFACTURER != null) Build.MANUFACTURER!!.trim({ it <= ' ' }) else ""
    val device = if (Build.DEVICE != null) Build.DEVICE!!.trim({ it <= ' ' }) else ""
    val product = if (Build.PRODUCT != null) Build.PRODUCT!!.trim({ it <= ' ' }) else ""

    val modelLower = model.lowercase(Locale.US)
    val brandLower = brand.lowercase(Locale.US)
    val manufLower = manufacturer.lowercase(Locale.US)
    val deviceLower = device.lowercase(Locale.US)
    val productLower = product.lowercase(Locale.US)

    val modelSlugGuess =
        (brand + " " + model)
            .lowercase(Locale.US)
            .replace(("[^a-z0-9]+").toRegex(), "-")
            .replace(("^-|-$").toRegex(), "")
    val modelOnlySlugGuess =
        modelLower.replace(("[^a-z0-9]+").toRegex(), "-").replace(("^-|-$").toRegex(), "")

    val modelTokens = tokenize(model)
    val brandTokens = ArrayList<String?>()
    for (t in tokenize(brand + " " + manufacturer)) {
        if (!brandTokens.contains(t)) brandTokens.add(t)
    }

    val exactMatches = ArrayList<ModelMatch?>()
    val similarMatches = ArrayList<ModelMatch?>()

    for (entry in loadIndex(c)) {
        val slugLow = entry!!.slug!!.lowercase(Locale.US)
        val titleLow = entry.title!!.lowercase(Locale.US)
        val metaLow = entry.headerMeta!!.lowercase(Locale.US)

        var score = 0
        val reasons = ArrayList<String?>()

        // 1. Direct slug or title exact model match
        if (!modelSlugGuess.isEmpty() && slugLow == modelSlugGuess) {
            score += 120
            reasons.add(I18n.resourceString(c, R.string.text_exact_model_match))
        } else if (
            (!modelOnlySlugGuess.isEmpty() &&
                modelOnlySlugGuess.length >= 4 &&
                (slugLow == modelOnlySlugGuess || slugLow.endsWith("-" + modelOnlySlugGuess)))
        ) {
            score += 105
            reasons.add(I18n.resourceString(c, R.string.text_exact_model_code_match))
        }

        // 2. Check ro.product.model="...", product, device inside headerMeta
        if (!modelLower.isEmpty() && modelLower.length >= 3) {
            if (
                (metaLow.contains("ro.product.model=\"" + modelLower + "\"") ||
                    metaLow.contains("model=\"" + modelLower + "\"") ||
                    titleLow.contains("(" + modelLower + ")"))
            ) {
                score += 90
                reasons.add(I18n.resourceString(c, R.string.message_model_1_s, model))
            }
        }

        if (
            (!productLower.isEmpty() &&
                productLower.length >= 3 &&
                (metaLow.contains("product " + productLower) || metaLow.contains(productLower)))
        ) {
            score += 80
            reasons.add(I18n.resourceString(c, R.string.message_product_1_s, product))
        }

        if (
            (!deviceLower.isEmpty() &&
                deviceLower.length >= 3 &&
                ((metaLow.contains("device " + deviceLower) ||
                    metaLow.contains("device: " + deviceLower) ||
                    slugLow.contains("-" + deviceLower))))
        ) {
            score += 65
            reasons.add(I18n.resourceString(c, R.string.message_board_device_1_s, device))
        }

        // 3. Brand / Manufacturer match
        var brandMatched = false
        for (bt in brandTokens) {
            if (bt!!.length < 3) continue
            if (
                (slugLow.startsWith(bt + "-") ||
                    titleLow.startsWith(bt + " ") ||
                    metaLow.contains("brand " + bt) ||
                    metaLow.contains("manufacturer " + bt) ||
                    metaLow.contains(bt))
            ) {
                brandMatched = true
                break
            }
        }
        if (brandMatched) {
            score += 35
            reasons.add(
                I18n.resourceString(
                    c,
                    R.string.cyt_brand_oem,
                    if (brand.isEmpty()) manufacturer else brand,
                )
            )
        }

        // 4. Token overlap with model name
        var matchedTokens = 0
        for (mt in modelTokens) {
            if (
                mt!!.length >= 3 &&
                    (slugLow.contains(mt) || titleLow.contains(mt) || metaLow.contains(mt))
            ) {
                matchedTokens++
            }
        }
        if (matchedTokens > 0) {
            score += matchedTokens * 25
            if (reasons.isEmpty()) {
                reasons.add(I18n.resourceString(c, R.string.text_similar_model_name))
            }
        }

        if (score >= 100) {
            exactMatches.add(ModelMatch(entry, score, TextUtils.join(" • ", reasons)))
        } else if (score >= 35) {
            similarMatches.add(ModelMatch(entry, score, TextUtils.join(" • ", reasons)))
        }
    }

    Collections.sort<ModelMatch?>(
        exactMatches,
        { a, b -> Integer.compare(b!!.score, a!!.score) },
    )
    Collections.sort<ModelMatch?>(
        similarMatches,
        { a, b -> Integer.compare(b!!.score, a!!.score) },
    )

    val combined = ArrayList<ModelMatch?>()
    combined.addAll(exactMatches)
    for (m in similarMatches) {
        if (combined.size >= 25) break
        combined.add(m)
    }

    val desc =
        ((if (brand.isEmpty()) manufacturer else brand) +
            " " +
            model +
            (if (device.isEmpty()) ""
            else " (" + device + (if (product.isEmpty()) "" else " / " + product) + ")"))

    val singleExact =
        if ((exactMatches.size == 1 && similarMatches.isEmpty())) exactMatches.get(0) else null
    return HardwareMatchResult(singleExact, combined, desc.trim({ it <= ' ' }))
}

/**
 * Pulls the full package list from ADB (`pm list packages --user 0`, falling back to
 * PackageManager) and ranks all 341 CleanYourTV models primarily by OEM/vendor-specific package
 * overlap (e.g. TCL `com.tcl.*`/`com.falcon.*`, Philips `org.droidtv.*`/`com.tpvision.*`, Sony
 * `com.sony.*`, Xiaomi `com.mitv.*`/`com.xiaomi.*`, Hisense `com.hisense.*`/`com.jamdeo.*`,
 * Skyworth/Coocaa, Haier, Vestel/Beko, CVTE, Zeasn, SDMC, Realtek, Amlogic, MediaTek) plus
 * hardware/board/brand metadata.
 */
internal fun CleanYourTv.findPackageSimilarityMatches(c: Context?, installedPkgs: Set<String?>): List<ModelMatch?> {
    // 1. Identify all OEM/vendor-specific packages installed on this TV and detect the TV's OEM
    // families
    val tvOemFamilies = HashSet<String?>()
    val tvOemPackages = HashSet<String?>()
    for (pkg in installedPkgs) {
        if (!isGenericOrStreamingPackage(pkg)) {
            tvOemPackages.add(pkg)
            val fam = detectOemFamilyFromPackage(pkg)
            if (!fam.isEmpty()) tvOemFamilies.add(fam)
        }
    }
    val hwText =
        (((if (Build.BRAND != null) Build.BRAND else "") +
                " " +
                (if (Build.MANUFACTURER != null) Build.MANUFACTURER else "") +
                " " +
                (if (Build.MODEL != null) Build.MODEL else "") +
                " " +
                (if (Build.DEVICE != null) Build.DEVICE else "") +
                " " +
                (if (Build.PRODUCT != null) Build.PRODUCT else "")))
            .lowercase(Locale.US)
    if (hwText.contains("tcl") || hwText.contains("ffalcon") || hwText.contains("thomson"))
        tvOemFamilies.add("tcl")
    if (hwText.contains("philips") || hwText.contains("tpv") || hwText.contains("droidtv"))
        tvOemFamilies.add("philips")
    if (hwText.contains("sony") || hwText.contains("bravia")) tvOemFamilies.add("sony")
    if (
        hwText.contains("xiaomi") ||
            hwText.contains("mitv") ||
            hwText.contains("mibox") ||
            hwText.contains("redmi")
    )
        tvOemFamilies.add("xiaomi")
    if (hwText.contains("hisense") || hwText.contains("toshiba") || hwText.contains("jamdeo"))
        tvOemFamilies.add("hisense")
    if (
        hwText.contains("skyworth") ||
            hwText.contains("coocaa") ||
            hwText.contains("strong") ||
            hwText.contains("metz")
    )
        tvOemFamilies.add("skyworth")
    if (hwText.contains("haier") || hwText.contains("homwee")) tvOemFamilies.add("haier")
    if (hwText.contains("changhong") || hwText.contains("chiq")) tvOemFamilies.add("changhong")
    if (
        hwText.contains("vestel") ||
            hwText.contains("beko") ||
            hwText.contains("grundig") ||
            hwText.contains("arcelik")
    )
        tvOemFamilies.add("vestel")

    val deviceLow =
        if (Build.DEVICE != null) Build.DEVICE!!.trim({ it <= ' ' }).lowercase(Locale.US)
        else ""
    val productLow =
        if (Build.PRODUCT != null) Build.PRODUCT!!.trim({ it <= ' ' }).lowercase(Locale.US)
        else ""
    val modelLow =
        if (Build.MODEL != null) Build.MODEL!!.trim({ it <= ' ' }).lowercase(Locale.US)
        else ""

    val matches = ArrayList<ModelMatch?>()
    for (entry in loadIndex(c)) {
        if (entry!!.packages!!.isEmpty()) continue
        var totalMatched = 0
        var oemMatched = 0
        var modelOemCount = 0
        var foreignOemCount = 0
        val sampleOem = ArrayList<String?>()

        for (pkg in entry.packages!!) {
            val isGeneric = isGenericOrStreamingPackage(pkg)
            if (!isGeneric) {
                modelOemCount++
            }
            if (installedPkgs.contains(pkg)) {
                totalMatched++
                if (!isGeneric) {
                    oemMatched++
                    if (sampleOem.size < 3) {
                        sampleOem.add(shortPkgName(pkg!!))
                    }
                }
            } else if (!isGeneric) {
                foreignOemCount++
            }
        }
        if (totalMatched == 0) continue

        val modelFamilies = detectOemFamiliesForModel(entry)
        var familyMatched = false
        var matchedFamilyName: String? = ""
        for (f in tvOemFamilies) {
            if (modelFamilies.contains(f)) {
                familyMatched = true
                matchedFamilyName = f!!.uppercase(Locale.US)
                break
            }
        }

        // If this TV has known OEM families (e.g. TCL, Philips, Sony, Xiaomi) and this model
        // belongs to a
        // completely different OEM brand with zero OEM package overlap, skip or heavily
        // penalize it!
        val conflictingOem =
            !tvOemFamilies.isEmpty() &&
                !modelFamilies.isEmpty() &&
                !familyMatched &&
                oemMatched == 0
        if (conflictingOem) continue

        val oemCoveragePct = if (modelOemCount > 0) (oemMatched * 100) / modelOemCount else 0
        val totalCoveragePct = (totalMatched * 100) / Math.max(1, entry.packages.size)

        // Score heavily by true OEM package overlap and OEM family match, not generic
        // Google/Android count
        var score =
            (((oemMatched * 85) +
                (oemCoveragePct * 2) +
                (if (familyMatched) 140 else 0) +
                (totalCoveragePct / 2) +
                Math.min(totalMatched, 12) * 2) - (foreignOemCount * 12))

        val metaLow =
            (entry.slug + " " + entry.title + " " + entry.headerMeta).lowercase(Locale.US)
        if (!modelLow.isEmpty() && modelLow.length >= 3 && metaLow.contains(modelLow)) {
            score += 180
        }
        if (!deviceLow.isEmpty() && deviceLow.length >= 3 && metaLow.contains(deviceLow)) {
            score += 110
        }
        if (!productLow.isEmpty() && productLow.length >= 3 && metaLow.contains(productLow)) {
            score += 90
        }

        val oemDetail: String?
        if (oemMatched > 0) {
            oemDetail =
                I18n.resourceString(
                    c,
                    R.string.cyt_oem_package_match,
                    oemMatched,
                    modelOemCount,
                    TextUtils.join(", ", sampleOem),
                )
        } else if (familyMatched) {
            oemDetail =
                I18n.resourceString(c, R.string.message_oem_family_1_s, matchedFamilyName)
        } else {
            oemDetail =
                I18n.resourceString(c, R.string.text_generic_android_tv_google_tv_profile)
        }

        val reason = packageMatchReason(c, totalMatched, entry.packages.size, oemDetail)
        matches.add(ModelMatch(entry, score, reason))
    }
    Collections.sort<ModelMatch?>(matches, { a, b -> Integer.compare(b!!.score, a!!.score) })
    if (matches.size > 25) {
        return ArrayList<ModelMatch?>(matches.subList(0, 25))
    }
    return matches
}

internal fun CleanYourTv.showCandidateMatchesDialog(
    activity: Activity?,
    hw: HardwareMatchResult,
    onChanged: Runnable?,
    autoContinueToDebloat: Boolean,
) {
    val candidates = hw.candidates
    val currentSlug = getSelectedModelSlug(activity)

    val rows = ArrayList<SpacedRowItem?>()
    for (m in candidates!!) {
        val isCurrent = m!!.entry!!.slug!!.equals(currentSlug!!, ignoreCase = true)
        val sub = "[" + m.entry!!.slug + "]  •  " + m.reason
        rows.add(SpacedRowItem(m.entry.title, sub, isCurrent))
    }
    val idxScanApps = rows.size
    rows.add(
        SpacedRowItem(
            I18n.resourceString(activity, R.string.text_scan_installed_system_apps_via_adb),
            I18n.resourceString(
                activity,
                R.string.text_pull_full_app_list_from_adb_and_match_mo_17de20,
            ),
            false,
        )
    )
    val idxBrowseAll = rows.size
    rows.add(
        SpacedRowItem(
            I18n.resourceString(activity, R.string.text_browse_all_341_tv_models),
            I18n.resourceString(
                activity,
                R.string.text_view_or_filter_the_complete_list_of_supp,
            ),
            false,
        )
    )

    val title =
        I18n.resourceString(
            activity,
            R.string.message_choose_closest_tv_model_1_s,
            hw.deviceDescription,
        )

    val adapter = createSpacedAdapter(activity, rows)
    val dlg =
        dialog(activity, title)!!
            .setAdapter(
                adapter,
                { d, which ->
                    if (which == idxScanApps) {
                        runAdbPackageSimilarityScan(
                            activity,
                            hw.deviceDescription,
                            onChanged,
                            autoContinueToDebloat,
                        )
                    } else if (which == idxBrowseAll) {
                        showBrowseAllModelsDialog(
                            activity,
                            "",
                            onChanged,
                            autoContinueToDebloat,
                        )
                    } else if (which >= 0 && which < candidates.size) {
                        val picked = candidates.get(which)!!.entry
                        setSelectedModel(activity, picked)
                        if (onChanged != null) onChanged.run()
                        if (autoContinueToDebloat) {
                            startDebloatFlow(activity, onChanged)
                        }
                    }
                },
            )!!
            .setPositiveButton(
                I18n.resourceString(activity, R.string.text_search_def46e),
                { d, w -> promptFilterQuery(activity, "", onChanged, autoContinueToDebloat) },
            )!!
            .setNeutralButton(
                I18n.resourceString(activity, R.string.text_scan_apps_adb),
                { d, w ->
                    runAdbPackageSimilarityScan(
                        activity,
                        hw.deviceDescription,
                        onChanged,
                        autoContinueToDebloat,
                    )
                },
            )!!
            .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)!!
            .create()
    dlg!!.show()
    applyDialogListSpacing(activity, dlg)
}

internal fun CleanYourTv.runAdbPackageSimilarityScan(
    activity: Activity?,
    deviceDesc: String?,
    onChanged: Runnable?,
    autoContinueToDebloat: Boolean,
) {
    val progress =
        dialog(activity, I18n.resourceString(activity, R.string.text_scanning_tv_system_apps))!!
            .setMessage(
                I18n.resourceString(
                    activity,
                    R.string.text_pulling_full_package_list_from_adb_and_c,
                )
            )!!
            .setCancelable(false)!!
            .create()
    progress!!.show()

    Thread(
            {
                val installed = fetchInstalledPackages(activity, null, null)
                val pkgMatches = findPackageSimilarityMatches(activity, installed)
                activity!!.runOnUiThread({
                    if (activity.isFinishing()) return@runOnUiThread
                    try {
                        progress.dismiss()
                    } catch (ignored: Throwable) {}

                    showPackageSimilarityResultsDialog(
                        activity,
                        deviceDesc,
                        installed.size,
                        pkgMatches,
                        onChanged,
                        autoContinueToDebloat,
                    )
                })
            },
            "cleanyourtv-pkg-scan",
        )
        .start()
}

internal fun CleanYourTv.showPackageSimilarityResultsDialog(
    activity: Activity?,
    deviceDesc: String?,
    totalInstalled: Int,
    pkgMatches: List<ModelMatch?>,
    onChanged: Runnable?,
    autoContinueToDebloat: Boolean,
) {
    val currentSlug = getSelectedModelSlug(activity)
    val rows = ArrayList<SpacedRowItem?>()
    for (m in pkgMatches) {
        val isCurrent = m!!.entry!!.slug!!.equals(currentSlug!!, ignoreCase = true)
        val sub = "[" + m.entry!!.slug + "]  •  " + m.reason
        rows.add(SpacedRowItem(m.entry.title, sub, isCurrent))
    }
    val idxBrowseAll = rows.size
    rows.add(
        SpacedRowItem(
            I18n.resourceString(activity, R.string.text_browse_all_341_tv_models),
            I18n.resourceString(
                activity,
                R.string.text_view_or_filter_the_complete_list_of_supp,
            ),
            false,
        )
    )

    val title = I18n.resourceString(activity, R.string.cyt_similar_apps_scanned, totalInstalled)

    val adapter = createSpacedAdapter(activity, rows)
    val dlg =
        dialog(activity, title)!!
            .setAdapter(
                adapter,
                { d, which ->
                    if (which == idxBrowseAll) {
                        showBrowseAllModelsDialog(
                            activity,
                            "",
                            onChanged,
                            autoContinueToDebloat,
                        )
                    } else if (which >= 0 && which < pkgMatches.size) {
                        val picked = pkgMatches.get(which)!!.entry
                        setSelectedModel(activity, picked)
                        if (onChanged != null) onChanged.run()
                        if (autoContinueToDebloat) {
                            startDebloatFlow(activity, onChanged)
                        }
                    }
                },
            )!!
            .setPositiveButton(
                I18n.resourceString(activity, R.string.text_search_def46e),
                { d, w -> promptFilterQuery(activity, "", onChanged, autoContinueToDebloat) },
            )!!
            .setNeutralButton(
                I18n.resourceString(activity, R.string.text_all_341_models),
                { d, w ->
                    showBrowseAllModelsDialog(activity, "", onChanged, autoContinueToDebloat)
                },
            )!!
            .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)!!
            .create()
    dlg!!.show()
    applyDialogListSpacing(activity, dlg)
}
