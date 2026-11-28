package com.dichmanhinh

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View

/** Lớp trong suốt: chỉ vẽ chữ đã dịch đè đúng vị trí chữ gốc, nền lấy theo màu nền thật. */
class OverlayView(ctx: Context) : View(ctx) {
    class Item(val rect: Rect, val text: String, val bg: Int, val fg: Int)

    var items: List<Item> = emptyList()
        set(v) { field = v; invalidate() }

    private val bgPaint = Paint()
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val d = ctx.resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        for (item in items) {
            val w = item.rect.width().coerceAtLeast(40)
            val minSize = 10f * d
            var size = (item.rect.height() * 0.8f).coerceIn(minSize, 26f * d)
            tp.color = item.fg
            var layout: StaticLayout
            while (true) {
                tp.textSize = size
                layout = StaticLayout.Builder.obtain(item.text, 0, item.text.length, tp, w).build()
                if (layout.height <= item.rect.height() || size <= minSize) break
                size -= d
            }
            val h = maxOf(layout.height, item.rect.height())
            bgPaint.color = item.bg
            c.drawRect(
                item.rect.left.toFloat(), item.rect.top.toFloat(),
                (item.rect.left + w).toFloat(), (item.rect.top + h).toFloat(), bgPaint
            )
            c.save()
            c.translate(item.rect.left.toFloat(), item.rect.top.toFloat())
            layout.draw(c)
            c.restore()
        }
    }
}
