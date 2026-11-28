package com.dichmanhinh

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

class TranslateService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "com.dichmanhinh.STOP"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var wm: WindowManager

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var lastBitmap: Bitmap? = null

    private var overlay: OverlayView? = null
    private var button: TextView? = null
    private var busy = false
    private var showing = false
    private var autoJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()
        if (projection != null) return START_NOT_STICKY

        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        else
            @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_DATA)
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val proj = mpm.getMediaProjection(code, data)
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { handler.post { stopSelf() } }
        }, handler)
        projection = proj

        setupDisplay()
        addOverlay()
        addButton()
        return START_NOT_STICKY
    }

    // ---------- Foreground ----------
    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("dich", "Dịch màn hình", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, TranslateService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, "dich")
            .setContentTitle("Dịch màn hình đang bật")
            .setContentText("Chạm nút nổi để dịch")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_delete), "Tắt", stop
                ).build()
            )
            .build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else
            startForeground(1, n)
    }

    // ---------- Capture ----------
    private fun realSize(): Point {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            Point(b.width(), b.height())
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            Point(m.widthPixels, m.heightPixels)
        }
    }

    private fun setupDisplay() {
        val s = realSize()
        val reader = ImageReader.newInstance(s.x, s.y, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        virtualDisplay = projection!!.createVirtualDisplay(
            "dich", s.x, s.y, resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, null
        )
    }

    private fun ensureDisplay() {
        val s = realSize()
        val old = imageReader ?: return
        if (old.width == s.x && old.height == s.y) return
        val reader = ImageReader.newInstance(s.x, s.y, PixelFormat.RGBA_8888, 2)
        virtualDisplay?.resize(s.x, s.y, resources.displayMetrics.densityDpi)
        virtualDisplay?.surface = reader.surface
        imageReader = reader
        old.close()
        lastBitmap = null
    }

    private suspend fun captureBitmap(): Bitmap? {
        withContext(Dispatchers.Main) { ensureDisplay() }
        repeat(8) {
            val image = imageReader?.acquireLatestImage()
            if (image != null) {
                try {
                    val plane = image.planes[0]
                    val w = image.width
                    val h = image.height
                    val rowPadding = plane.rowStride - plane.pixelStride * w
                    val tmp = Bitmap.createBitmap(
                        w + rowPadding / plane.pixelStride, h, Bitmap.Config.ARGB_8888
                    )
                    tmp.copyPixelsFromBuffer(plane.buffer)
                    val bmp = Bitmap.createBitmap(tmp, 0, 0, w, h)
                    if (bmp !== tmp) tmp.recycle()
                    lastBitmap = bmp
                    return bmp
                } finally {
                    image.close()
                }
            }
            if (lastBitmap != null && it >= 2) return lastBitmap
            delay(80)
        }
        return lastBitmap
    }

    // ---------- Views ----------
    private fun addOverlay() {
        val s = realSize()
        val v = OverlayView(this)
        val p = WindowManager.LayoutParams(
            s.x, s.y, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28)
            p.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        wm.addView(v, p)
        overlay = v
    }

    private fun addButton() {
        val d = resources.displayMetrics.density
        val tv = TextView(this).apply {
            text = "Dịch"
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xCC1565C0.toInt())
            }
        }
        val size = (56 * d).toInt()
        val p = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (8 * d).toInt()
        p.y = (160 * d).toInt()

        var sx = 0f; var sy = 0f; var px = 0; var py = 0; var moved = false
        tv.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX; sy = e.rawY; px = p.x; py = p.y; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt()
                    val dy = (e.rawY - sy).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    if (moved) {
                        p.x = px + dx; p.y = py + dy
                        wm.updateViewLayout(tv, p)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onButtonClick()
                    true
                }
                else -> false
            }
        }
        wm.addView(tv, p)
        button = tv
    }

    private fun setLabel(s: String) {
        handler.post { button?.text = s }
    }

    private fun toast(s: String) {
        handler.post { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }
    }

    // ---------- Logic ----------
    private fun onButtonClick() {
        if (Prefs.auto(this)) {
            if (autoJob?.isActive == true) {
                autoJob?.cancel()
                clearOverlay()
                setLabel("Dịch")
            } else {
                setLabel("Dừng")
                autoJob = scope.launch {
                    while (isActive) {
                        runOnce(keepLabel = "Dừng")
                        delay(1000)
                    }
                }
            }
        } else {
            if (showing) {
                clearOverlay()
                setLabel("Dịch")
            } else if (!busy) {
                scope.launch { runOnce(keepLabel = "Xoá") }
            }
        }
    }

    private fun clearOverlay() {
        showing = false
        handler.post { overlay?.items = emptyList() }
    }

    private suspend fun runOnce(keepLabel: String) {
        if (busy) return
        busy = true
        try {
            withContext(Dispatchers.Main) {
                overlay?.visibility = View.INVISIBLE
                button?.visibility = View.INVISIBLE
            }
            delay(220)
            val bmp = captureBitmap()
            withContext(Dispatchers.Main) {
                overlay?.visibility = View.VISIBLE
                button?.visibility = View.VISIBLE
            }
            if (bmp == null) return
            setLabel("…")
            val res = Pipeline.run(this, bmp, Prefs.mode(this))
            val items = res.map { makeItem(bmp, it) }
            withContext(Dispatchers.Main) { overlay?.items = items }
            showing = items.isNotEmpty()
            setLabel(if (showing) keepLabel else if (keepLabel == "Xoá") "Dịch" else keepLabel)
            if (items.isEmpty() && keepLabel == "Xoá") toast("Không thấy chữ cần dịch")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast("Lỗi: ${e.message ?: e.javaClass.simpleName}. Đã tải gói ngôn ngữ chưa?")
            setLabel("Dịch")
        } finally {
            withContext(Dispatchers.Main) {
                overlay?.visibility = View.VISIBLE
                button?.visibility = View.VISIBLE
            }
            busy = false
        }
    }

    private fun makeItem(bmp: Bitmap, r: Res): OverlayView.Item {
        val box = Rect(r.box)
        box.inset(-3, -3)
        box.intersect(0, 0, bmp.width, bmp.height)
        fun px(x: Int, y: Int) = bmp.getPixel(x.coerceIn(0, bmp.width - 1), y.coerceIn(0, bmp.height - 1))
        val pts = listOf(
            px(box.left + 1, box.top + 1), px(box.right - 2, box.top + 1),
            px(box.left + 1, box.bottom - 2), px(box.right - 2, box.bottom - 2)
        )
        val rr = pts.map { Color.red(it) }.average().toInt()
        val gg = pts.map { Color.green(it) }.average().toInt()
        val bb = pts.map { Color.blue(it) }.average().toInt()
        val lum = 0.299 * rr + 0.587 * gg + 0.114 * bb
        return OverlayView.Item(
            box, r.text, Color.rgb(rr, gg, bb), if (lum > 140) Color.BLACK else Color.WHITE
        )
    }

    override fun onDestroy() {
        scope.cancel()
        try { overlay?.let { wm.removeView(it) } } catch (_: Exception) {}
        try { button?.let { wm.removeView(it) } } catch (_: Exception) {}
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        ThaiOcr.release()
        super.onDestroy()
    }
}
