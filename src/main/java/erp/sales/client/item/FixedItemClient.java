package erp.sales.client.item;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

// Item API 연동 전 임시 구현: Item 서비스 시드 데이터와 같은 값을 돌려준다
// 실제 HTTP 호출 구현이 생기면 이 클래스를 대체한다
@Component
@Profile({"local", "test"})
public class FixedItemClient implements ItemClient {

    private static final Map<String, ItemInfo> ITEMS = List.of(
            item("OIL-FLT-001", "오일필터", "EA", "3200", true),
            item("AIR-FLT-002", "에어필터", "EA", "4500", true),
            item("CAB-FLT-003", "캐빈필터", "EA", "8000", true),
            item("SPK-PLG-IRD-04", "스파크플러그 이리듐 4P", "EA", "28000", true),
            item("IGN-COIL-V6-01", "점화코일 V6 엔진용", "EA", "45000", true),
            item("BRK-PAD-FR-001", "브레이크 패드 (전륜)", "SET", "38500", true),
            item("BRK-PAD-RR-001", "브레이크 패드 (후륜)", "SET", "35000", true),
            item("BRK-DSC-FR-001", "브레이크 디스크 (전륜)", "EA", "68000", true),
            item("BAT-12V-60", "배터리 12V 60Ah", "EA", "95000", true),
            item("O2-SNS-UP-01", "산소센서 (상류)", "EA", "68000", true),
            item("TIR-205-55-16", "타이어 205/55 R16", "EA", "95000", true),
            item("TIR-225-45-17", "타이어 225/45 R17", "EA", "135000", true),
            item("WSH-FLU-2L", "워셔액 2L", "EA", "4500", true),
            item("WPR-BLD-24", "와이퍼 블레이드 24인치", "EA", "12000", true),
            // 거래 중단(비활성) 부품
            item("ENG-OIL-15W40-4L", "엔진오일 15W-40 4L", "EA", "26000", false),
            item("WPR-BLD-22", "와이퍼 블레이드 22인치", "EA", "11000", false)
    ).stream().collect(Collectors.toMap(ItemInfo::sku, Function.identity()));

    @Override
    public Map<String, ItemInfo> findBySkus(Collection<String> skus) {
        return skus.stream()
                .distinct()
                .map(ITEMS::get)
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(ItemInfo::sku, Function.identity()));
    }

    private static ItemInfo item(String sku, String name, String unit, String unitPrice, boolean active) {
        return new ItemInfo(sku, name, unit, new BigDecimal(unitPrice), active);
    }
}