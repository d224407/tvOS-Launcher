package com.techgenius.tvoslauncher

import android.app.Activity
import android.graphics.Color
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.VideoView
import com.techgenius.tvoslauncher.ui.I18n

/**
 * Full-screen trailer player for Now in Cinemas: plays a downloaded trailer file, or streams the
 * MP4 while the background download continues. OK / Play-Pause pauses and resumes, arrows show the
 * seek bar, Back closes; closes by itself at the end. Uses the platform VideoView (no libraries, no
 * external app).
 */
class TrailerActivity : Activity() {

    private var video: VideoView? = null
    private var controls: MediaController? = null
    private var spinner: ProgressBar? = null
    private var message: TextView? = null

    protected override fun attachBaseContext(base: android.content.Context?) {
        super.attachBaseContext(I18n.wrap(base))
    }

    protected override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        getWindow()!!.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val url = getIntent()!!.getStringExtra(EXTRA_URL)
        if (url == null || url.isEmpty()) {
            finish()
            return
        }

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        video = VideoView(this)
        root.addView(
            video,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER,
            ),
        )
        spinner = ProgressBar(this)
        root.addView(
            spinner,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
        message = TextView(this)
        message!!.setTextColor(Color.WHITE)
        message!!.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        message!!.setGravity(Gravity.CENTER)
        message!!.setVisibility(View.GONE)
        root.addView(
            message,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
        setContentView(root)

        controls = MediaController(this)
        controls!!.setAnchorView(video)
        video!!.setMediaController(controls)
        video!!.setOnPreparedListener({ mp ->
            spinner!!.setVisibility(View.GONE)
            video!!.start()
        })
        video!!.setOnCompletionListener({ mp -> finish() })
        video!!.setOnErrorListener({ mp: MediaPlayer?, what: Int, extra: Int ->
            spinner!!.setVisibility(View.GONE)
            message!!.setText(I18n.resourceString(this, R.string.cinema_trailer_error))
            message!!.setVisibility(View.VISIBLE)
            true
        })
        video!!.setVideoURI(Uri.parse(url))
        video!!.requestFocus()
    }

    public override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (video!!.isPlaying()) video!!.pause() else video!!.start()
                controls!!.show()
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN ->
                if (!controls!!.isShowing()) {
                    controls!!.show()
                    return true
                }
            else -> {}
        }
        return super.onKeyDown(keyCode, event)
    }

    protected override fun onPause() {
        super.onPause()
        if (video != null) video!!.pause()
    }

    protected override fun onDestroy() {
        if (video != null) video!!.stopPlayback()
        super.onDestroy()
    }

    companion object {

        val EXTRA_URL = "url"
        val EXTRA_TITLE = "title"
    }
}
