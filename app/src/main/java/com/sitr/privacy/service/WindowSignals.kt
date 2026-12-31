package com.sitr.privacy

import kotlinx.coroutines.flow.MutableStateFlow

// Legacy UI source can still compile, but Sitr no longer exposes an accessibility service.
object WindowSignals {
    val connected = MutableStateFlow(false)
}
