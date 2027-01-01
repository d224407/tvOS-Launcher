package com.techgenius.tvoslauncher.ui

import android.content.Context
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.setClock24h
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Date
import java.util.HashSet
import java.util.Locale
import java.util.WeakHashMap

/**
 * Multi-language localization support for tvOS Launcher: English (en), Turkish (tr), Swedish (sv),
 * Hindi/Indian (hi), Spanish (es), French (fr), German (de), Italian (it), Russian (ru), Portuguese
 * (pt), Arabic (ar), Japanese (ja), Chinese (zh), Korean (ko), Hebrew (he) and Vietnamese (vi).
 */
object I18n {
    val LANG_EN = "en"
    val LANG_TR = "tr"
    val LANG_AZ = "az"
    val LANG_SV = "sv"
    val LANG_HI = "hi"
    val LANG_ES = "es"
    val LANG_FR = "fr"
    val LANG_DE = "de"
    val LANG_IT = "it"
    val LANG_RU = "ru"
    val LANG_UK = "uk"
    val LANG_PL = "pl"
    val LANG_PT = "pt"
    val LANG_PT_BR = "pt-BR"
    val LANG_AR = "ar"
    val LANG_JA = "ja"
    val LANG_ZH = "zh"
    val LANG_KO = "ko"
    val LANG_HE = "he"
    val LANG_VI = "vi"

    // Pinned at top: English & Turkish; remaining languages sorted alphabetically.
    private val LANGUAGE_CODES =
        arrayOf<String?>(
            LANG_EN,
            LANG_TR,
            LANG_AZ,
            LANG_DE,
            LANG_ES,
            LANG_FR,
            LANG_IT,
            LANG_PL,
            LANG_PT_BR,
            LANG_PT,
            LANG_SV,
            LANG_VI,
            LANG_RU,
            LANG_UK,
            LANG_HE,
            LANG_AR,
            LANG_HI,
            LANG_ZH,
            LANG_JA,
            LANG_KO,
        )

    private val SUPPORTED = HashSet<String?>(Arrays.asList<String?>(*LANGUAGE_CODES))

    private var cachedLang: String? = null
    private val RESOURCE_CACHE = WeakHashMap<Context?, LocalizedResources?>()

    fun detectSystemLang(c: Context?): String? {
        var loc: Locale? = null
        try {
            if (
                c != null &&
                    c.getResources() != null &&
                    c.getResources()!!.getConfiguration() != null
            ) {
                if (android.os.Build.VERSION.SDK_INT >= 24) {
                    val locales = c.getResources()!!.getConfiguration()!!.getLocales()
                    if (locales != null && !locales.isEmpty()) {
                        loc = locales.get(0)
                    }
                } else {
                    val confLoc = c.getResources()!!.getConfiguration()!!.locale
                    loc = confLoc
                }
            }
        } catch (ignored: Throwable) {}

        if (loc == null) {
            loc = Locale.getDefault()
        }
        val raw = if (loc != null) loc.getLanguage() else null
        if (raw == null || raw.isEmpty()) {
            return LANG_EN
        }
        var code: String? = raw.trim({ it <= ' ' }).lowercase(Locale.US)
        val sep = Math.max(code!!.indexOf('-'), code.indexOf('_'))
        if (sep > 0) {
            code = code.substring(0, sep)
        }
        // Older Android/Java versions report Hebrew with the legacy code "iw".
        if ("iw" == code) code = LANG_HE
        if (LANG_PT == code && loc != null && "BR".equals(loc.getCountry(), ignoreCase = true)) {
            return LANG_PT_BR
        }
        return if (SUPPORTED.contains(code)) code else LANG_EN
    }

    fun resetCache() {
        cachedLang = null
    }

    fun getLang(c: Context?): String? {
        if (cachedLang != null) return cachedLang
        val p = c!!.getSharedPreferences("settings", Context.MODE_PRIVATE)
        var saved = p!!.getString("lang", null)
        if (saved == null || !SUPPORTED.contains(saved)) {
            saved = detectSystemLang(c)
            p.edit()!!.putString("lang", saved)!!.apply()
            if (!p.contains("clock_24h")) {
                Scenes.setClock24h(c, isDefault24hForLang(saved))
            }
        }
        cachedLang = saved
        return cachedLang
    }

    fun isDefault24hForLang(lang: String?): Boolean {
        if (lang == null) return false
        when (lang) {
            LANG_EN,
            LANG_HI,
            LANG_AR -> return false
            else -> return true
        }
    }

    fun setLang(c: Context, lang: String?) {
        val valid = if ((lang != null && SUPPORTED.contains(lang))) lang else LANG_EN
        cachedLang = valid
        c.getSharedPreferences("settings", Context.MODE_PRIVATE)!!
            .edit()!!
            .putString("lang", valid)!!
            .apply()
        Scenes.setClock24h(c, isDefault24hForLang(valid))
    }

    fun isTr(c: Context?): Boolean {
        return LANG_TR == getLang(c)
    }

    fun locale(c: Context?): Locale {
        return localeForLanguage(getLang(c)!!)
    }

    private fun localeForLanguage(language: String): Locale {
        when (language) {
            LANG_TR -> return Locale.forLanguageTag("tr-TR")
            LANG_AZ -> return Locale.forLanguageTag("az-AZ")
            LANG_SV -> return Locale.forLanguageTag("sv-SE")
            LANG_HI -> return Locale.forLanguageTag("hi-IN")
            LANG_ES -> return Locale.forLanguageTag("es-ES")
            LANG_FR -> return Locale.forLanguageTag("fr-FR")
            LANG_DE -> return Locale.forLanguageTag("de-DE")
            LANG_IT -> return Locale.forLanguageTag("it-IT")
            LANG_RU -> return Locale.forLanguageTag("ru-RU")
            LANG_UK -> return Locale.forLanguageTag("uk-UA")
            LANG_PT -> return Locale.forLanguageTag("pt-PT")
            LANG_PT_BR -> return Locale.forLanguageTag("pt-BR")
            LANG_PL -> return Locale.forLanguageTag("pl-PL")
            LANG_AR -> return Locale.forLanguageTag("ar-SA")
            LANG_JA -> return Locale.forLanguageTag("ja-JP")
            LANG_ZH -> return Locale.forLanguageTag("zh-CN")
            LANG_KO -> return Locale.forLanguageTag("ko-KR")
            LANG_HE -> return Locale.forLanguageTag("he-IL")
            LANG_VI -> return Locale.forLanguageTag("vi-VN")
            else -> return Locale.US
        }
    }

    class LanguageOption(val code: String?, val title: String?, val description: String?)

    fun languageOptions(c: Context?): Array<LanguageOption?> {
        val options = arrayOfNulls<LanguageOption?>(LANGUAGE_CODES.size)
        val resources = languageResources(c!!)
        for (i in LANGUAGE_CODES.indices) {
            options[i] =
                LanguageOption(
                    LANGUAGE_CODES[i],
                    resources[i]!!.getString(R.string.language_option_title),
                    resources[i]!!.getString(R.string.language_option_description),
                )
        }
        return options
    }

    fun languageResources(c: Context): Array<android.content.res.Resources?> {
        val resources = arrayOfNulls<android.content.res.Resources?>(LANGUAGE_CODES.size)
        val config = android.content.res.Configuration(c.getResources()!!.getConfiguration())
        for (i in LANGUAGE_CODES.indices) {
            config.setLocale(localeForLanguage(LANGUAGE_CODES[i]!!))
            resources[i] = c.createConfigurationContext(config)!!.getResources()
        }
        return resources
    }

    private class LocalizedResources(
        val baseConfiguration: android.content.res.Configuration?,
        val language: String?,
        val resources: android.content.res.Resources?,
    )

    private fun localizedResources(c: Context?): android.content.res.Resources? {
        val language = getLang(c)
        val current = c!!.getResources()!!.getConfiguration()
        synchronized(RESOURCE_CACHE) {
            var cached = RESOURCE_CACHE.get(c)
            if (
                (cached == null ||
                    cached.language != language ||
                    !cached.baseConfiguration!!.equals(current))
            ) {
                val base = android.content.res.Configuration(current)
                val localized = android.content.res.Configuration(base)
                localized.setLocale(locale(c))
                cached =
                    LocalizedResources(
                        base,
                        language,
                        c.createConfigurationContext(localized)!!.getResources(),
                    )
                RESOURCE_CACHE.put(c, cached)
            }
            return cached.resources
        }
    }

    /** Loads an Android string using the language selected in the launcher. */
    fun resourceString(c: Context?, resourceId: Int): String {
        return localizedResources(c)!!.getString(resourceId)
    }

    fun resourceString(c: Context?, resourceId: Int, vararg args: Any?): String {
        val localized = resourceString(c, resourceId)
        if (args.isEmpty()) return localized
        return String.format(locale(c), localized, *args)
    }

    fun resourceQuantityString(
        c: Context?,
        resourceId: Int,
        quantity: Int,
        vararg args: Any?,
    ): String {
        val localized = localizedResources(c)!!.getQuantityString(resourceId, quantity)
        return String.format(locale(c), localized, *args)
    }

    /** Formats the date line above the scene clock according to the active language. */
    fun formatSceneDate(c: Context?, date: Date?): String {
        val lang = getLang(c)
        val loc = locale(c)
        when (lang) {
            LANG_VI ->
                return SimpleDateFormat("EEEE, 'ng\u00e0y' d 'th\u00e1ng' M 'n\u0103m' yyyy", loc)
                    .format(date!!)
            LANG_TR,
            LANG_AZ -> return SimpleDateFormat("d MMMM EEEE", loc).format(date!!)
            LANG_JA,
            LANG_ZH -> return SimpleDateFormat("M月d日 EEEE", loc).format(date!!)
            LANG_KO -> return SimpleDateFormat("M월 d일 EEEE", loc).format(date!!)
            LANG_HE -> return SimpleDateFormat("EEEE, d \u05d1MMMM", loc).format(date!!)
            LANG_DE -> return SimpleDateFormat("EEEE, d. MMMM", loc).format(date!!)
            LANG_PT_BR -> return SimpleDateFormat("EEEE, d 'de' MMMM", loc).format(date!!)
            LANG_SV,
            LANG_ES,
            LANG_FR,
            LANG_IT,
            LANG_PT,
            LANG_PL,
            LANG_RU,
            LANG_UK,
            LANG_HI,
            LANG_AR -> return SimpleDateFormat("EEEE d MMMM", loc).format(date!!)
            else -> return SimpleDateFormat("EEEE d MMMM", Locale.UK).format(date!!)
        }
    }

    /** True when the active language is written right to left and the UI should be mirrored. */
    fun isRtl(c: Context?): Boolean {
        val lang = getLang(c)
        return LANG_HE == lang || LANG_AR == lang
    }

    /**
     * Wraps an activity's base context so its layout direction follows the in-app language (not the
     * system locale). Dialogs created from the activity inherit it.
     */
    fun wrap(base: Context?): Context? {
        if (base == null) return null
        try {
            val conf = android.content.res.Configuration(base.getResources()!!.getConfiguration())
            conf.setLayoutDirection(if (isRtl(base)) locale(base) else Locale.US)
            return base.createConfigurationContext(conf)
        } catch (t: Throwable) {
            return base
        }
    }

    /** Applies the in-app reading direction to a view tree (used for overlays and windows). */
    fun applyDirection(c: Context?, root: android.view.View?) {
        if (root == null) return
        val rtl = isRtl(c)
        root.setLayoutDirection(
            if (rtl) android.view.View.LAYOUT_DIRECTION_RTL
            else android.view.View.LAYOUT_DIRECTION_LTR
        )
        root.setTextDirection(
            if (rtl) android.view.View.TEXT_DIRECTION_ANY_RTL
            else android.view.View.TEXT_DIRECTION_FIRST_STRONG
        )
        if (rtl) {
            // Rows are built and rebuilt in code: keep start-aligned text on the right edge after
            // every layout,
            // so Latin-only lines (app names, percentages) line up with the Hebrew ones.
            val r = root
            root.getViewTreeObserver()!!.addOnGlobalLayoutListener({ alignToStart(r) })
        }
    }

    private fun alignToStart(v: android.view.View?) {
        if (v is android.widget.TextView) {
            val t = v as android.widget.TextView?
            val h = t!!.getGravity() and android.view.Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK
            if (
                (t.getTextAlignment() == android.view.View.TEXT_ALIGNMENT_GRAVITY &&
                    (h == android.view.Gravity.START || h == android.view.Gravity.LEFT))
            ) {
                // Gravity (not textAlignment) so TextView rebuilds its cached layout right away.
                t.setGravity(
                    (t.getGravity() and
                        android.view.Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK.inv()) or
                        android.view.Gravity.RIGHT
                )
            }
        } else if (v is android.view.ViewGroup) {
            val g = v as android.view.ViewGroup?
            for (i in 0 until g!!.getChildCount()) alignToStart(g.getChildAt(i))
        }
    }

    /**
     * Keeps a view tree left-to-right (Home screen layout) while Hebrew text still reads right to
     * left.
     */
    fun keepLtr(c: Context?, root: android.view.View?) {
        if (root == null) return
        root.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LTR)
        root.setTextDirection(
            if (isRtl(c)) android.view.View.TEXT_DIRECTION_ANY_RTL
            else android.view.View.TEXT_DIRECTION_FIRST_STRONG
        )
    }

    /**
     * Translates default profile names ("Person 1", "Default", "Kids") while preserving custom
     * names.
     */
    fun profileName(c: Context?, name: String?): String {
        if (name == null) return ""
        val lang = getLang(c)
        if (LANG_VI == lang) {
            if (name == "Default" || name == "Varsayılan")
                return resourceString(c, R.string.profile_name_default)
            if (name == "Kids" || name == "Çocuklar")
                return resourceString(c, R.string.profile_name_kids)
            if (name.matches(("(?:Person|Profile|Kişi|Profil) [1-3]").toRegex()))
                return resourceString(
                    c,
                    R.string.profile_name_person,
                    name.substring(name.lastIndexOf(' ') + 1),
                )
            return name
        }
        if (LANG_HE == lang) {
            if (name == "Default" || name == "Varsay\u0131lan")
                return resourceString(c, R.string.profile_name_default)
            if (name.startsWith("Person "))
                return resourceString(
                    c,
                    R.string.profile_name_person,
                    name.substring("Person ".length),
                )
            if (name.startsWith("Ki\u015fi "))
                return resourceString(
                    c,
                    R.string.profile_name_person,
                    name.substring("Ki\u015fi ".length),
                )
            if (name.startsWith("Profile "))
                return resourceString(
                    c,
                    R.string.profile_name_profile,
                    name.substring("Profile ".length),
                )
            if (name.startsWith("Profil "))
                return resourceString(
                    c,
                    R.string.profile_name_profile,
                    name.substring("Profil ".length),
                )
            if (name == "Kids" || name == "\u00c7ocuklar")
                return resourceString(c, R.string.profile_name_kids)
            return name
        }
        if (LANG_TR == lang) {
            if (name == "Default") return resourceString(c, R.string.profile_name_default)
            if (name.startsWith("Person "))
                return resourceString(
                    c,
                    R.string.profile_name_person,
                    name.substring("Person ".length),
                )
            if (name.startsWith("Profile "))
                return resourceString(
                    c,
                    R.string.profile_name_profile,
                    name.substring("Profile ".length),
                )
            if (name == "Kids") return resourceString(c, R.string.profile_name_kids)
        } else if (LANG_AZ == lang) {
            if (name == "Default" || name == "Varsayılan")
                return resourceString(c, R.string.profile_name_default)
            if (name.startsWith("Person "))
                return resourceString(
                    c,
                    R.string.profile_name_person,
                    name.substring("Person ".length),
                )
            if (name == "Kids") return resourceString(c, R.string.profile_name_kids)
        } else if (LANG_RU == lang || LANG_UK == lang) {
            if (name == "Default" || name == "Varsayılan")
                return resourceString(c, R.string.profile_name_default)
            if (name == "Kids" || name == "Çocuklar")
                return resourceString(c, R.string.profile_name_kids)
            if (name.startsWith("Person "))
                return resourceString(
                    c,
                    R.string.profile_name_person,
                    name.substring("Person ".length),
                )
            if (name.startsWith("Kişi "))
                return resourceString(
                    c,
                    R.string.profile_name_person,
                    name.substring("Kişi ".length),
                )
            if (name.startsWith("Profile "))
                return resourceString(
                    c,
                    R.string.profile_name_profile,
                    name.substring("Profile ".length),
                )
            if (name.startsWith("Profil "))
                return resourceString(
                    c,
                    R.string.profile_name_profile,
                    name.substring("Profil ".length),
                )
        } else {
            if (name == "Varsayılan") return resourceString(c, R.string.profile_name_default)
            if (name.startsWith("Kişi "))
                return resourceString(
                    c,
                    R.string.profile_name_person,
                    name.substring("Kişi ".length),
                )
            if (name.startsWith("Profil "))
                return resourceString(
                    c,
                    R.string.profile_name_profile,
                    name.substring("Profil ".length),
                )
        }
        return name
    }
}
