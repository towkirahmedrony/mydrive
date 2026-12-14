package com.mydrive.app.data.session

import java.util.concurrent.atomic.AtomicLong

/**
 * Process-wide authenticated account identity for local cache and catalog isolation.
 * Generation increments on every bind/unbind so in-flight work can detect a stale session.
 */
object AccountSession {
    @Volatile
    var userId: String? = null
        private set

    /**
     * Owner id used while the app runs without an account. It never matches a
     * server user, so nothing in the cloud catalog can be owned by it.
     */
    const val GUEST_OWNER_ID = "local-guest"

    /** True for the local-only session, which has no cloud catalog at all. */
    fun isGuestOwner(userId: String?): Boolean = userId == GUEST_OWNER_ID

    private val generation = AtomicLong(0L)

    fun generation(): Long = generation.get()

    data class Snapshot(val userId: String?, val generation: Long)

    fun snapshot(): Snapshot = Snapshot(userId, generation.get())

    fun isCurrent(userId: String?, generation: Long): Boolean {
        return this.userId == userId && this.generation.get() == generation
    }

    @Synchronized
    fun bind(userId: String?) {
        val normalized = userId?.takeIf { it.isNotBlank() }
        this.userId = normalized
        generation.incrementAndGet()
    }
}
