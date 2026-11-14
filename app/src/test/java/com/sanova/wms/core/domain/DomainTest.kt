package com.sanova.wms.core.domain

import com.sanova.wms.core.data.db.BoxEntity
import com.sanova.wms.core.data.db.LocationEntity
import com.sanova.wms.core.data.db.ReceiptEntity
import com.sanova.wms.core.data.db.ReceiptLineEntity
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxCodeTest {
    @Test fun normalizesPaddingAndCase() {
        assertEquals("LA001", BoxCode.parseOrNull("la0001")?.value)
        assertEquals("LA001", BoxCode.parseOrNull(" LA 001 ")?.value)
        assertEquals("C1234", BoxCode.parseOrNull("C1234")?.value)
    }

    @Test fun rejectsInvalidCodes() {
        assertNull(BoxCode.parseOrNull(""))
        assertNull(BoxCode.parseOrNull("LA"))
        assertNull(BoxCode.parseOrNull("123"))
        assertNull(BoxCode.parseOrNull("LA-021"))
        assertEquals(BoxCodeResult.Err(ErrorCodes.BOX_NUMBER_OUT_OF_RANGE), BoxCode.parse("LA0"))
        assertEquals(BoxCodeResult.Err(ErrorCodes.BOX_NUMBER_OUT_OF_RANGE), BoxCode.parse("LA10000"))
    }

    @Test fun rangeLastCodeIsFirstPlusCountMinusOne() {
        val r = BoxCodeRange.generate(BoxCode.parseOrNull("LA040")!!, 4) as RangeResult.Ok
        assertEquals(listOf("LA040", "LA041", "LA042", "LA043"), r.codes.map { it.value })
        val c = BoxCodeRange.generate(BoxCode.parseOrNull("C020")!!, 20) as RangeResult.Ok
        assertEquals("C039", c.last.value)
    }

    @Test fun rangeRejectsInvalidCountsAndOverflow() {
        val first = BoxCode.parseOrNull("LA9990")!!
        assertEquals(RangeResult.Err(ErrorCodes.INVALID_QUANTITY), BoxCodeRange.generate(first, 0))
        assertEquals(RangeResult.Err(ErrorCodes.BOX_NUMBER_OUT_OF_RANGE), BoxCodeRange.generate(first, 11))
        assertEquals(RangeResult.Err(ErrorCodes.TOO_MANY_LINES), BoxCodeRange.generate(BoxCode.parseOrNull("LA001")!!, Limits.MAX_LINES_PER_RECEIPT + 1))
    }

    @Test fun businessDateUsesWarehouseZoneNotPhoneZone() {
        // 2026-11-14T17:30Z = 15/11 01:30 tại Manila (UTC+8) nhưng vẫn là 14/11 theo UTC.
        val now = Instant.parse("2026-11-14T17:30:00Z")
        assertEquals(LocalDate.of(2026, 11, 15), BusinessCalendar.today("Asia/Manila", now))
        assertEquals(LocalDate.of(2026, 11, 14), BusinessCalendar.today("UTC", now))
    }
}

class QrParserTest {
    @Test fun plainBoxCode() {
        assertEquals(QrResult.Box(BoxCode("LA", 21)), QrParser.parse("LA021"))
    }

    @Test fun legacyThreeLineLabelIsCandidateOnly() {
        val r = QrParser.parse("STT: 12\nLAVENDER LA021\nDate: 05/11/2026")
        assertTrue(r is QrResult.LegacyLabel)
        r as QrResult.LegacyLabel
        assertEquals("LA021", r.code.value)
        assertEquals("LAVENDER", r.scentName)
        assertEquals(LocalDate.of(2026, 11, 5), r.labelDate)
    }

    @Test fun legacyLabelWithImpossibleDateIsRejected() {
        assertEquals(QrResult.Invalid("INVALID_DATE"), QrParser.parse("LAVENDER LA021\nDate: 31/02/2026"))
    }

    @Test fun typedPayloads() {
        assertEquals(QrResult.TypedBox("SANOVA", "b1", BoxCode("LA", 21)), QrParser.parse("""{"v":1,"t":"BOX","w":"SANOVA","id":"b1","c":"LA021"}"""))
        assertEquals(QrResult.Location("SANOVA", "loc-1", "T001-L1"), QrParser.parse("""{"v":1,"t":"LOC","w":"SANOVA","id":"loc-1","c":"T001-L1"}"""))
        assertEquals(QrResult.Product("LAVENDER"), QrParser.parse("""{"v":1,"t":"PRD","c":"lavender"}"""))
        assertEquals(QrResult.Invalid("UNSUPPORTED_VERSION"), QrParser.parse("""{"v":2,"t":"BOX","c":"LA021"}"""))
        assertEquals(QrResult.Invalid("MALFORMED_JSON"), QrParser.parse("{not json"))
    }

    @Test fun unsafeOrOversizedContentIsRejected() {
        assertEquals(QrResult.Invalid("URL_NOT_ALLOWED"), QrParser.parse("https://example.invalid/x"))
        assertEquals(QrResult.Invalid("TOO_LONG"), QrParser.parse("A".repeat(QrParser.MAX_LENGTH + 1)))
        assertEquals(QrResult.Invalid("INVALID_CHARS"), QrParser.parse("LA\u0000021"))
        assertEquals(QrResult.Invalid("EMPTY"), QrParser.parse("   "))
    }

    @Test fun scanTargetsAcceptOnlyMatchingKinds() {
        val box = QrParser.parse("LA021")
        val loc = QrParser.parse("""{"v":1,"t":"LOC","id":"x"}""")
        assertTrue(ScanTarget.EXISTING_BOX.accepts(box))
        assertFalse(ScanTarget.EXISTING_BOX.accepts(loc))
        assertTrue(ScanTarget.LOCATION.accepts(loc))
        assertFalse(ScanTarget.LOCATION.accepts(box))
        assertTrue(ScanTarget.PRODUCT.accepts(box))
    }
}

class ProjectionEngineTest {
    private val wid = "w"
    private fun loc(id: String, cap: Int, occ: Int) = LocationEntity(id, wid, "s", "T001", "1", "Tầng 1", "T001-L$id", cap, occ, true, 1, 1, "")
    private fun box(id: String, code: String, loc: String?, pcs: Int, state: String = BoxStates.ON_SHELF, lastOp: String? = null) =
        BoxEntity(id, wid, code, "p", "LAVENDER", "batch", "2026-11-01", null, "2026-11-01", 24, state, loc, pcs, 1, lastOp, null, 0)
    private fun receipt(id: String, type: ReceiptType, op: String) = ReceiptEntity(
        id, "a", wid, "c-$id", "LOCAL", type.wire, BusinessStatus.PENDING_SYNC.name, TransportState.NONE.name, "${type.prefix}-$id", null, null,
        "a", "NV", "2026-11-15", 0, 1, null, null, null, null, "lý do", null, true, 0, 0, op, null, null, null, null, null, false, 0)
    private fun line(rid: String, boxId: String?, code: String, src: String? = null, dest: String? = null, pcs: Int = 24, issueLine: String? = null,
        kind: String? = null, container: String? = null, sourceBox: String? = null) = ReceiptLineEntity(
        "l-$rid-$code", rid, null, 1, "p", "LAVENDER", boxId, code, "batch", "2026-11-01", null, null, src, null, dest, null, 24, pcs,
        if (issueLine != null) ReturnMode.LOOSE.name else null, issueLine, sourceBox, kind, container, null, null, null, null, null, null)

    @Test fun pendingIssueMovesBoxOffShelfAndLocksIt() {
        val p = ProjectionEngine.compute(listOf(box("b1", "LA001", "L1", 24)), listOf(loc("L1", 10, 1)),
            listOf(receipt("r1", ReceiptType.ISSUE, "op1") to listOf(line("r1", "b1", "LA001", src = "L1"))))
        assertFalse(p.boxes["b1"]!!.onShelf)
        assertEquals("op1", p.boxes["b1"]!!.pendingOperationId)
        assertEquals(0, p.occupancy["L1"])
        assertEquals("XK-r1", p.lockedBy["b1"])
    }

    @Test fun alreadyConfirmedOperationIsNotAppliedTwice() {
        // Cache đã phản ánh op1 (lastOperationId = op1) → không trừ chỗ lần nữa.
        val p = ProjectionEngine.compute(listOf(box("b1", "LA001", null, 0, BoxStates.ISSUED, lastOp = "op1")), listOf(loc("L1", 10, 0)),
            listOf(receipt("r1", ReceiptType.ISSUE, "op1") to listOf(line("r1", "b1", "LA001", src = "L1"))))
        assertEquals(0, p.occupancy["L1"])
        assertNull(p.boxes["b1"]!!.pendingOperationId)
    }

    @Test fun inboundAndTransferAdjustOccupancy() {
        val p = ProjectionEngine.compute(listOf(box("b1", "LA001", "L1", 24)), listOf(loc("L1", 10, 1), loc("L2", 2, 0)),
            listOf(
                receipt("r1", ReceiptType.INBOUND, "op1") to listOf(line("r1", "nb", "LA002", dest = "L1")),
                receipt("r2", ReceiptType.TRANSFER, "op2") to listOf(line("r2", "b1", "LA001", src = "L1", dest = "L2")),
            ))
        assertEquals(1, p.occupancy["L1"])
        assertEquals(1, p.occupancy["L2"])
        assertEquals("L2", p.boxes["b1"]!!.box.locationId)
        assertTrue(p.boxes["nb"]!!.isProjected)
        assertEquals(1, p.free(loc("L2", 2, 0)))
    }

    @Test fun pendingReturnCountsAgainstIssueLineAndExistingContainerUsesNoSlot() {
        val p = ProjectionEngine.compute(listOf(box("b1", "LA001", null, 0, BoxStates.ISSUED), box("b2", "LA002", "L1", 10)), listOf(loc("L1", 10, 1)),
            listOf(receipt("r1", ReceiptType.RETURN, "op1") to listOf(
                line("r1", null, "LA001", dest = "L1", pcs = 6, issueLine = "il1", kind = ContainerKind.EXISTING.name, container = "b2", sourceBox = "b1"))))
        assertEquals(6, p.pendingReturned["il1"])
        assertEquals(16, p.boxes["b2"]!!.box.onShelfPcs)
        assertEquals(1, p.occupancy["L1"])
    }
}
