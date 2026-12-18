package erp.sales.client.inventory;

import java.util.List;

// Inventory 서비스 재고 처리 (구현을 바꿔도 서비스 코드는 그대로 두기 위한 인터페이스)
public interface InventoryClient {

    // 지점 창고가 공급받는 본사 창고 코드 (지점이나 공급 창고가 없거나 사용 중이 아니면 409)
    String findSupplyWarehouseCode(String branchWarehouseCode);

    // 재고 예약: 본사 창고의 가용 재고를 품목별로 잡아 두고 예약 ID를 돌려준다
    // 같은 referenceNo로 다시 요청하면 Inventory가 다시 예약하지 않고 처음 예약을 돌려준다 (재시도해도 안전)
    Long reserve(String referenceNo, String warehouseCode, String performedBy, List<ReservationItem> items);

    // 예약 확정: 승인할 때 잡아 둔 수량만큼 본사 창고 재고를 실제로 뺀다 (출고)
    // 이미 확정된 예약이면 Inventory가 다시 빼지 않고 성공을 돌려준다 (재시도해도 안전)
    void confirmReservation(Long reservationId, String performedBy, String performedByName);

    // 예약 해제: 승인할 때 잡아 둔 본사 창고 재고 예약을 푼다 (본사 취소)
    // 이미 해제된 예약이면 Inventory가 다시 풀지 않고 성공을 돌려준다 (재시도해도 안전)
    void cancelReservation(Long reservationId);

    // 지점 입고: 본사에서 출고한 요청서의 물품이 지점에 도착하면, 받은 수량만큼 지점 창고 재고를 늘린다
    // referenceNo는 출고할 때 쓴 요청 번호, 같은 내용으로 다시 요청하면 Inventory가 다시 늘리지 않는다 (재시도해도 안전)
    void receiveAtBranch(String referenceNo, String receivingWarehouseCode, String performedBy, String performedByName,
                         List<ReceivedItem> items);
}