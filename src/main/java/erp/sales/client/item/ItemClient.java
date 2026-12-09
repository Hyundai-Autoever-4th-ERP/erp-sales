package erp.sales.client.item;

import java.util.Collection;
import java.util.Map;

// Item 서비스 부품 조회 (구현을 바꿔도 서비스 코드는 그대로 두기 위한 인터페이스)
public interface ItemClient {

    // SKU 목록으로 부품 정보를 조회한다 (SKU → 부품 정보, 없는 SKU는 결과에 들어 있지 않다)
    Map<String, ItemInfo> findBySkus(Collection<String> skus);
}