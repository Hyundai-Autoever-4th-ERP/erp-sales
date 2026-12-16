package erp.sales.salesorder;

import java.util.Map;

// 지점 도착 확인 때 입력한 검수 내용 (화면 SO-06)
// receivedQuantities: SKU별 도착 수량, discrepancyReason: 차이 사유 (차이가 없으면 null), memo: 메모 (없으면 null)
public record ArrivalCheck(Map<String, Integer> receivedQuantities, ArrivalDiscrepancyReason discrepancyReason,
                           String memo) {
}