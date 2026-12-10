package erp.sales.client.item;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FixedItemClientTest {

    private final FixedItemClient itemClient = new FixedItemClient();

    @Test
    @DisplayName("SKU로 부품명·단가·활성 여부를 조회한다")
    void findBySkus() {
        Map<String, ItemInfo> items = itemClient.findBySkus(List.of("OIL-FLT-001", "BRK-PAD-FR-001"));

        assertThat(items).containsOnlyKeys("OIL-FLT-001", "BRK-PAD-FR-001");
        assertThat(items.get("OIL-FLT-001").name()).isEqualTo("오일필터");
        assertThat(items.get("OIL-FLT-001").unitPrice()).isEqualByComparingTo("3200");
        assertThat(items.get("OIL-FLT-001").active()).isTrue();
        assertThat(items.get("OIL-FLT-001").unit()).isEqualTo("EA");
    }

    @Test
    @DisplayName("없는 SKU는 결과에 들어 있지 않다")
    void findBySkus_unknownSku() {
        Map<String, ItemInfo> items = itemClient.findBySkus(List.of("OIL-FLT-001", "NO-SUCH-SKU"));

        assertThat(items).containsOnlyKeys("OIL-FLT-001");
    }

    @Test
    @DisplayName("비활성 부품도 조회되고 active가 false다")
    void findBySkus_inactive() {
        Map<String, ItemInfo> items = itemClient.findBySkus(List.of("WPR-BLD-22"));

        assertThat(items.get("WPR-BLD-22").active()).isFalse();
    }

    @Test
    @DisplayName("같은 SKU를 여러 번 넘겨도 한 번만 담긴다")
    void findBySkus_duplicateSku() {
        Map<String, ItemInfo> items = itemClient.findBySkus(List.of("OIL-FLT-001", "OIL-FLT-001"));

        assertThat(items).hasSize(1);
    }
}