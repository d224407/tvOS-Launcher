package com.techgenius.tvoslauncher.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool

/**
 * Apple tvOS navigation sounds (Navigate.wav, Click.wav, Back.wav) loaded from assets/sounds/ into
 * a low-latency SoundPool. Settings -> Home -> Navigation sounds.
 */
object Clicks {
    val VOLUME = 0.85f
    private var audio: AudioManager? = null
    private var pool: SoundPool? = null
    private var soundNavigate: Int = 0
    private var soundClick: Int = 0
    private var soundBack: Int = 0
    @Volatile private var soundsLoaded: Boolean = false

    fun enabled(c: Context?): Boolean {
        return c != null &&
            c.getSharedPreferences("sounds", Context.MODE_PRIVATE)!!.getBoolean("nav_sounds", false)
    }

    fun setEnabled(c: Context?, on: Boolean) {
        if (c == null) return
        c.getSharedPreferences("sounds", Context.MODE_PRIVATE)!!
            .edit()!!
            .putBoolean("nav_sounds", on)!!
            .apply()
        if (on) init(c)
    }

    @Synchronized
    fun init(c: Context?) {
        if (c == null) return
        val app = c.getApplicationContext()
        if (audio == null) {
            audio = app!!.getSystemService(AudioManager::class.java)
        }
        if (pool == null) {
            try {
                val attrs =
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)!!
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)!!
                        .build()
                pool = SoundPool.Builder().setMaxStreams(4)!!.setAudioAttributes(attrs)!!.build()
                pool!!.setOnLoadCompleteListener(
                    object : SoundPool.OnLoadCompleteListener {
                        public override fun onLoadComplete(
                            sp: SoundPool?,
                            sampleId: Int,
                            status: Int,
                        ) {
                            if (status == 0) {
                                soundsLoaded = true
                            }
                        }
                    }
                )
                soundNavigate = loadAssetSound(app, "sounds/Navigate.ogg")
                soundClick = loadAssetSound(app, "sounds/Click.ogg")
                soundBack = loadAssetSound(app, "sounds/Back.ogg")
            } catch (ignored: Throwable) {}
        }
    }

    private fun loadAssetSound(app: Context?, path: String?): Int {
        try {
            val afd = app!!.getAssets()!!.openFd(path!!)
            val id = pool!!.load(afd, 1)
            afd.close()
            return id
        } catch (t: Throwable) {
            return 0
        }
    }

    private fun playSample(c: Context?, sampleId: Int, fallbackEffect: Int) {
        if (!enabled(c)) return
        init(c)
        if (pool != null && sampleId != 0 && soundsLoaded) {
            pool!!.play(sampleId, VOLUME, VOLUME, 1, 0, 1.0f)
        } else if (audio != null) {
            audio!!.playSoundEffect(fallbackEffect, VOLUME)
        }
    }

    /** Focus moved: Apple TV Navigate.wav sound. */
    fun move(c: Context?, keyCode: Int) {
        playSample(c, soundNavigate, AudioManager.FX_FOCUS_NAVIGATION_RIGHT)
    }

    /** Something was chosen: Apple TV Click.wav sound. */
    fun select(c: Context?) {
        playSample(c, soundClick, AudioManager.FX_KEY_CLICK)
    }

    /** Back: Apple TV Back.wav sound. */
    fun back(c: Context?) {
        playSample(c, soundBack, AudioManager.FX_KEY_CLICK)
    }
}
