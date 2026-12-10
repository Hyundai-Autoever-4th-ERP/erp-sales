package erp.sales.client.item;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

// Item 서비스의 SKU 일괄 조회 API 호출 (로그인 사용자 토큰을 그대로 전달)
// local·test 프로필에서는 FixedItemClient를 쓴다
@Component
@Profile("!local & !test")
public class HttpItemClient implements ItemClient {

    // 연결 3초, 응답 5초를 넘기면 Item 장애로 보고 503
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    // Item 일괄 조회는 한 번에 SKU 100개까지 (요청서 품목도 최대 100개)
    private static final int MAX_SKUS = 100;

    private final RestClient restClient;

    public HttpItemClient(RestClient.Builder builder, @Value("${item.base-url}") String baseUrl) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(READ_TIMEOUT);
        this.restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    @Override
    public Map<String, ItemInfo> findBySkus(Collection<String> skus) {
        List<String> distinctSkus = skus.stream().distinct().toList();
        if (distinctSkus.isEmpty()) {
            return Map.of();
        }
        if (distinctSkus.size() > MAX_SKUS) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        return fetch(distinctSkus).stream()
                .map(row -> new ItemInfo(row.sku(), row.name(), row.unit(), row.unitPrice(), row.active()))
                .collect(Collectors.toMap(ItemInfo::sku, Function.identity()));
    }

    // GET /api/v1/items?skus=A,B&size=100 (없는 SKU는 결과에서 빠진다)
    // Item이 401이면 401, 그 밖의 오류·타임아웃·연결 실패는 503
    private List<ItemRow> fetch(List<String> skus) {
        try {
            ItemListResponse response = restClient.get()
                    // SKU는 URI 변수로 넘겨 +, &, % 같은 문자까지 인코딩한다 (값을 그대로 넣으면 +가 공백으로 바뀐다)
                    .uri(uri -> uri.path("/api/v1/items")
                            .queryParam("skus", "{skus}")
                            .queryParam("size", MAX_SKUS)
                            .build(String.join(",", skus)))
                    .header(HttpHeaders.AUTHORIZATION, currentAuthorization())
                    .retrieve()
                    .onStatus(status -> status.value() == 401, (request, res) -> {
                        throw new BusinessException(ErrorCode.UNAUTHORIZED);
                    })
                    .body(ItemListResponse.class);
            if (response == null || response.data() == null || response.data().content() == null) {
                throw new BusinessException(ErrorCode.ITEM_SERVICE_UNAVAILABLE);
            }
            return response.data().content();
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.ITEM_SERVICE_UNAVAILABLE);
        }
    }

    // 지금 처리 중인 요청의 Authorization 헤더 (Gateway를 통과한 로그인 사용자 토큰)
    private String currentAuthorization() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            String authorization = attributes.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
            if (authorization != null) {
                return authorization;
            }
        }
        throw new BusinessException(ErrorCode.UNAUTHORIZED);
    }

    // Item 응답에서 필요한 필드만 읽는다 ({success, data: {content: [...]}, error})
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ItemListResponse(ItemPage data) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ItemPage(List<ItemRow> content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ItemRow(String sku, String name, String unit, BigDecimal unitPrice, boolean active) {
    }
}