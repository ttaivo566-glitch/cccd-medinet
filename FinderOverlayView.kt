package vn.medinet.cccdscan

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator

/** Khung ngắm: nền tối, ô vuông trong suốt ở giữa, 4 góc xanh và vạch quét chạy lên xuống. */
class FinderOverlayView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val dimPaint = Paint().apply { color = 0x99000000.toInt() }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF00E676.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 5 * d
        strokeCap = Paint.Cap.ROUND
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xAAFF1744.toInt()
        strokeWidth = 2 * d
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 16 * resources.displayMetrics.scaledDensity
        setShadowLayer(4f, 0f, 0f, 0xFF000000.toInt())
    }
    private val subTextPaint = Paint(textPaint).apply {
        textSize = 13 * resources.displayMetrics.scaledDensity
        color = 0xCCFFFFFF.toInt()
    }

    private val frame = RectF()
    private val path = Path()
    private var progress = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1600
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        interpolator = LinearInterpolator()
        addUpdateListener {
            progress = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val size = minOf(w, h) * 0.72f
        val cx = w / 2f
        val cy = h * 0.45f
        frame.set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2)

        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, w, h, Path.Direction.CW)
        path.addRoundRect(frame, 16 * d, 16 * d, Path.Direction.CW)
        canvas.drawPath(path, dimPaint)

        val len = size * 0.14f
        val l = frame.left; val t = frame.top; val r = frame.right; val b = frame.bottom
        canvas.drawLine(l, t, l + len, t, cornerPaint); canvas.drawLine(l, t, l, t + len, cornerPaint)
        canvas.drawLine(r, t, r - len, t, cornerPaint); canvas.drawLine(r, t, r, t + len, cornerPaint)
        canvas.drawLine(l, b, l + len, b, cornerPaint); canvas.drawLine(l, b, l, b - len, cornerPaint)
        canvas.drawLine(r, b, r - len, b, cornerPaint); canvas.drawLine(r, b, r, b - len, cornerPaint)

        val y = t + 12 * d + (size - 24 * d) * progress
        canvas.drawLine(l + 12 * d, y, r - 12 * d, y, linePaint)

        canvas.drawText("Đưa mã QR trên CCCD vào khung", cx, b + 36 * d, textPaint)
        canvas.drawText("Chạm để lấy nét  •  Kéo 2 ngón để zoom", cx, b + 60 * d, subTextPaint)
    }
}
