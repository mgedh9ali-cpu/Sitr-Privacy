package com.sitr.privacy

internal fun edgeSpan(width: Int) = width.coerceIn(5, 100) * .0035f

internal fun ambientLevel(lux: Float) = when {
    lux < 5 -> 15
    lux < 25 -> 25
    lux < 100 -> 40
    lux < 300 -> 55
    lux < 900 -> 70
    else -> 80
}

internal fun Config.edgeSignature() = listOf("edge", "soft", "left", "right", "top", "bottom", "color", "warm")
    .map { v(it) }

internal data class Band(val x: Int, val y: Int, val w: Int, val h: Int)

/** Opaque rectangles for solid cover. The reading hole and clear center are gaps, not transparent pixels. */
internal fun coverBands(width: Int, height: Int, c: Config): List<Band> {
    if (width <= 0 || height <= 0) return emptyList()
    val bands = when (c.v("mode")) {
        1 -> {
            val span = edgeSpan(c.v("edge"))
            val ew = (width * span).toInt().coerceIn(1, width)
            val eh = (height * span).toInt().coerceIn(1, height)
            buildList {
                if (c.v("left") > 0) add(Band(0, 0, ew, height))
                if (c.v("right") > 0) add(Band((width - ew).coerceAtLeast(0), 0, ew, height))
                if (c.v("top") > 0) add(Band(0, 0, width, eh))
                if (c.v("bottom") > 0) add(Band(0, (height - eh).coerceAtLeast(0), width, eh))
            }
        }
        2 -> {
            val dx = width * c.v("width") / 200f
            val dy = height * c.v("height") / 200f
            val cx = dx + (width - 2f * dx) * c.v("x") / 100f
            val cy = dy + (height - 2f * dy) * c.v("y") / 100f
            val left = (cx - dx).toInt().coerceIn(0, width)
            val top = (cy - dy).toInt().coerceIn(0, height)
            val right = (cx + dx).toInt().coerceIn(left, width)
            val bottom = (cy + dy).toInt().coerceIn(top, height)
            buildList {
                if (top > 0) add(Band(0, 0, width, top))
                if (bottom < height) add(Band(0, bottom, width, height - bottom))
                val mid = (bottom - top).coerceAtLeast(0)
                if (mid > 0 && left > 0) add(Band(0, top, left, mid))
                if (mid > 0 && right < width) add(Band(right, top, width - right, mid))
            }
        }
        else -> listOf(Band(0, 0, width, height))
    }
    return bands.ifEmpty { listOf(Band(0, 0, width, height)) }
}
