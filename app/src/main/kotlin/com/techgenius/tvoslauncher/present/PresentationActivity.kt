package com.techgenius.tvoslauncher.present

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.home.match
import com.techgenius.tvoslauncher.home.reload
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.present.Model.Slide
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.HashMap
import java.util.Locale
import org.json.JSONObject

/**
 * Full-screen presentation player (port of PlaybackEngine.kt + MainActivity.kt from
 * pb-marketer-tv). Plays the Default playlist in a loop: images for their duration, videos to the
 * end, webpages with the original auto-scroll behaviour. Remote: \u25c0 \u25b6 previous/next, OK
 * pause/play, \u25b2 \u25bc Info connection card, Back twice to exit.
 */
class PresentationActivity : Activity(), AdminServer.Gateway {

    val handler = Handler(Looper.getMainLooper())
    var root: FrameLayout? = null
    var videoView: TextureView? = null
    var mediaPlayer: MediaPlayer? = null
    var videoSurface: Surface? = null
    var imageView: ImageView? = null
    var webView: WebView? = null
    var messageCard: LinearLayout? = null
    var emptyView: View? = null
    var messageTitle: TextView? = null
    var messageBody: TextView? = null
    var connectionCard: View? = null
    var stateBadge: TextView? = null
    var legacyCss: Boolean = false

    val statusLock = Any()
    var status: Model.Status? = Model.Status()
    var playlist: Model.Playlist? = null
    var slides: MutableList<Model.Slide?> = ArrayList<Model.Slide?>()
    var index = 0
    var playing = true
    var activeWebpageSlideId: String? = null
    var scrollStartedFor: String? = null
    var nextPauseY: Double = 0.toDouble()
    var lastScrollY: Double = 0.toDouble()
    var stalledTicks: Int = 0
    var backPressedAt: Long = 0
    var videoW: Int = 0
    var videoH: Int = 0
    var videoFit = Model.CONTAIN

    val nextRunnable: Runnable = Runnable({ this.next() })
    val hidePanel: Runnable = Runnable { fade(connectionCard, false) }
    val scrollStart: Runnable = Runnable { startAutoScroll(true) }
    val scrollStep: Runnable = Runnable({ this.stepAutoScroll() })
    val hideBadge: Runnable = Runnable { fade(stateBadge, false) }

    val isAutoScrollSlide: Boolean
        get() {
            val s = current()
            return s != null &&
                Model.WEBPAGE == s.type &&
                s.webpageAutoScroll &&
                s.id == activeWebpageSlideId
        }

    // ------------------------------------------------------------------ lifecycle

    protected override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Presenter.ensureRunning(this)
        if (Presenter.keepAwake(this))
            getWindow()!!.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        getWindow()!!
            .getDecorView()
            .setSystemUiVisibility(
                (View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
            )
        legacyCss = webViewMajor() < CSS_LAYERS_CHROME
        buildViews()
        setContentView(root)
        Presenter.attach(this)
        reload()
        if (Presenter.showInfoOnStart(this) && !slides.isEmpty())
            showConnection(CONNECTION_PANEL_HIDE_MS)
    }

    protected override fun onDestroy() {
        Presenter.detach(this)
        handler.removeCallbacksAndMessages(null)
        releaseVideo()
        if (webView != null) webView!!.destroy()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ views

    @SuppressLint("SetJavaScriptEnabled")
    fun buildViews() {
        root = FrameLayout(this)
        root!!.setBackgroundColor(Color.BLACK)
        root!!.setKeepScreenOn(Presenter.keepAwake(this))

        videoView = TextureView(this)
        videoView!!.setVisibility(View.GONE)
        videoView!!.setSurfaceTextureListener(
            object : TextureView.SurfaceTextureListener {
                public override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    videoSurface = Surface(st)
                    if (mediaPlayer != null) mediaPlayer!!.setSurface(videoSurface)
                }

                public override fun onSurfaceTextureSizeChanged(
                    st: SurfaceTexture,
                    w: Int,
                    h: Int,
                ) {
                    applyVideoFit()
                }

                public override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    if (videoSurface != null) videoSurface!!.release()
                    videoSurface = null
                    return true
                }

                public override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        )

        imageView = ImageView(this)
        imageView!!.setBackgroundColor(Color.BLACK)
        imageView!!.setVisibility(View.GONE)

        webView = WebView(this)
        webView!!.setBackgroundColor(Color.BLACK)
        webView!!.setWebViewClient(
            object : WebViewClient() {
                public override fun shouldInterceptRequest(
                    v: WebView?,
                    r: WebResourceRequest?,
                ): WebResourceResponse? {
                    if (legacyCss && isCss(r!!)) return rewrittenCss(r)
                    return null
                }

                public override fun onPageFinished(v: WebView?, url: String?) {
                    applyViewport(v!!, current())
                }

                public override fun onReceivedError(
                    v: WebView?,
                    r: WebResourceRequest?,
                    e: WebResourceError?,
                ) {
                    if (r!!.isForMainFrame())
                        showError(
                            String.format(
                                I18n.resourceString(
                                    this@PresentationActivity,
                                    R.string.text_webpage_failed_to_load_1_s,
                                ),
                                e!!.getDescription()!!,
                            ),
                            current(),
                        )
                }
            }
        )
        webView!!.setWebChromeClient(WebChromeClient())
        val s = webView!!.getSettings()
        s.setJavaScriptEnabled(true)
        s.setDomStorageEnabled(true)
        s.setMediaPlaybackRequiresUserGesture(false)
        s.setCacheMode(WebSettings.LOAD_DEFAULT)
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW)
        s.setUseWideViewPort(true)
        s.setLoadWithOverviewMode(true)
        s.setTextZoom(100)
        s.setBuiltInZoomControls(false)
        s.setDisplayZoomControls(false)
        s.setSupportZoom(false)
        s.setUserAgentString(DESKTOP_UA)
        webView!!.setInitialScale(100)
        webView!!.setVisibility(View.GONE)

        root!!.addView(videoView, match())
        root!!.addView(imageView, match())
        root!!.addView(webView, match())

        // Message card (empty playlist / errors): centred glass panel.
        messageCard = LinearLayout(this)
        messageCard!!.setOrientation(LinearLayout.VERTICAL)
        messageCard!!.setGravity(Gravity.CENTER_HORIZONTAL)
        messageCard!!.setPadding(u(28f), u(22f), u(28f), u(24f))
        messageCard!!.setBackground(glass(u(22f), -0x33e3e3de))
        messageTitle = label(20f, "semibold", 1f)
        messageTitle!!.setGravity(Gravity.CENTER)
        messageBody = label(13f, "regular", 0.7f)
        messageBody!!.setGravity(Gravity.CENTER)
        messageBody!!.setLineSpacing(0f, 1.2f)
        val mb = LinearLayout.LayoutParams(u(420f), ViewGroup.LayoutParams.WRAP_CONTENT)
        mb.topMargin = u(8f)
        messageCard!!.addView(messageTitle)
        messageCard!!.addView(messageBody, mb)
        messageCard!!.setVisibility(View.GONE)
        root!!.addView(
            messageCard,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )

        connectionCard = buildConnectionCard()
        connectionCard!!.setVisibility(View.GONE)
        val cp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.BOTTOM,
            )
        cp.setMarginStart(u(32f))
        cp.bottomMargin = u(32f)
        root!!.addView(connectionCard, cp)

        emptyView = buildEmptyView()
        emptyView!!.setVisibility(View.GONE)
        root!!.addView(emptyView, match())

        stateBadge = label(14f, "semibold", 1f)
        stateBadge!!.setPadding(u(18f), u(9f), u(18f), u(9f))
        stateBadge!!.setBackground(glass(u(20f), -0x4ce3e3de))
        stateBadge!!.setVisibility(View.GONE)
        val sp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END,
            )
        sp.topMargin = u(28f)
        sp.setMarginEnd(u(32f))
        root!!.addView(stateBadge, sp)
    }

    /**
     * Empty playlist: one centred screen instead of two overlapping cards \u2014 the Presentation
     * icon, a title and a line of help, then the QR / address / pairing code card.
     */
    fun buildEmptyView(): View? {
        val v = FrameLayout(this)
        val bg =
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(-0xe5e5d2, -0xf4f4ee, -0x1000000),
            )
        v.setBackground(bg)
        val col = LinearLayout(this)
        col.setOrientation(LinearLayout.VERTICAL)
        col.setGravity(Gravity.CENTER_HORIZONTAL)
        val icon = ImageView(this)
        icon.setImageBitmap(PresentIcon.banner(u(150f) * 2, u(90f) * 2))
        icon.setScaleType(ImageView.ScaleType.FIT_XY)
        icon.setClipToOutline(true)
        val shape = GradientDrawable()
        shape.setCornerRadius(u(12f).toFloat())
        icon.setBackground(shape)
        col.addView(icon, LinearLayout.LayoutParams(u(150f), u(90f)))
        val t = label(26f, "semibold", 1f)
        t!!.setText(
            I18n.resourceString(this@PresentationActivity, R.string.text_nothing_to_present_yet)
        )
        t.setGravity(Gravity.CENTER)
        val tl =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        tl.topMargin = u(20f)
        col.addView(t, tl)
        val b = label(14f, "regular", 0.7f)
        b!!.setText(
            I18n.resourceString(
                this@PresentationActivity,
                R.string.text_add_images_videos_or_webpages_from_a_pho,
            )
        )
        b.setGravity(Gravity.CENTER)
        val bl = LinearLayout.LayoutParams(u(460f), ViewGroup.LayoutParams.WRAP_CONTENT)
        bl.topMargin = u(6f)
        col.addView(b, bl)
        val cl =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        cl.topMargin = u(26f)
        col.addView(buildConnectionCard(), cl)
        v.addView(
            col,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
        return v
    }

    /** tvOS-style card: QR, "Send to this TV", address and PIN. */
    fun buildConnectionCard(): View? {
        val card = LinearLayout(this)
        card.setOrientation(LinearLayout.HORIZONTAL)
        card.setGravity(Gravity.CENTER_VERTICAL)
        card.setPaddingRelative(u(16f), u(16f), u(22f), u(16f))
        card.setBackground(glass(u(22f), -0x26e3e3de))
        val url = Presenter.address()

        val qr = ImageView(this)
        qr.setImageBitmap(Qr.bitmap(url, u(112f)))
        qr.setPadding(u(8f), u(8f), u(8f), u(8f))
        val white = GradientDrawable()
        white.setColor(Color.WHITE)
        white.setCornerRadius(u(12f).toFloat())
        qr.setBackground(white)
        card.addView(qr, LinearLayout.LayoutParams(u(128f), u(128f)))

        val text = LinearLayout(this)
        text.setOrientation(LinearLayout.VERTICAL)
        text.setPaddingRelative(u(18f), 0, 0, 0)
        val t = label(17f, "semibold", 1f)
        t!!.setText(
            I18n.resourceString(this@PresentationActivity, R.string.text_send_to_this_tv_f2720f)
        )
        val sub = label(11.5f, "regular", 0.65f)
        sub!!.setText(
            I18n.resourceString(
                this@PresentationActivity,
                R.string.text_scan_the_code_or_open_this_address_on_a,
            )
        )
        sub.setMaxWidth(u(300f))
        val addr = label(15f, "medium", 1f)
        addr!!.setText(url!!.replace("http://", ""))
        addr.setTextDirection(View.TEXT_DIRECTION_LTR) // IP:port must not reorder in RTL
        val pinL = label(11f, "medium", 0.55f)
        pinL!!.setText(
            I18n.resourceString(this@PresentationActivity, R.string.text_pairing_code_216a41)
        )
        pinL.setLetterSpacing(0.08f)
        val pin = label(24f, "semibold", 1f)
        val p = Presenter.pin(this)
        pin!!.setText(p!!.substring(0, 3) + " " + p.substring(3))
        pin.setTextDirection(View.TEXT_DIRECTION_LTR)
        pin.setLetterSpacing(0.12f)
        text.addView(t)
        val lp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp.topMargin = u(3f)
        text.addView(sub, lp)
        val lp2 =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp2.topMargin = u(10f)
        text.addView(addr, lp2)
        val lp3 =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp3.topMargin = u(10f)
        text.addView(pinL, lp3)
        text.addView(pin)
        card.addView(text)
        return card
    }

    // ------------------------------------------------------------------ remote

    public override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e)
        when (e.getKeyCode()) {
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                previous()
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                next()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (e.getRepeatCount() == 0) control(if (playing) "pause" else "play")
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_INFO,
            KeyEvent.KEYCODE_MENU -> {
                showConnection(CONNECTION_PANEL_HIDE_MS)
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                val now = System.currentTimeMillis()
                if (now - backPressedAt < 2500) {
                    finish()
                } else {
                    backPressedAt = now
                    badge(
                        I18n.resourceString(
                            this@PresentationActivity,
                            R.string.text_press_back_again_to_exit,
                        )
                    )
                }
                return true
            }
            else -> return super.dispatchKeyEvent(e)
        }
    }

    // ------------------------------------------------------------------ Gateway (web \u2192 TV)

    public override fun reload() {
        handler.post(Runnable({ this.loadPlaylist() }))
    }

    public override fun control(command: String?): Boolean {
        handler.post({ doControl(command!!) })
        return true
    }

    public override fun status(): Model.Status {
        synchronized(statusLock) {
            return status!!.copy()
        }
    }

    // ------------------------------------------------------------------ playback (PlaybackEngine)

    fun loadPlaylist() {
        handler.removeCallbacks(nextRunnable)
        stopAutoScroll()
        stopVideo()
        playlist = Presenter.repo(this)!!.playlist()
        slides = ArrayList<Slide?>()
        for (s in Model.sortedByOrder(playlist!!.slides)) if (s!!.enabled) slides.add(s)
        index = 0
        playing = true
        if (slides.isEmpty()) {
            showNoSlides()
        } else {
            showSlide(0)
            hideConnection()
        }
    }

    fun doControl(command: String) {
        when (command.lowercase(Locale.US)) {
            "play" ->
                if (!playing) {
                    playing = true
                    if (mediaPlayer != null) mediaPlayer!!.start()
                    if (isAutoScrollSlide) startAutoScroll(false)
                    else if (current() != null && Model.VIDEO != current()!!.type) schedule()
                    setState("playing")
                    badge(
                        "\u25b6  " +
                            I18n.resourceString(this@PresentationActivity, R.string.text_playing)
                    )
                }
            "pause" -> {
                playing = false
                handler.removeCallbacks(nextRunnable)
                handler.removeCallbacks(scrollStart)
                handler.removeCallbacks(scrollStep)
                if (mediaPlayer != null && mediaPlayer!!.isPlaying()) mediaPlayer!!.pause()
                setState("paused")
                badge(
                    "\u275a\u275a  " +
                        I18n.resourceString(this@PresentationActivity, R.string.text_paused)
                )
            }
            "next" -> next()
            "previous" -> previous()
            "restart" -> {
                index = 0
                if (slides.isEmpty()) showNoSlides() else showSlide(0)
            }
            "showconnectioninfo",
            "connectinfo",
            "connection" -> showConnection(CONNECTION_PANEL_HIDE_MS)
            else -> {}
        }
    }

    fun showSlide(i: Int) {
        if (slides.isEmpty()) {
            showNoSlides()
            return
        }
        index = Math.floorMod(i, slides.size)
        val s = slides.get(index)
        handler.removeCallbacks(nextRunnable)
        stopAutoScroll()
        hideSurfaces()
        messageCard!!.setVisibility(View.GONE)
        emptyView!!.setVisibility(View.GONE)
        when (s!!.type) {
            Model.IMAGE -> showImage(s)
            Model.VIDEO -> showVideo(s)
            else -> showWebpage(s)
        }
    }

    fun showImage(s: Model.Slide?) {
        activeWebpageSlideId = null
        val m = resolveMedia(s!!)
        if (m == null) return
        imageView!!.setScaleType(
            if (Model.COVER == s.fitMode) ImageView.ScaleType.CENTER_CROP
            else if (Model.FILL == s.fitMode) ImageView.ScaleType.FIT_XY
            else ImageView.ScaleType.FIT_CENTER
        )
        val bm = decodeForScreen(Presenter.repo(this)!!.file(m).getAbsolutePath())
        if (bm != null) imageView!!.setImageBitmap(bm)
        else imageView!!.setImageURI(Uri.fromFile(Presenter.repo(this)!!.file(m)))
        reveal(imageView!!)
        statusFor(s, m, if (playing) "playing" else "paused")
        schedule()
    }

    fun showVideo(s: Model.Slide?) {
        activeWebpageSlideId = null
        val m = resolveMedia(s!!)
        if (m == null) return
        stopVideo()
        videoFit = s.fitMode!!
        videoH = 0
        videoW = videoH
        val mp = MediaPlayer()
        mediaPlayer = mp
        val slideId = s.id
        try {
            mp.setDataSource(Presenter.repo(this)!!.file(m).getAbsolutePath())
            if (videoSurface != null) mp.setSurface(videoSurface)
            mp.setLooping(false)
            val vol = if (s.muted) 0f else 1f
            mp.setVolume(vol, vol)
            mp.setOnVideoSizeChangedListener({ p, w, h ->
                videoW = w
                videoH = h
                applyVideoFit()
            })
            mp.setOnPreparedListener({ p -> if (mediaPlayer === p && playing) p!!.start() })
            mp.setOnCompletionListener({ p ->
                val cur = current()
                if (playing && cur != null && slideId == cur.id && Model.VIDEO == cur.type) next()
            })
            mp.setOnErrorListener({ p, what, extra ->
                val cur = current()
                if (cur != null && Model.VIDEO == cur.type && mediaPlayer === p) {
                    showError(
                        String.format(
                            I18n.resourceString(
                                this@PresentationActivity,
                                R.string.text_video_failed_1_s_media_error_2_d_3_d,
                            ),
                            m.displayName,
                            what,
                            extra,
                        ),
                        cur,
                    )
                }
                true
            })
            mp.prepareAsync()
        } catch (e: Exception) {
            showError(
                String.format(
                    I18n.resourceString(
                        this@PresentationActivity,
                        R.string.text_video_failed_1_s_2_s,
                    ),
                    m.displayName,
                    e.message,
                ),
                s,
            )
            return
        }

        reveal(videoView!!)
        statusFor(s, m, if (playing) "playing" else "paused")
    }

    fun applyVideoFit() {
        val vw = videoView!!.getWidth()
        val vh = videoView!!.getHeight()
        if (vw == 0 || vh == 0 || videoW == 0 || videoH == 0) return
        val sx = vw / videoW.toFloat()
        val sy = vh / videoH.toFloat()
        val scale = if (Model.COVER == videoFit) Math.max(sx, sy) else Math.min(sx, sy)
        val m = Matrix()
        if (Model.FILL == videoFit) {
            m.reset() // TextureView stretches to fill by default
        } else {
            // TextureView stretches the frame to its bounds; undo that, then apply the uniform
            // scale.
            m.setScale(videoW * scale / vw, videoH * scale / vh, vw / 2f, vh / 2f)
        }
        videoView!!.setTransform(m)
    }

    fun showWebpage(s: Model.Slide) {
        val url = if (s.url == null) "" else s.url
        if (url!!.trim({ it <= ' ' }).isEmpty()) {
            showError(
                I18n.resourceString(
                    this@PresentationActivity,
                    R.string.text_webpage_slide_is_missing_a_url,
                ),
                s,
            )
            return
        }
        activeWebpageSlideId = s.id
        resetScroll(s.id)
        reveal(webView!!)
        webView!!.stopLoading()
        webView!!.scrollTo(0, 0)
        webView!!.setInitialScale(scalePercent(s.fitMode))
        webView!!.loadUrl(url)
        statusFor(s, null, if (playing) "playing" else "paused")
        if (s.webpageAutoScroll) handler.postDelayed(scrollStart, WEBPAGE_LOAD_FALLBACK_DELAY_MS)
        else schedule()
    }

    fun resolveMedia(s: Model.Slide): Model.Media? {
        if (s.mediaId == null || s.mediaId!!.trim({ it <= ' ' }).isEmpty()) {
            showError(
                I18n.resourceString(
                    this,
                    if (Model.VIDEO == s.type) R.string.presentation_video_missing_media
                    else R.string.presentation_image_missing_media,
                ),
                s,
            )
            return null
        }
        val m = Presenter.repo(this)!!.getMedia(s.mediaId)
        if (m == null || !Presenter.repo(this)!!.file(m).exists()) {
            showError(
                I18n.resourceString(
                    this@PresentationActivity,
                    R.string.text_media_file_is_missing_for_slide,
                ),
                s,
            )
            return null
        }
        return m
    }

    fun schedule() {
        if (!playing || slides.isEmpty()) return
        if (Model.VIDEO == slides.get(index)!!.type) return
        if (isAutoScrollSlide) {
            startAutoScroll(false)
            return
        }
        val d = Math.max(1, slides.get(index)!!.durationSec)
        handler.removeCallbacks(nextRunnable)
        handler.postDelayed(nextRunnable, d * 1000L)
    }

    fun next() {
        if (slides.isEmpty()) {
            showNoSlides()
            return
        }
        playing = true
        showSlide(index + 1)
    }

    fun previous() {
        if (slides.isEmpty()) {
            showNoSlides()
            return
        }
        playing = true
        showSlide(index - 1)
    }

    fun showNoSlides() {
        hideSurfaces()
        handler.removeCallbacks(hidePanel)
        connectionCard!!.setVisibility(View.GONE)
        messageCard!!.setVisibility(View.GONE)
        emptyView!!.setVisibility(View.VISIBLE)
        synchronized(statusLock) {
            status = Model.Status()
            status!!.state = "empty"
            status!!.playlistId = if (playlist == null) null else playlist!!.id
            status!!.playlistName = if (playlist == null) null else playlist!!.name
            status!!.slideCount = 0
            status!!.error =
                I18n.resourceString(
                    this@PresentationActivity,
                    R.string.text_no_enabled_slides_in_the_active_playlist,
                )
        }
    }

    fun showError(message: String?, s: Model.Slide?) {
        hideSurfaces()
        messageTitle!!.setText(
            I18n.resourceString(this@PresentationActivity, R.string.text_skipping_this_slide)
        )
        messageBody!!.setText(message)
        messageCard!!.setVisibility(View.VISIBLE)
        synchronized(statusLock) {
            status = Model.Status()
            status!!.state = "error"
            status!!.playlistId = if (playlist == null) null else playlist!!.id
            status!!.playlistName = if (playlist == null) null else playlist!!.name
            status!!.slideId = if (s == null) null else s.id
            status!!.slideIndex = index
            status!!.slideCount = slides.size
            status!!.slideType = if (s == null) null else s.type
            status!!.url = if (s == null) null else s.url
            status!!.error = message
        }
        if (playing && !slides.isEmpty()) {
            handler.removeCallbacks(nextRunnable)
            handler.postDelayed(nextRunnable, ERROR_ADVANCE_MS)
        }
    }

    fun hideSurfaces() {
        stopVideo()
        videoView!!.setVisibility(View.GONE)
        imageView!!.setVisibility(View.GONE)
        imageView!!.setImageDrawable(null)
        webView!!.setVisibility(View.GONE)
    }

    fun stopVideo() {
        if (mediaPlayer != null) {
            val mp = mediaPlayer
            mediaPlayer = null
            try {
                mp!!.reset()
                mp.release()
            } catch (ignored: Exception) {}
        }
    }

    fun releaseVideo() {
        stopVideo()
        if (videoSurface != null) videoSurface!!.release()
    }

    // ------------------------------------------------------------------ status

    fun statusFor(s: Model.Slide, m: Model.Media?, state: String?) {
        synchronized(statusLock) {
            status = Model.Status()
            status!!.state = state
            status!!.playlistId = if (playlist == null) null else playlist!!.id
            status!!.playlistName = if (playlist == null) null else playlist!!.name
            status!!.slideId = s.id
            status!!.slideIndex = index
            status!!.slideCount = slides.size
            status!!.slideType = s.type
            status!!.mediaName = if (m == null) null else m.displayName
            status!!.url = s.url
        }
    }

    fun setState(state: String?) {
        synchronized(statusLock) {
            status = status!!.copy()
            status!!.state = state
        }
    }

    // ------------------------------------------------------------------ webpages (viewport +
    // auto-scroll)

    fun applyViewport(v: WebView, s: Model.Slide?) {
        val fit = if (s == null) Model.CONTAIN else s.fitMode
        val scale = viewportScale(fit)
        val sc = String.format(Locale.US, "%.4f", scale)
        val js =
            ("(function(){var v=document.querySelector('meta[name=\"viewport\"]');" +
                "if(!v){v=document.createElement('meta');v.name='viewport';document.head.appendChild(v);}" +
                "v.content='width=" +
                VIEWPORT_WIDTH +
                ", initial-scale=" +
                sc +
                ", minimum-scale=" +
                sc +
                ", maximum-scale=" +
                sc +
                ", user-scalable=no';" +
                "document.documentElement.style.overflowX='hidden';document.body.style.overflowX='hidden';})();")
        v.setInitialScale(scalePercent(fit))
        v.evaluateJavascript(js, null)
        if (isAutoScrollSlide) {
            handler.removeCallbacks(scrollStart)
            handler.postDelayed(scrollStart, WEBPAGE_LAYOUT_SETTLE_DELAY_MS)
        }
    }

    fun scalePercent(fit: String?): Int {
        return Math.max(
                MIN_SCALE_PERCENT.toLong(),
                Math.min(100, Math.round(viewportScale(fit) * 100.0)),
            )
            .toInt()
    }

    fun viewportScale(fit: String?): Double {
        if (Model.COVER == fit) return 1.0
        var w =
            if (webView!!.getWidth() > 0) webView!!.getWidth()
            else if (root!!.getWidth() > 0) root!!.getWidth()
            else getResources()!!.getDisplayMetrics()!!.widthPixels
        if (w <= 0) w = VIEWPORT_WIDTH
        return Math.max(MIN_SCALE_PERCENT / 100.0, Math.min(1.0, w / VIEWPORT_WIDTH.toDouble()))
    }

    fun startAutoScroll(resetToTop: Boolean) {
        val s = current()
        if (
            s == null ||
                !playing ||
                Model.WEBPAGE != s.type ||
                !s.webpageAutoScroll ||
                s.id != activeWebpageSlideId
        )
            return
        handler.removeCallbacks(scrollStart)
        handler.removeCallbacks(scrollStep)
        if (resetToTop || s.id != scrollStartedFor) {
            resetScroll(s.id)
            webView!!.evaluateJavascript("window.scrollTo(0,0);", null)
        }
        scrollStartedFor = s.id
        handler.postDelayed(scrollStep, pauseMs(s))
    }

    fun stepAutoScroll() {
        val s = current()
        if (
            s == null ||
                !playing ||
                Model.WEBPAGE != s.type ||
                !s.webpageAutoScroll ||
                s.id != activeWebpageSlideId
        )
            return
        val px =
            Math.max(
                1.0,
                Math.max(5, Math.min(1000, s.webpageScrollSpeedPxPerSec)) * SCROLL_TICK_MS / 1000.0,
            )
        val js =
            ("(function(){var root=document.scrollingElement||document.documentElement||document.body;" +
                "var body=document.body||root;" +
                "var height=Math.max(root.scrollHeight||0,body.scrollHeight||0,root.offsetHeight||0,body.offsetHeight||0,root.clientHeight||0);" +
                "var viewport=window.innerHeight||root.clientHeight||0;var max=Math.max(0,height-viewport);" +
                "var before=window.pageYOffset||root.scrollTop||document.documentElement.scrollTop||0;" +
                "var next=Math.min(max,before+" +
                px +
                ");window.scrollTo(0,next);root.scrollTop=next;" +
                "document.documentElement.scrollTop=next;" +
                "var after=window.pageYOffset||root.scrollTop||document.documentElement.scrollTop||0;" +
                "return {y:after,max:max,viewport:viewport,moved:after>before+0.5,done:max<=1||after>=max-1};})();")
        val id = s.id
        webView!!.evaluateJavascript(js, { result -> onScrollResult(id, result) })
    }

    fun onScrollResult(slideId: String?, result: String?) {
        val s = current()
        if (s == null || !playing || s.id != slideId || s.id != activeWebpageSlideId) return
        var m: JSONObject? = null
        try {
            m = JSONObject(if (result == null) "" else result)
        } catch (ignored: Exception) {}

        val y = if (m == null) 0.0 else m.optDouble("y", 0.0)
        val max = if (m == null) 0.0 else m.optDouble("max", 0.0)
        val viewport =
            Math.max(
                1.0,
                if (m == null) webView!!.getHeight().toDouble()
                else m.optDouble("viewport", webView!!.getHeight().toDouble()),
            )
        val moved =
            if (m == null) y > lastScrollY + 0.5 else m.optBoolean("moved", y > lastScrollY + 0.5)
        val done = if (m == null) max <= 1 else m.optBoolean("done", max <= 1)
        stalledTicks = if (moved || y > lastScrollY + 0.5) 0 else stalledTicks + 1
        lastScrollY = y
        if (max <= 1.0) handler.postDelayed(nextRunnable, Math.max(1, s.durationSec) * 1000L)
        else if (done || stalledTicks >= STALL_TICK_LIMIT)
            handler.postDelayed(nextRunnable, pauseMs(s))
        else if (y >= nextPauseY) {
            nextPauseY = y + viewport * PAUSE_EVERY_VIEWPORTS
            handler.postDelayed(scrollStep, pauseMs(s))
        } else handler.postDelayed(scrollStep, SCROLL_TICK_MS)
    }

    fun resetScroll(slideId: String?) {
        scrollStartedFor = null
        nextPauseY = Math.max(1, webView!!.getHeight()) * PAUSE_EVERY_VIEWPORTS
        lastScrollY = 0.0
        stalledTicks = 0
        activeWebpageSlideId = slideId
    }

    fun stopAutoScroll() {
        handler.removeCallbacks(scrollStart)
        handler.removeCallbacks(scrollStep)
        activeWebpageSlideId = null
        scrollStartedFor = null
        nextPauseY = 0.0
        lastScrollY = 0.0
        stalledTicks = 0
    }

    fun rewrittenCss(r: WebResourceRequest?): WebResourceResponse? {
        try {
            val c = URL(r!!.getUrl()!!.toString()).openConnection() as HttpURLConnection?
            c!!.setConnectTimeout(CSS_FETCH_TIMEOUT_MS)
            c.setReadTimeout(CSS_FETCH_TIMEOUT_MS)
            c.setInstanceFollowRedirects(true)
            for (h in r.getRequestHeaders()!!.entries) {
                val n = h.key
                if (
                    !n!!.equals("Accept-Encoding", ignoreCase = true) &&
                        !n.equals("Connection", ignoreCase = true) &&
                        !n.equals("Host", ignoreCase = true)
                ) {
                    c.setRequestProperty(n, h.value)
                }
            }
            c.setRequestProperty("Accept", "text/css,*/*;q=0.1")
            c.setRequestProperty("Accept-Encoding", "identity")
            c.setRequestProperty("User-Agent", DESKTOP_UA)
            val code = c.getResponseCode()
            if (code < 200 || code > 299) {
                c.disconnect()
                return null
            }
            val msg = if (c.getResponseMessage() == null) "OK" else c.getResponseMessage()
            val raw: ByteArray?
            c.getInputStream()!!.use({ `in` ->
                val b = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var n: Int
                while (`in`.read(buf).also { n = it } > 0) b.write(buf, 0, n)
                raw = b.toByteArray()
            })
            val css = LegacyCss.unwrapCascadeLayers(String(raw!!, StandardCharsets.UTF_8!!))
            val headers = HashMap<String?, String?>()
            for (h in c.getHeaderFields()!!.entries) {
                if (
                    h.key != null &&
                        !h.value.isEmpty() &&
                        !h.key.equals("Content-Encoding", ignoreCase = true)
                ) {
                    headers.put(h.key, h.value.get(0))
                }
            }
            headers.put("Content-Type", "text/css; charset=utf-8")
            c.disconnect()
            return WebResourceResponse(
                "text/css",
                "UTF-8",
                code,
                msg,
                headers,
                ByteArrayInputStream(css.toByteArray(StandardCharsets.UTF_8)),
            )
        } catch (e: Exception) {
            return null
        }
    }

    // ------------------------------------------------------------------ overlays & helpers

    fun showConnection(ms: Long) {
        if (emptyView!!.getVisibility() == View.VISIBLE) return // the empty screen already shows it
        handler.removeCallbacks(hidePanel)
        fade(connectionCard, true)
        if (!slides.isEmpty()) handler.postDelayed(hidePanel, ms)
    }

    fun hideConnection() {
        handler.removeCallbacks(hidePanel)
        connectionCard!!.setVisibility(View.GONE)
    }

    fun badge(text: String?) {
        stateBadge!!.setText(text)
        handler.removeCallbacks(hideBadge)
        fade(stateBadge, true)
        handler.postDelayed(hideBadge, 1800)
    }

    fun reveal(v: View) {
        v.setAlpha(0f)
        v.setVisibility(View.VISIBLE)
        v.animate()!!.alpha(1f).setDuration(350).start()
    }

    fun fade(v: View?, show: Boolean) {
        if (show) {
            if (v!!.getVisibility() != View.VISIBLE) {
                v.setAlpha(0f)
                v.setVisibility(View.VISIBLE)
            }
            v.animate()!!.alpha(1f).setDuration(220).start()
        } else {
            v!!
                .animate()!!
                .alpha(0f)
                .setDuration(220)
                .withEndAction({ v.setVisibility(View.GONE) })
                .start()
        }
    }

    /** Decodes an image no larger than the screen (keeps memory low on the TV box). */
    fun decodeForScreen(path: String?): Bitmap? {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeFile(path, o)
        val sw = Math.max(1, getResources()!!.getDisplayMetrics()!!.widthPixels)
        o.inSampleSize = 1
        while (o.outWidth / (o.inSampleSize * 2) >= sw) o.inSampleSize *= 2
        o.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(path, o)
    }

    fun current(): Model.Slide? {
        return if (index >= 0 && index < slides.size) slides.get(index) else null
    }

    fun glass(radius: Int, color: Int): GradientDrawable? {
        val g = GradientDrawable()
        g.setCornerRadius(radius.toFloat())
        g.setColor(color)
        g.setStroke(Math.max(1, u(0.6f)), 0x33FFFFFF)
        return g
    }

    fun label(size: Float, weight: String?, alpha: Float): TextView? {
        val t = TextView(this)
        t.setTextColor(Color.WHITE)
        t.setAlpha(alpha)
        t.setTypeface(Ui.font(this, weight))
        Ui.textSize(t, size)
        return t
    }

    fun u(v: Float): Int {
        return Ui.px(this, v)
    }

    companion object {

        val CONNECTION_PANEL_HIDE_MS: Long = 6000
        val ERROR_ADVANCE_MS: Long = 5000
        val CSS_FETCH_TIMEOUT_MS = 8000
        val CSS_LAYERS_CHROME = 99
        val WEBPAGE_LOAD_FALLBACK_DELAY_MS: Long = 10000
        val WEBPAGE_LAYOUT_SETTLE_DELAY_MS: Long = 750
        val SCROLL_TICK_MS: Long = 80
        val PAUSE_EVERY_VIEWPORTS = 0.85
        val STALL_TICK_LIMIT = 12
        val MIN_SCALE_PERCENT = 35
        val VIEWPORT_WIDTH = 1920
        val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        fun pauseMs(s: Model.Slide): Long {
            return Math.max(0, Math.min(300, s.webpageScrollPauseSec)) * 1000L
        }

        // ------------------------------------------------------------------ legacy WebView CSS

        fun isCss(r: WebResourceRequest): Boolean {
            if (!"GET".equals(r.getMethod()!!, ignoreCase = true)) return false
            val scheme = r.getUrl()!!.getScheme()
            if ("http" != scheme && "https" != scheme) return false
            val path = r.getUrl()!!.getPath()
            return path != null && path.lowercase(Locale.US).endsWith(".css")
        }

        fun webViewMajor(): Int {
            try {
                val p = WebView.getCurrentWebViewPackage()
                if (p == null || p.versionName == null) return 0
                return Integer.parseInt(
                    p.versionName!!
                        .split(("\\.").toRegex())
                        .dropLastWhile({ it.isEmpty() })
                        .toTypedArray()[0]
                )
            } catch (e: Exception) {
                return 0
            }
        }

        fun match(): FrameLayout.LayoutParams {
            return FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
    }
}
