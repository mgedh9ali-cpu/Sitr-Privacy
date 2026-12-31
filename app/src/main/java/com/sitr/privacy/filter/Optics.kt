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
