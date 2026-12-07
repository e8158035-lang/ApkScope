package com.apkscope.app.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.apkscope.app.analysis.LiveEvent

object LiveStore {
    var capturing by mutableStateOf(false)
    var targetPackage by mutableStateOf("")
    var serviceConnected by mutableStateOf(false)
    val events = mutableStateListOf<LiveEvent>()
    val screens = mutableStateMapOf<String, List<String>>()

    fun clear() {
        events.clear()
        screens.clear()
    }
}
