package com.sitr.privacy

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.input.InputManager
import android.os.Build
import android.view.View

fun cap() = if (Build.VERSION.SDK_INT >= 31) {
    minOf(.79f, app.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch)
} else .79f

fun strength(level: Int, limit: Float, boost: Boolean = false): Float {
    val x = level.coerceIn(0, 100) / 100f
    return if (boost) (x * (2f - x)).coerceAtMost(1f) * limit.coerceIn(0f, .79f)
    else x * limit.coerceIn(0f, .76f)
}

class Filter(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cutoutPath = Path()
    private val rect = RectF()
    private val edgeShaders = arrayOfNulls<LinearGradient>(4)
    private var shaderWidth = -1
    private var shaderHeight = -1
    private var shaderStyle: Config? = null
    private var cachedColor = 0
    private var cachedEdgeW = 0f
    private var cachedEdgeH = 0f

    private val renderKeys = visual - setOf("level", "favorite", "boost")
    var style: Config = emptyMap()
        set(value) {
            if (value !== field && renderKeys.any { value.v(it) != field.v(it) }) {
                field = value
                invalidate()
            }
        }

    private fun resolveColor(c: Config): Int {
        val tint = c.v("color")
        val heat = if (c.v("mode") == 3) maxOf(c.v("warm"), 50) else c.v("warm")
        return Color.rgb(
            (Color.red(tint) + heat).coerceAtMost(255),
            (Color.green(tint) + heat / 3).coerceAtMost(255),
            Color.blue(tint)
        )
    }

    private fun ensureEdgeShaders(c: Config, w: Int, h: Int) {
        if (shaderWidth == w && shaderHeight == h && shaderStyle == c) return
        shaderWidth = w
        shaderHeight = h
        shaderStyle = c
        val color = resolveColor(c)
        cachedColor = color
        val rgb = color and 0xffffff
        val wf = w.toFloat()
        val hf = h.toFloat()
        val span = c.v("edge") / 200f
        cachedEdgeW = wf * span
        cachedEdgeH = hf * span
        val midStop = ((100 - c.v("soft")) * .0099f).coerceIn(0.001f, 0.999f)
        val stops = floatArrayOf(0f, midStop, 1f)

        fun build(key: String, x0: Float, y0: Float, x1: Float, y1: Float): LinearGradient? {
            val alpha = c.v(key) * 255 / 100
            if (alpha <= 0) return null
            val fill = rgb or (alpha shl 24)
            return LinearGradient(x0, y0, x1, y1, intArrayOf(fill, fill, rgb), stops, Shader.TileMode.CLAMP)
        }

        edgeShaders[0] = build("left", 0f, 0f, cachedEdgeW, 0f)
        edgeShaders[1] = build("right", wf, 0f, wf - cachedEdgeW, 0f)
        edgeShaders[2] = build("top", 0f, 0f, 0f, cachedEdgeH)
        edgeShaders[3] = build("bottom", 0f, hf, 0f, hf - cachedEdgeH)
    }

    override fun onDraw(canvas: Canvas) {
        val c = style
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        paint.shader = null
        paint.alpha = 255

        when (c.v("mode")) {
            2 -> {
                paint.color = resolveColor(c)
                val dx = w * c.v("width") / 200f
                val dy = h * c.v("height") / 200f
                val x = dx + (w - 2f * dx) * c.v("x") / 100f
                val y = dy + (h - 2f * dy) * c.v("y") / 100f
                rect.set(x - dx, y - dy, x + dx, y + dy)
                cutoutPath.reset()
                cutoutPath.fillType = Path.FillType.EVEN_ODD
                cutoutPath.addRect(0f, 0f, w, h, Path.Direction.CW)
                when (c.v("shape")) {
                    0 -> cutoutPath.addRoundRect(rect, dy * .3f, dy * .3f, Path.Direction.CW)
                    1 -> cutoutPath.addOval(rect, Path.Direction.CW)
                    else -> cutoutPath.addRect(rect, Path.Direction.CW)
                }
                canvas.drawPath(cutoutPath, paint)
            }
            1 -> {
                ensureEdgeShaders(c, width, height)
                paint.color = cachedColor
                paint.alpha = 36
                canvas.drawPaint(paint)
                paint.alpha = 255

                edgeShaders[0]?.let {
                    paint.shader = it
                    canvas.drawRect(0f, 0f, cachedEdgeW, h, paint)
                }
                edgeShaders[1]?.let {
                    paint.shader = it
                    canvas.drawRect(w - cachedEdgeW, 0f, w, h, paint)
                }
                edgeShaders[2]?.let {
                    paint.shader = it
                    canvas.drawRect(0f, 0f, w, cachedEdgeH, paint)
                }
                edgeShaders[3]?.let {
                    paint.shader = it
                    canvas.drawRect(0f, h - cachedEdgeH, w, h, paint)
                }
                paint.shader = null
            }
            else -> {
                paint.color = resolveColor(c)
                canvas.drawPaint(paint)
            }
        }
    }
}
