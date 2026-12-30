package com.expiryx

import com.expiryx.core.SyncEvent
import com.expiryx.core.SyncEventProcessor
import com.expiryx.core.SyncEventTypes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase9RealtimeSyncTest {

    @Test
    fun deduplicatesRepeatedEventIds() {
        val processor = SyncEventProcessor()
        val ev = SyncEvent(
            eventId = "evt-100",
            eventType = SyncEventTypes.DEAL_UPDATED,
            entityType = "deal",
            entityId = "deal-1",
            sequence = 10L,
            timestamp = "2026-12-31T00:00:10Z",
            payloadJson = """{"deal_id":"deal-1"}"""
        )

        assertTrue(processor.accept(ev, "consumer"))
        assertFalse(processor.accept(ev, "consumer"))
    }

    @Test
    fun rejectsStaleSequenceForSameEntity() {
        val processor = SyncEventProcessor()
        val newer = SyncEvent(
            eventId = "evt-seq-2",
            eventType = SyncEventTypes.INVENTORY_UPDATED,
            entityType = "inventory",
            entityId = "inv-1",
            sequence = 20L,
            timestamp = "2026-12-31T00:00:20Z",
            payloadJson = "{}"
        )
        val stale = SyncEvent(
            eventId = "evt-seq-1",
            eventType = SyncEventTypes.INVENTORY_UPDATED,
            entityType = "inventory",
            entityId = "inv-1",
            sequence = 19L,
            timestamp = "2026-12-31T00:00:21Z",
            payloadJson = "{}"
        )

        assertTrue(processor.accept(newer, "seller"))
        assertFalse(processor.accept(stale, "seller"))
    }

    @Test
    fun rejectsStaleTimestampForSameEntity() {
        val processor = SyncEventProcessor()
        val newer = SyncEvent(
            eventId = "evt-ts-2",
            eventType = SyncEventTypes.ORDER_UPDATED,
            entityType = "order",
            entityId = "ord-42",
            sequence = 0L,
            timestamp = "2026-12-31T01:00:00Z",
            payloadJson = "{}"
        )
        val older = SyncEvent(
            eventId = "evt-ts-1",
            eventType = SyncEventTypes.ORDER_UPDATED,
            entityType = "order",
            entityId = "ord-42",
            sequence = 0L,
            timestamp = "2026-12-31T00:59:59Z",
            payloadJson = "{}"
        )

        assertTrue(processor.accept(newer, "consumer"))
        assertFalse(processor.accept(older, "consumer"))
    }

    @Test
    fun enforcesRoleIsolationAndClearResetsState() {
        val processor = SyncEventProcessor()
        val sellerOnly = SyncEvent(
            eventId = "evt-inv-1",
            eventType = SyncEventTypes.BATCH_UPDATED,
            entityType = "batch",
            entityId = "batch-1",
            sequence = 5L,
            timestamp = "2026-12-31T00:00:05Z",
            payloadJson = "{}"
        )

        assertFalse(processor.accept(sellerOnly, "consumer"))
        assertTrue(processor.accept(sellerOnly, "seller"))

        // Duplicate blocked until clear() (e.g. logout / profile switch)
        assertFalse(processor.accept(sellerOnly, "seller"))
        processor.clear()
        assertTrue(processor.accept(sellerOnly, "seller"))
    }

    @Test
    fun allowsIndependentEntitiesOutOfGlobalSequence() {
        val processor = SyncEventProcessor()
        val firstEntity = SyncEvent(
            eventId = "evt-a",
            eventType = SyncEventTypes.DEAL_CREATED,
            entityType = "deal",
            entityId = "deal-a",
            sequence = 50L,
            timestamp = "2026-12-31T00:05:00Z",
            payloadJson = "{}"
        )
        val secondEntity = SyncEvent(
            eventId = "evt-b",
            eventType = SyncEventTypes.DEAL_CREATED,
            entityType = "deal",
            entityId = "deal-b",
            sequence = 49L,
            timestamp = "2026-12-31T00:04:59Z",
            payloadJson = "{}"
        )

        assertTrue(processor.accept(firstEntity, "consumer"))
        assertTrue(processor.accept(secondEntity, "consumer"))
    }
}
