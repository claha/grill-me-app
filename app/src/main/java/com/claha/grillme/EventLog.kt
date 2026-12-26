package com.claha.grillme

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Recent technical events, shown in Settings. In memory only.
 * Never log transcripts, model replies, web searches and their results, or API keys here.
 */
class EventLog(private val capacity: Int = 100) {
    private val mutableEvents = MutableStateFlow<List<String>>(emptyList())
    val events: StateFlow<List<String>> = mutableEvents.asStateFlow()

    fun add(event: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        mutableEvents.update { (it + "$time  $event").takeLast(capacity) }
    }
}
