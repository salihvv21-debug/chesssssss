package gg.superbot.chesshint

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

@Suppress("DEPRECATION")
class MainActivity : Activity() {
    private lateinit var board: BoardView
    private lateinit var status: TextView
    private lateinit var bTurn: Button
    private lateinit var bCastle: Button
    private lateinit var bCalib: Button
    private var whiteTurn = true
    private val castles = listOf("KQkq", "KQ", "kq", "-")
    private var castleIdx = 0
    private val prefs by lazy { getSharedPreferences("chesshint", Context.MODE_PRIVATE) }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        whiteTurn = prefs.getBoolean("white", true)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(20, 60, 20, 20)
        }
        status = TextView(this).apply {
            textSize = 14f
            text = "1) ▶ Başlat'a bas, izinleri ver. 2) Satranç uygulamasını aç. 3) ♞ baloncuğuna dokun."
        }
        root.addView(status)
        board = BoardView(this)
        board.onRectChanged = { saveRect() }
        root.addView(board, LinearLayout.LayoutParams(-1, -2))
        fun mk(row: LinearLayout, t: String, f: () -> Unit): Button {
            val b = Button(this); b.text = t; b.setOnClickListener { f() }; row.addView(b); return b
        }
        val r1 = LinearLayout(this)
        mk(r1, "▶ Başlat") { start() }
        bTurn = mk(r1, "Sıra") {
            whiteTurn = !whiteTurn; prefs.edit().putBoolean("white", whiteTurn).apply(); labels()
        }
        root.addView(r1)
        val r2 = LinearLayout(this)
        bCastle = mk(r2, "Rok") { castleIdx = (castleIdx + 1) % castles.size; labels() }
        bCalib = mk(r2, "Köşeler") {
            board.calib = !board.calib; if (!board.calib) saveRect(); labels(); board.invalidate()
        }
        mk(r2, "⚡ En iyi hamle") { analyze() }
        root.addView(r2)
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        labels()
        intent?.getStringExtra("shot")?.let { openShot(it) }
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i); setIntent(i); i.getStringExtra("shot")?.let { openShot(it) }
    }

    private fun labels() {
        bTurn.text = "Sıra: " + (if (whiteTurn) "Beyaz" else "Siyah")
        bCastle.text = "Rok: " + castles[castleIdx]
        bCalib.text = if (board.calib) "Köşeleri kaydet" else "Köşeleri düzelt"
    }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            status.text = "Açılan ekranda 'Diğer uygulamaların üzerinde göster' iznini ver, sonra tekrar ▶ Başlat."
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 42)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 42 && res == RESULT_OK && data != null) {
            startForegroundService(Intent(this, ChessService::class.java).putExtra("code", res).putExtra("data", data))
            status.text = "Hazır. Satranç uygulamasına geç, ekrandaki ♞ baloncuğuna dokun."
        }
    }

    private fun loadRect(): RectF {
        if (prefs.contains("bx0")) return RectF(prefs.getFloat("bx0", .06f), prefs.getFloat("by0", .3f),
            prefs.getFloat("bx1", .94f), prefs.getFloat("by1", .7f))
        val dm = resources.displayMetrics
        val l = 0.06f; val r = 0.94f
        val side = (r - l) * dm.widthPixels / dm.heightPixels
        return RectF(l, 0.30f, r, 0.30f + side)
    }

    private fun saveRect() {
        prefs.edit().putFloat("bx0", board.rect.left).putFloat("by0", board.rect.top)
            .putFloat("bx1", board.rect.right).putFloat("by1", board.rect.bottom).apply()
    }

    private fun openShot(path: String) {
        val b = BitmapFactory.decodeFile(path) ?: return
        board.bmp = b
        board.rect = loadRect()
        board.pieces = Recognizer.read(b, board.pxRect(b.width, b.height))
        board.calib = false
        board.requestLayout(); board.invalidate(); labels()
        status.text = "Tahta okundu. Yanlış taş varsa karesine dokun (boş→P→N→B→R→Q→K→siyah…), sonra ⚡ En iyi hamle."
    }

    private fun analyze() {
        val f = fen(board.pieces, whiteTurn, castles[castleIdx])
        status.text = "Stockfish düşünüyor…"
        thread {
            val mv = Engine.bestMove(applicationContext, f)
            runOnUiThread {
                if (mv == null || mv.length < 4 || mv == "(none)") {
                    status.text = "Hamle bulunamadı; taşları ve köşeleri kontrol et.\nFEN: $f"
                } else {
                    val extra = if (mv.length > 4) " (${mv[4].uppercaseChar()} terfi)" else ""
                    status.text = "En iyi: ${mv.take(2)} → ${mv.substring(2, 4)}$extra\nFEN: $f"
                    ChessService.inst?.showArrow(mv)
                }
            }
        }
    }

    private fun fen(p: CharArray, white: Boolean, castle: String): String {
        val sb = StringBuilder()
        for (r in 0..7) {
            var e = 0
            for (c in 0..7) {
                val ch = p[r * 8 + c]
                if (ch == ' ') e++ else { if (e > 0) { sb.append(e); e = 0 }; sb.append(ch) }
            }
            if (e > 0) sb.append(e)
            if (r < 7) sb.append('/')
        }
        sb.append(if (white) " w " else " b ").append(castle).append(" - 0 1")
        return sb.toString()
    }
}

class BoardView(ctx: Context) : View(ctx) {
    var bmp: Bitmap? = null
    var rect = RectF(.06f, .3f, .94f, .7f)
    var pieces = CharArray(64) { ' ' }
    var calib = false
    var onRectChanged: (() -> Unit)? = null
    private val order = " PNBRQKpnbrqk"
    private val grid = Paint().apply { color = 0x55000000; strokeWidth = 3f; style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 30f; typeface = Typeface.DEFAULT_BOLD }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF29B6F6.toInt() }
    private var corner = -1

    fun pxRect(w: Int, h: Int) = RectF(rect.left * w, rect.top * h, rect.right * w, rect.bottom * h)
    private fun px() = pxRect(width, height)

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        val b = bmp
        setMeasuredDimension(w, if (b != null && b.width > 0) w * b.height / b.width else w)
    }

    override fun onDraw(c: Canvas) {
        val b = bmp ?: return
        c.drawBitmap(b, null, android.graphics.Rect(0, 0, width, height), null)
        val pr = px()
        val cw = pr.width() / 8; val ch = pr.height() / 8
        for (i in 0..8) {
            c.drawLine(pr.left + i * cw, pr.top, pr.left + i * cw, pr.bottom, grid)
            c.drawLine(pr.left, pr.top + i * ch, pr.right, pr.top + i * ch, grid)
        }
        for (r in 0..7) for (col in 0..7) {
            val p = pieces[r * 8 + col]
            if (p == ' ') continue
            txt.color = if (p == p.uppercaseChar()) 0xFF1565C0.toInt() else 0xFFC62828.toInt()
            c.drawText(p.toString(), pr.left + col * cw + 6, pr.top + r * ch + 28, txt)
        }
        if (calib) for (k in 0..3) {
            val x = if (k == 0 || k == 2) pr.left else pr.right
            val y = if (k < 2) pr.top else pr.bottom
            c.drawCircle(x, y, 26f, knob)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (bmp == null) return false
        val pr = px()
        if (calib) {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    val pts = floatArrayOf(pr.left, pr.top, pr.right, pr.top, pr.left, pr.bottom, pr.right, pr.bottom)
                    var best = 0; var bd = 1e9f
                    for (k in 0..3) {
                        val d = Math.hypot((e.x - pts[k * 2]).toDouble(), (e.y - pts[k * 2 + 1]).toDouble())
                        if (d < bd) { bd = d.toFloat(); best = k }
                    }
                    corner = best
                }
                MotionEvent.ACTION_MOVE -> if (corner >= 0) {
                    val fx = (e.x / width).coerceIn(0f, 1f); val fy = (e.y / height).coerceIn(0f, 1f)
                    when (corner) {
                        0 -> { rect.left = fx; rect.top = fy }
                        1 -> { rect.right = fx; rect.top = fy }
                        2 -> { rect.left = fx; rect.bottom = fy }
                        3 -> { rect.right = fx; rect.bottom = fy }
                    }
                    invalidate()
                }
                MotionEvent.ACTION_UP -> { corner = -1; onRectChanged?.invoke() }
            }
            return true
        }
        if (e.action == MotionEvent.ACTION_UP && e.x >= pr.left && e.x < pr.right && e.y >= pr.top && e.y < pr.bottom) {
            val col = ((e.x - pr.left) / (pr.width() / 8)).toInt()
            val row = ((e.y - pr.top) / (pr.height() / 8)).toInt()
            val i = row * 8 + col
            val idx = order.indexOf(pieces[i]).let { if (it < 0) 0 else it }
            pieces[i] = order[(idx + 1) % order.length]
            invalidate()
        }
        return true
    }
}
