package app.skywing.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Skydive-inspired annotation/ink overlay layer drawn on top of the live WebView.
 * Supports: pink tap dot, highlight rectangle, circle, line, and label.
 */
class InkOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EC4899")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#66EC4899")
        style = Paint.Style.FILL
    }

    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC0F172A")
        style = Paint.Style.FILL
    }

    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 34f
    }

    private var tapX: Float? = null
    private var tapY: Float? = null
    private var highlightRect: RectF? = null
    private var labelText: String? = null
    private var labelX: Float = 0f
    private var labelY: Float = 0f

    fun showTap(x: Float, y: Float, label: String? = null) {
        tapX = x
        tapY = y
        labelText = label
        labelX = x
        labelY = (y - 36f).coerceAtLeast(48f)
        invalidate()
        postDelayed({ clear() }, 1200L)
    }

    fun showHighlight(left: Float, top: Float, right: Float, bottom: Float, label: String? = null) {
        highlightRect = RectF(left, top, right, bottom)
        labelText = label
        labelX = left
        labelY = (top - 16f).coerceAtLeast(48f)
        invalidate()
    }

    fun clear() {
        tapX = null
        tapY = null
        highlightRect = null
        labelText = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        highlightRect?.let { rect ->
            canvas.drawRoundRect(rect, 12f, 12f, strokePaint)
        }
        val tx = tapX
        val ty = tapY
        if (tx != null && ty != null) {
            canvas.drawCircle(tx, ty, 28f, fillPaint)
            canvas.drawCircle(tx, ty, 14f, strokePaint)
        }
        val txt = labelText
        if (!txt.isNullOrBlank()) {
            val w = labelTextPaint.measureText(txt)
            val pad = 16f
            val bg = RectF(labelX, labelY - 36f, labelX + w + pad * 2, labelY + 14f)
            canvas.drawRoundRect(bg, 10f, 10f, labelBgPaint)
            canvas.drawText(txt, labelX + pad, labelY, labelTextPaint)
        }
    }
}
