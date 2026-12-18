package erp.sales.client.inventory;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

// 로컬·테스트용 구현: Inventory가 없어도 승인·출고가 동작하도록 공급 창고는 본사 창고 하나로 정하고, 예약은 번호만 매기고, 확정·지점 입고는 성공으로 본다
@Component
@Profile({"local", "test"})
public class FixedInventoryClient implements InventoryClient {

    private static final String SUPPLY_WAREHOUSE_CODE = "WH-HQ-001";

    private final AtomicLong reservationIds = new AtomicLong();

    @Override
    public String findSupplyWarehouseCode(String branchWarehouseCode) {
        return SUPPLY_WAREHOUSE_CODE;
    }

    @Override
    public Long reserve(String referenceNo, String warehouseCode, String performedBy, List<ReservationItem> items) {
        return reservationIds.incrementAndGet();
    }

    @Override
    public void confirmReservation(Long reservationId, String performedBy, String performedByName) {
    }

    @Override
    public void cancelReservation(Long reservationId) {
    }

    @Override
    public void receiveAtBranch(String referenceNo, String receivingWarehouseCode, String performedBy,
                                String performedByName, List<ReceivedItem> items) {
    }
}