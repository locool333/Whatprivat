package com.example.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

enum class TrafficDirection {
    OUTBOUND,
    INBOUND,
    BLOCKED
}

data class TrafficLedgerEntry(
    val id: Long,
    val timestampMs: Long,
    val direction: TrafficDirection,
    val protocol: String,
    val destinationLabel: String,
    val bytes: Int,
    val note: String
)

data class TrafficLedgerSnapshot(
    val totalOutboundBytes: Long = 0L,
    val totalInboundBytes: Long = 0L,
    val totalBlockedAttempts: Long = 0L,
    val totalExternalGoogleConnections: Long = 0L,
    val recentEntries: List<TrafficLedgerEntry> = emptyList()
)

object MemoryTrafficLedger {
    private const val MAX_ENTRIES = 120
    private val nextId = AtomicLong(1L)
    private val _snapshot = MutableStateFlow(TrafficLedgerSnapshot())
    val snapshot: StateFlow<TrafficLedgerSnapshot> = _snapshot.asStateFlow()

    fun record(
        direction: TrafficDirection,
        protocol: String,
        destinationLabel: String,
        bytes: Int = 0,
        note: String = ""
    ) {
        val safeBytes = bytes.coerceAtLeast(0)
        val entry = TrafficLedgerEntry(
            id = nextId.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            protocol = protocol,
            destinationLabel = destinationLabel.take(64),
            bytes = safeBytes,
            note = note.take(96)
        )
        _snapshot.update { cur ->
            val updatedList = (listOf(entry) + cur.recentEntries).take(MAX_ENTRIES)
            cur.copy(
                totalOutboundBytes = if (direction == TrafficDirection.OUTBOUND) cur.totalOutboundBytes + safeBytes else cur.totalOutboundBytes,
                totalInboundBytes = if (direction == TrafficDirection.INBOUND) cur.totalInboundBytes + safeBytes else cur.totalInboundBytes,
                totalBlockedAttempts = if (direction == TrafficDirection.BLOCKED) cur.totalBlockedAttempts + 1L else cur.totalBlockedAttempts,
                recentEntries = updatedList
            )
        }
    }

    fun clear() {
        _snapshot.value = TrafficLedgerSnapshot()
    }
}
