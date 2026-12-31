package com.sitr.privacy

fun Config.profile(i: Int): Config {
    val prefix = "p$i."
    return (visual + visual.map { "h.$it" }).associateWith { k ->
        this[prefix + k] ?: when (k.removePrefix("h.")) {
            "level" -> profiles[i].first
            "mode" -> profiles[i].second
            else -> defaults[k.removePrefix("h.")] ?: 0
        }
    }
}
