package com.tvremote

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/**
 * Area sentuh ala trackpad laptop:
 * - 1 jari geser  = gerakkan kursor
 * - 1 jari ketuk  = klik kiri
 * - 2 jari geser  = scroll
 * - 2 jari ketuk  = klik kanan
 */
class TrackpadView(context: Context, private val hid: HidController) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8A94A6")
        textSize = 14f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
    }
    private val tapSlopPx = 12f * resources.displayMetrics.density
    private val tapMaxMs = 250L

    var sensitivity = 1.8f

    private var lastX = 0f
    private var lastY = 0f
    private var startX = 0f
    private var startY = 0f
    private var downTime = 0L
    private var moved = false
    private var maxPointers = 0
    private var remX = 0f
    private var remY = 0f
    private var remScroll = 0f

    init {
        setBackgroundColor(Color.parseColor("#E8ECF3"))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawText("Trackpad", width / 2f, height / 2f - paint.textSize, paint)
        canvas.drawText("geser = kursor · ketuk = klik", width / 2f, height / 2f, paint)
        canvas.drawText("2 jari = scroll / klik kanan", width / 2f, height / 2f + paint.textSize * 1.2f, paint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = e.x; startY = e.y; lastX = e.x; lastY = e.y
                downTime = e.eventTime
                moved = false
                maxPointers = 1
                remX = 0f; remY = 0f; remScroll = 0f
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointers = maxOf(maxPointers, e.pointerCount)
                lastX = e.getX(0); lastY = e.getY(0)
            }
            MotionEvent.ACTION_MOVE -> {
                val x = e.getX(0)
                val y = e.getY(0)
                val dx = x - lastX
                val dy = y - lastY
                lastX = x; lastY = y
                if (Math.abs(x - startX) > tapSlopPx || Math.abs(y - startY) > tapSlopPx) moved = true
                if (e.pointerCount >= 2) {
                    remScroll += -dy / (6f * resources.displayMetrics.density)
                    val w = remScroll.toInt()
                    if (w != 0) {
                        remScroll -= w
                        hid.mouseMove(0, 0, w)
                    }
                } else {
                    remX += dx * sensitivity
                    remY += dy * sensitivity
                    val ix = remX.toInt()
                    val iy = remY.toInt()
                    if (ix != 0 || iy != 0) {
                        remX -= ix; remY -= iy
                        hid.mouseMove(ix, iy)
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                val quick = e.eventTime - downTime <= tapMaxMs
                if (!moved && quick) {
                    if (maxPointers >= 2) hid.click(2) else hid.click(1)
                }
            }
        }
        return true
    }
}
