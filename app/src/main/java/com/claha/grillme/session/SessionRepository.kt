package com.claha.grillme.session

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Runs [SessionStore] calls off the main thread, one at a time and in order. */
class SessionRepository(
    private val store: SessionStore,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private val deleted = mutableSetOf<String>()

    private val mutableChanges = MutableStateFlow(0)

    /** Changes whenever a session was saved or deleted. */
    val changes: StateFlow<Int> = mutableChanges.asStateFlow()

    /** Ignores sessions that have been deleted, so a late autosave cannot bring one back. */
    suspend fun save(session: Session) = locked {
        if (session.id !in deleted) {
            store.save(session)
            mutableChanges.update { it + 1 }
        }
    }

    suspend fun load(id: String): Session? = locked { store.load(id) }

    suspend fun list(): List<SessionSummary> = locked { store.list() }

    suspend fun delete(id: String): Boolean = locked {
        store.delete(id).also { gone ->
            if (gone) {
                deleted += id
                mutableChanges.update { it + 1 }
            }
        }
    }

    private suspend fun <T> locked(block: () -> T): T =
        mutex.withLock { withContext(dispatcher) { block() } }
}
