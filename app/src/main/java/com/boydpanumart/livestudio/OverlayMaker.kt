package com.boydpanumart.livestudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/** วาดภาพซ้อน (แถบข้อความ และโลโก้) ให้มีขนาดพอดีกับความละเอียดของไลฟ์ */
object OverlayMaker {

  fun banner(text: String, outW: Int, outH: Int): Bitmap {
    val textSize = min(outW, outH) * 0.05f
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      this.textSize = textSize
      typeface = Typeface.DEFAULT_BOLD
    }
    val padH = textSize * 0.8f
    val padV = textSize * 0.35f
    val maxTextW = outW * 0.9f - padH * 2 - textSize * 0.5f
    val shown = TextUtils.ellipsize(text, paint, maxTextW, TextUtils.TruncateAt.END).toString()
    val fm = paint.fontMetrics
    val textW = paint.measureText(shown)
    val textH = fm.bottom - fm.top
    val barW = textSize * 0.25f

    val w = (textW + padH * 2 + barW).roundToInt().coerceAtLeast(2)
    val h = (textH + padV * 2).roundToInt().coerceAtLeast(2)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val radius = h * 0.22f

    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(215, 15, 18, 28) }
    canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, bg)
    val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(230, 57, 70) }
    canvas.drawRoundRect(RectF(0f, 0f, barW + radius, h.toFloat()), radius, radius, accent)
    canvas.drawRect(RectF(barW, 0f, barW + radius, h.toFloat()), bg)

    canvas.drawText(shown, barW + padH, padV - fm.top, paint)
    return bmp
  }

  fun logo(file: File, outW: Int, outH: Int): Bitmap? {
    if (!file.exists()) return null
    val src = BitmapFactory.decodeFile(file.absolutePath) ?: return null
    val targetH = (min(outW, outH) * 0.13f).roundToInt().coerceAtLeast(2)
    val targetW = (src.width.toFloat() * targetH / src.height).roundToInt().coerceAtLeast(2)
    return Bitmap.createScaledBitmap(src, targetW, targetH, true)
  }
}
