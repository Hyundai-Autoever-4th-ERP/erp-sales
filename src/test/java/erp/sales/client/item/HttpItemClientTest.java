package erp.sales.client.item;

import com.sun.net.httpserver.HttpServer;
import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpItemClientTest {

    HttpServer server;
    HttpItemClient itemClient;
    AtomicInteger calls = new AtomicInteger();
    AtomicReference<String> receivedAuthorization = new AtomicReference<>();
    AtomicReference<String> receivedQuery = new AtomicReference<>();
    AtomicReference<String> receivedRawQuery = new AtomicReference<>();
    AtomicInteger responseStatus = new AtomicInteger(200);
    AtomicReference<String> responseBody = new AtomicReference<>("");

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/items", exchange -> {
            calls.incrementAndGet();
            receivedAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            receivedQuery.set(exchange.getRequestURI().getQuery());
            receivedRawQuery.set(exchange.getRequestURI().getRawQuery());
            byte[] bytes = responseBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus.get(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        itemClient = new HttpItemClient(RestClient.builder(), "http://127.0.0.1:" + server.getAddress().getPort());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer user-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        server.stop(0);
    }

    @Test
    @DisplayName("SKU를 쉼표로 묶어 한 번에 조회하고 로그인 사용자 토큰을 전달한다")
    void findBySkus() {
        responseBody.set("""
                {"success": true, "data": {"content": [
                  {"id": 1, "sku": "OIL-FLT-001", "name": "오일필터", "category": "필터", "unit": "EA", "safetyStock": 10, "unitPrice": 3200, "active": true},
                  {"id": 2, "sku": "WPR-BLD-22", "name": "와이퍼 블레이드 22인치", "category": "와이퍼", "unit": "EA", "safetyStock": 5, "unitPrice": 11000, "active": false}
                ], "page": 0, "size": 100, "totalElements": 2, "totalPages": 1}, "error": null}
                """);

        Map<String, ItemInfo> items = itemClient.findBySkus(List.of("OIL-FLT-001", "WPR-BLD-22", "OIL-FLT-001", "NO-SUCH-SKU"));

        assertThat(receivedAuthorization.get()).isEqualTo("Bearer user-token");
        assertThat(receivedQuery.get()).isEqualTo("skus=OIL-FLT-001,WPR-BLD-22,NO-SUCH-SKU&size=100");
        assertThat(items).containsOnlyKeys("OIL-FLT-001", "WPR-BLD-22");
        assertThat(items.get("OIL-FLT-001").name()).isEqualTo("오일필터");
        assertThat(items.get("OIL-FLT-001").unitPrice()).isEqualByComparingTo("3200");
        assertThat(items.get("WPR-BLD-22").active()).isFalse();
        assertThat(items.get("OIL-FLT-001").unit()).isEqualTo("EA");
    }

    @Test
    @DisplayName("SKU의 +, & 같은 문자를 인코딩해서 그대로 전달한다")
    void encodesSpecialCharacters() {
        responseBody.set("""
                {"success": true, "data": {"content": []}, "error": null}
                """);

        itemClient.findBySkus(List.of("PAD+A", "B&C"));

        assertThat(receivedRawQuery.get()).isEqualTo("skus=PAD%2BA%2CB%26C&size=100");
        assertThat(receivedQuery.get()).isEqualTo("skus=PAD+A,B&C&size=100");
    }

    @Test
    @DisplayName("Item 단가의 소수 자릿수를 그대로 읽는다")
    void keepsUnitPriceScale() {
        responseBody.set("""
                {"success": true, "data": {"content": [
                  {"sku": "OIL-FLT-001", "name": "오일필터", "unitPrice": 12.345, "active": true}
                ]}, "error": null}
                """);

        Map<String, ItemInfo> items = itemClient.findBySkus(List.of("OIL-FLT-001"));

        assertThat(items.get("OIL-FLT-001").unitPrice()).isEqualTo("12.345");
    }

    @Test
    @DisplayName("SKU가 없으면 Item을 호출하지 않는다")
    void emptySkus() {
        assertThat(itemClient.findBySkus(List.of())).isEmpty();
        assertThat(calls.get()).isZero();
    }

    @Test
    @DisplayName("Item이 401이면 UNAUTHORIZED로 바꾼다")
    void unauthorized() {
        responseStatus.set(401);

        assertThatThrownBy(() -> itemClient.findBySkus(List.of("OIL-FLT-001")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Item이 500이면 ITEM_SERVICE_UNAVAILABLE로 바꾼다")
    void serverError() {
        responseStatus.set(500);

        assertThatThrownBy(() -> itemClient.findBySkus(List.of("OIL-FLT-001")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ITEM_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("Item에 연결할 수 없으면 ITEM_SERVICE_UNAVAILABLE로 바꾼다")
    void connectionRefused() {
        server.stop(0);

        assertThatThrownBy(() -> itemClient.findBySkus(List.of("OIL-FLT-001")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.ITEM_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("처리 중인 요청에 토큰이 없으면 Item을 호출하지 않고 UNAUTHORIZED")
    void noAuthorization() {
        RequestContextHolder.resetRequestAttributes();

        assertThatThrownBy(() -> itemClient.findBySkus(List.of("OIL-FLT-001")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(calls.get()).isZero();
    }
}