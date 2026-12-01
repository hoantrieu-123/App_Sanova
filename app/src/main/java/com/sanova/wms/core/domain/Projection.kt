package com.sanova.wms.core.domain

import com.sanova.wms.core.data.db.BoxEntity
import com.sanova.wms.core.data.db.LocationEntity
import com.sanova.wms.core.data.db.ReceiptEntity
import com.sanova.wms.core.data.db.ReceiptLineEntity

/**
 * Box sau khi áp các phiếu CHỜ trên máy (projection dự kiến). Không phải tồn chính thức.
 * [confirmed] = bản máy chủ đã xác nhận (null nếu box chỉ do phiếu chờ tạo ra).
 */
data class ProjectedBox(
    val box: BoxEntity,
    val confirmed: BoxEntity?,
    val pendingOperationId: String?,
    val pendingReceiptNumber: String?,
) {
    val isProjected: Boolean get() = pendingOperationId != null
    val onShelf: Boolean get() = box.state == BoxStates.ON_SHELF
}

data class Projection(
    val boxes: Map<String, ProjectedBox>,
    /** Số chỗ dự kiến theo vị trí = chỗ máy chủ xác nhận ± phiếu chờ trên máy. */
    val occupancy: Map<String, Int>,
    /** PCS đang chờ hoàn theo dòng xuất (chưa đồng bộ). */
    val pendingReturned: Map<String, Int>,
    /** Box đã nằm trong một phiếu xuất/điều chuyển chờ trên máy → không cho chọn lần nữa. */
    val lockedBy: Map<String, String>,
) {
    /** Chỉ mục theo mã box, dựng một lần cho mỗi projection (trước đây mỗi lần tra phải quét toàn bộ box). Giữ box đầu tiên nếu trùng mã. */
    private val codeIndex: Map<String, ProjectedBox> by lazy {
        HashMap<String, ProjectedBox>(boxes.size * 2).also { m -> boxes.values.forEach { m.putIfAbsent(it.box.boxCode, it) } }
    }

    fun byCode(code: String): ProjectedBox? = codeIndex[code]
    fun free(location: LocationEntity): Int = location.capacitySlots - (occupancy[location.id] ?: location.occupiedSlots)
}

object ProjectionEngine {
    /**
     * Áp các phiếu chờ (theo thứ tự lưu) lên cache đã xác nhận. Nếu cache đã phản ánh operation
     * (lastOperationId trùng), bỏ qua để không áp hai lần.
     */
    fun compute(
        confirmedBoxes: List<BoxEntity>,
        locations: List<LocationEntity>,
        pending: List<Pair<ReceiptEntity, List<ReceiptLineEntity>>>,
    ): Projection {
        val boxes = confirmedBoxes.associate { it.id to ProjectedBox(it, it, null, null) }.toMutableMap()
        val occupancy = locations.associate { it.id to it.occupiedSlots }.toMutableMap()
        val pendingReturned = mutableMapOf<String, Int>()
        val lockedBy = mutableMapOf<String, String>()
        fun occ(id: String?, d: Int) { if (id != null) occupancy[id] = (occupancy[id] ?: 0) + d }

        for ((receipt, lines) in pending) {
            val op = receipt.operationId ?: continue
            val number = receipt.localNumber
            for (line in lines) {
                when (ReceiptType.fromWire(receipt.type)) {
                    ReceiptType.INBOUND -> {
                        val id = line.boxId ?: continue
                        if (boxes[id]?.confirmed?.lastOperationId == op) continue
                        boxes[id] = ProjectedBox(
                            BoxEntity(id, receipt.warehouseId, line.boxCode, line.productId, line.productCode, line.batchId ?: "",
                                line.receivedDate ?: "", line.externalBatchCode, line.shelvedDate, line.packSize, BoxStates.ON_SHELF,
                                line.destLocationId, line.actualPcs, 0, op, null, receipt.savedAt ?: 0),
                            null, op, number,
                        )
                        occ(line.destLocationId, +1)
                    }
                    ReceiptType.ISSUE -> {
                        val id = line.boxId ?: continue
                        val pb = boxes[id] ?: continue
                        lockedBy[id] = number
                        if (pb.confirmed?.lastOperationId == op) continue
                        occ(pb.box.locationId, -1)
                        boxes[id] = pb.copy(
                            box = pb.box.copy(state = BoxStates.ISSUED, locationId = null, onShelfPcs = 0, lastOperationId = op),
                            pendingOperationId = op, pendingReceiptNumber = number,
                        )
                    }
                    ReceiptType.TRANSFER -> {
                        val id = line.boxId ?: continue
                        val pb = boxes[id] ?: continue
                        lockedBy[id] = number
                        if (pb.confirmed?.lastOperationId == op) continue
                        occ(pb.box.locationId, -1)
                        occ(line.destLocationId, +1)
                        boxes[id] = pb.copy(box = pb.box.copy(locationId = line.destLocationId, lastOperationId = op),
                            pendingOperationId = op, pendingReceiptNumber = number)
                    }
                    ReceiptType.RETURN -> {
                        line.originalIssueLineId?.let { pendingReturned[it] = (pendingReturned[it] ?: 0) + line.actualPcs }
                        when (line.containerKind) {
                            ContainerKind.ORIGINAL.name -> {
                                val id = line.sourceBoxId ?: line.boxId ?: continue
                                val pb = boxes[id] ?: continue
                                if (pb.confirmed?.lastOperationId == op) continue
                                occ(line.destLocationId, +1)
                                boxes[id] = pb.copy(box = pb.box.copy(state = BoxStates.ON_SHELF, locationId = line.destLocationId,
                                    onShelfPcs = line.actualPcs, lastOperationId = op), pendingOperationId = op, pendingReceiptNumber = number)
                            }
                            ContainerKind.EXISTING.name -> {
                                val id = line.containerBoxId ?: continue
                                val pb = boxes[id] ?: continue
                                if (pb.confirmed?.lastOperationId == op) continue
                                boxes[id] = pb.copy(box = pb.box.copy(onShelfPcs = pb.box.onShelfPcs + line.actualPcs, lastOperationId = op),
                                    pendingOperationId = op, pendingReceiptNumber = number)
                            }
                            ContainerKind.NEW.name -> {
                                val id = line.containerBoxId ?: continue
                                if (boxes[id]?.confirmed?.lastOperationId == op) continue
                                val source = line.sourceBoxId?.let { boxes[it]?.box }
                                boxes[id] = ProjectedBox(
                                    BoxEntity(id, receipt.warehouseId, line.newBoxCode ?: line.boxCode, line.productId, line.productCode,
                                        source?.batchId ?: "", source?.receivedDate ?: "", source?.externalBatchCode, receipt.businessDate,
                                        line.packSize, BoxStates.ON_SHELF, line.destLocationId, line.actualPcs, 0, op, line.sourceBoxId,
                                        receipt.savedAt ?: 0),
                                    null, op, number,
                                )
                                occ(line.destLocationId, +1)
                            }
                        }
                    }
                }
            }
        }
        return Projection(boxes, occupancy, pendingReturned, lockedBy)
    }
}
