package gg.superbot.chesshint

import android.graphics.Bitmap
import android.graphics.RectF
import kotlin.math.abs

object Recognizer {
    // 64 karakter: ' ' boş, büyük harf beyaz, küçük harf siyah taş
    fun read(bmp: Bitmap, board: RectF): CharArray {
        val out = CharArray(64) { ' ' }
        val cw = (board.right - board.left) / 8f
        val ch = (board.bottom - board.top) / 8f
        for (r in 0..7) for (c in 0..7) {
            val x0 = (board.left + c * cw).toInt()
            val y0 = (board.top + r * ch).toInt()
            val x1 = (board.left + (c + 1) * cw).toInt()
            val y1 = (board.top + (r + 1) * ch).toInt()
            out[r * 8 + c] = cell(bmp, x0, y0, x1, y1)
        }
        return out
    }

    private fun lum(r: Int, g: Int, b: Int) = (r * 299 + g * 587 + b * 114) / 1000

    private fun cell(bmp: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int): Char {
        val L = x0.coerceIn(0, bmp.width - 1); val T = y0.coerceIn(0, bmp.height - 1)
        val R = x1.coerceIn(0, bmp.width); val B = y1.coerceIn(0, bmp.height)
        val w = R - L; val h = B - T
        if (w < 10 || h < 10) return ' '
        // karenin zemini = kenar halkasının ortalaması
        var br = 0; var bg = 0; var bb = 0; var n = 0
        for (x in L until R step 2) for (y in intArrayOf(T + 1, T + 2, B - 2, B - 1)) {
            val p = bmp.getPixel(x, y); br += (p shr 16) and 255; bg += (p shr 8) and 255; bb += p and 255; n++
        }
        for (y in T until B step 2) for (x in intArrayOf(L + 1, L + 2, R - 2, R - 1)) {
            val p = bmp.getPixel(x, y); br += (p shr 16) and 255; bg += (p shr 8) and 255; bb += p and 255; n++
        }
        if (n == 0) return ' '
        val bR = br / n; val bG = bg / n; val bB = bb / n
        val bgL = lum(bR, bG, bB)
        val mx = (w * 0.12f).toInt(); val my = (h * 0.12f).toInt()
        var cnt = 0; var total = 0; var sumL = 0
        var minX = Int.MAX_VALUE; var maxX = -1; var minY = Int.MAX_VALUE; var maxY = -1
        for (y in T + my until B - my step 2) for (x in L + mx until R - mx step 2) {
            val p = bmp.getPixel(x, y)
            val pr = (p shr 16) and 255; val pg = (p shr 8) and 255; val pb = p and 255
            total++
            if (abs(pr - bR) + abs(pg - bG) + abs(pb - bB) > 110) {
                cnt++; sumL += lum(pr, pg, pb)
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
            }
        }
        if (total == 0 || maxX < 0) return ' '
        if (cnt.toFloat() / total < 0.05f) return ' '
        val white = (sumL / cnt) > bgL - 6
        val pw = maxX - minX + 1; val ph = maxY - minY + 1
        val hRel = ph.toFloat() / h
        val fill = cnt.toFloat() / ((pw / 2 + 1) * (ph / 2 + 1))
        val t: Char = when {
            hRel < 0.56f -> 'P'
            fill > 0.68f && pw.toFloat() / ph > 0.78f -> 'R'
            fill < 0.50f -> 'N'
            hRel > 0.86f && fill > 0.58f -> 'K'
            fill > 0.62f -> 'Q'
            else -> 'B'
        }
        return if (white) t else t.lowercaseChar()
    }
}
