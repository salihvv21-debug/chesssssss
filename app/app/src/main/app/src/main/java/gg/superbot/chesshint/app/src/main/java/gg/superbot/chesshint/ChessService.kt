package gg.superbot.chesshint

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream

class ChessService : Service() {
    companion object { var inst: ChessService? = null }

    private val h = Handler(Looper.getMainLooper())
    private var mp: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var bubble: View? = null
    private var arrowView: View? = null
    private var sw = 0
    private var sh = 0

    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); inst = this }

    override fun onDestroy() {
        inst = null
        arrowView?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        vd?.release(); mp?.stop()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = notif()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, n)
        val data = intent?.getParcelableExtra<Intent>("data")
        val code = intent?.getIntExtra("code", 0) ?: 0
        if (data != null && mp == null) init(code, data)
        if (bubble == null) showBubble()
        return START_STICKY
    }

    private fun notif(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("ch", "ChessHint", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, "ch")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("ChessHint açık")
            .setContentText("Satranç uygulamasında ♞ baloncuğuna dokun")
            .build()
    }

    private fun init(code: Int, data: Intent) {
        val dm = resources.displayMetrics
        sw = dm.widthPixels; sh = dm.heightPixels
        val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data) ?: return
        mp = p
        p.registerCallback(object : MediaProjection.Callback() { override fun onStop() { stopSelf() } }, h)
        val r = ImageReader.newInstance(sw, sh, PixelFormat.RGBA_8888, 2)
        reader = r
        vd = p.createVirtualDisplay("chesshint", sw, sh, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, h)
    }

    private fun showBubble() {
        val wm = getSystemService(WindowManager::class.java)
        val sz = (56 * resources.displayMetrics.density).toInt()
        val tv = TextView(this).apply {
            text = "♞"; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(0xE6123456.toInt()); setStroke(4, Color.WHITE)
            }
        }
        val lp = WindowManager.LayoutParams(sz, sz, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START; lp.x = 16; lp.y = 320
        var dx = 0f; var dy = 0f; var moved = false
        tv.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX - lp.x; dy = e.rawY - lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = (e.rawX - dx).toInt(); lp.y = (e.rawY - dy).toInt(); moved = true
                    wm.updateViewLayout(v, lp); true
                }
                MotionEvent.ACTION_UP -> { if (!moved) grab(); true }
                else -> false
            }
        }
        wm.addView(tv, lp); bubble = tv
    }

    private fun grab() {
        bubble?.visibility = View.INVISIBLE
        h.postDelayed({
            val ok = capture()
            bubble?.visibility = View.VISIBLE
            if (!ok) Toast.makeText(this, "Ekran yakalanamadı, tekrar dene", Toast.LENGTH_SHORT).show()
        }, 180)
    }

    private fun capture(): Boolean {
        val r = reader ?: return false
        var img = r.acquireLatestImage()
        if (img == null) { Thread.sleep(120); img = r.acquireLatestImage() }
        if (img == null) return false
        return try {
            val pl = img.planes[0]
            val rw = pl.rowStride / pl.pixelStride
            val raw = Bitmap.createBitmap(rw, sh, Bitmap.Config.ARGB_8888)
            raw.copyPixelsFromBuffer(pl.buffer)
            val shot = Bitmap.createBitmap(raw, 0, 0, minOf(sw, rw), sh)
            val f = File(cacheDir, "shot.png")
            FileOutputStream(f).use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("shot", f.absolutePath))
            true
        } catch (e: Exception) { false } finally { img.close() }
    }

    fun showArrow(move: String) {
        if (move.length < 4) return
        val wm = getSystemService(WindowManager::class.java)
        arrowView?.let { runCatching { wm.removeView(it) } }
        val v = ArrowView(this, move)
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        v.setOnClickListener { runCatching { wm.removeView(v) }; arrowView = null }
        arrowView = v
        wm.addView(v, lp)
        h.postDelayed({ if (arrowView === v) { runCatching { wm.removeView(v) }; arrowView = null } }, 7000)
    }
}

class ArrowView(ctx: Context, private val move: String) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE629B6F6.toInt() }

    override fun onDraw(c: Canvas) {
        val pf = ctx.getSharedPreferences("chesshint", 0)
        val l = pf.getFloat("bx0", .06f) * width; val t = pf.getFloat("by0", .3f) * height
        val r = pf.getFloat("bx1", .94f) * width; val b = pf.getFloat("by1", .7f) * height
        val cw = (r - l) / 8; val ch = (b - t) / 8
        val f1 = move[0] - 'a'; val r1 = move[1] - '1'
        val f2 = move[2] - 'a'; val r2 = move[3] - '1'
        if (f1 !in 0..7 || r1 !in 0..7 || f2 !in 0..7 || r2 !in 0..7) return
        val x1 = l + (f1 + .5f) * cw; val y1 = t + (7 - r1 + .5f) * ch
        val x2 = l + (f2 + .5f) * cw; val y2 = t + (7 - r2 + .5f) * ch
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = cw * 0.17f
        c.drawLine(x1, y1, x2, y2, p)
        p.strokeWidth = cw * 0.09f
        c.drawCircle(x1, y1, cw * 0.22f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(x2, y2, cw * 0.30f, p)
        val ang = Math.atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
        val len = cw * 0.5
        val path = android.graphics.Path()
        path.moveTo(x2 + (len * Math.cos(ang + 2.6)).toFloat(), y2 + (len * Math.sin(ang + 2.6)).toFloat())
        path.lineTo(x2 + (len * Math.cos(ang - 2.6)).toFloat(), y2 + (len * Math.sin(ang - 2.6)).toFloat())
        path.lineTo(x2, y2); path.close()
        c.drawPath(path, p)
    }
}
