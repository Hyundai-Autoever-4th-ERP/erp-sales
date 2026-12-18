package erp.sales.client.inventory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

// Inventory 서비스의 창고 조회, 재고 예약·확정, 지점 입고 API 호출
// local·test 프로필에서는 FixedInventoryClient를 쓴다
@Component
@Profile("!local & !test")
public class HttpInventoryClient implements InventoryClient {

    // 연결 3초, 응답 5초를 넘기면 Inventory 장애로 보고 503
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    // Inventory가 거절할 때 쓰는 에러 코드
    private static final String INSUFFICIENT_STOCK = "INSUFFICIENT_STOCK";
    private static final String INVALID_OUTBOUND_WAREHOUSE = "INVALID_OUTBOUND_WAREHOUSE";
    private static final String RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND";
    private static final String INVALID_RESERVATION_STATUS = "INVALID_RESERVATION_STATUS";
    private static final String REFERENCE_NO_CONFLICT = "REFERENCE_NO_CONFLICT";
    private static final String OUTBOUND_NOT_FOUND = "OUTBOUND_NOT_FOUND";
    private static final String INVALID_RECEIVING_WAREHOUSE = "INVALID_RECEIVING_WAREHOUSE";
    private static final String INVALID_RECEIVED_ITEMS = "INVALID_RECEIVED_ITEMS";

    // Inventory 예약 상태 (같은 요청 번호로 다시 예약하면 기존 예약을 지금 상태 그대로 돌려준다)
    private static final String RESERVED = "RESERVED";
    private static final String CANCELED = "CANCELED";

    private final RestClient restClient;

    public HttpInventoryClient(RestClient.Builder builder, @Value("${inventory.base-url}") String baseUrl) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(READ_TIMEOUT);
        this.restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    // GET /api/inventory/warehouses 에서 지점 창고의 공급 본사 창고를 찾는다
    // 지점이 없거나 사용 중이 아니거나, 공급 창고가 없거나 사용 중이 아니면 409, 조회 실패·타임아웃은 503
    @Override
    public String findSupplyWarehouseCode(String branchWarehouseCode) {
        Map<String, WarehouseRow> warehouses = fetchWarehouses().stream()
                .collect(Collectors.toMap(WarehouseRow::code, Function.identity(), (first, second) -> first));
        WarehouseRow branch = warehouses.get(branchWarehouseCode);
        if (branch == null || !branch.active() || branch.supplyWarehouseCode() == null) {
            throw new BusinessException(ErrorCode.INVALID_SUPPLY_WAREHOUSE);
        }
        WarehouseRow supply = warehouses.get(branch.supplyWarehouseCode());
        if (supply == null || !supply.active()) {
            throw new BusinessException(ErrorCode.INVALID_SUPPLY_WAREHOUSE);
        }
        return supply.code();
    }

    // POST /internal/inventory/reservations (201 처음 예약, 200 이미 예약된 번호 → 응답의 예약 상태가 RESERVED면 성공, 응답의 reservationId)
    // 가용 재고 부족(409)과 예약 창고 거절(400)은 409, 그 밖의 응답(200·201이 아닌 2xx·3xx 포함)·타임아웃·연결 실패는 503
    @Override
    public Long reserve(String referenceNo, String warehouseCode, String performedBy, List<ReservationItem> items) {
        try {
            ReservationApiResponse response = restClient.post()
                    .uri("/internal/inventory/reservations")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ReservationRequest(referenceNo, warehouseCode, performedBy, items))
                    .retrieve()
                    .onStatus(status -> !isSuccess(status), (request, errorResponse) -> {
                        String body = new String(errorResponse.getBody().readAllBytes(), StandardCharsets.UTF_8);
                        int statusCode = errorResponse.getStatusCode().value();
                        if (statusCode == 409 && body.contains(INSUFFICIENT_STOCK)) {
                            throw new BusinessException(ErrorCode.SALES_ORDER_INSUFFICIENT_STOCK);
                        }
                        if (statusCode == 400 && body.contains(INVALID_OUTBOUND_WAREHOUSE)) {
                            throw new BusinessException(ErrorCode.INVALID_SUPPLY_WAREHOUSE);
                        }
                        throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
                    })
                    .body(ReservationApiResponse.class);
            if (response == null || response.data() == null || response.data().reservationId() == null) {
                throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
            }
            // 이미 해제된 예약이면 재고가 잡혀 있지 않으므로 승인할 수 없다 (409), 예약 중이 아닌 그 밖의 상태는 503
            String status = response.data().status();
            if (CANCELED.equals(status)) {
                throw new BusinessException(ErrorCode.SALES_ORDER_RESERVATION_RELEASED);
            }
            if (!RESERVED.equals(status)) {
                throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
            }
            return response.data().reservationId();
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }
    }

    // POST /internal/inventory/reservations/{reservationId}/confirm (200 확정 성공 또는 이미 확정된 예약 → 성공)
    // 예약 없음(404)·해제된 예약이나 이미 즉시 출고로 쓰인 번호(409)는 409, 그 밖의 응답·타임아웃·연결 실패는 503
    @Override
    public void confirmReservation(Long reservationId, String performedBy, String performedByName) {
        try {
            restClient.post()
                    .uri("/internal/inventory/reservations/{reservationId}/confirm", reservationId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ConfirmRequest(performedBy, performedByName))
                    .retrieve()
                    .onStatus(status -> status.value() != 200, (request, errorResponse) -> {
                        String body = new String(errorResponse.getBody().readAllBytes(), StandardCharsets.UTF_8);
                        int statusCode = errorResponse.getStatusCode().value();
                        if ((statusCode == 404 && body.contains(RESERVATION_NOT_FOUND))
                                || (statusCode == 409 && (body.contains(INVALID_RESERVATION_STATUS)
                                || body.contains(REFERENCE_NO_CONFLICT)))) {
                            throw new BusinessException(ErrorCode.SALES_ORDER_RESERVATION_INVALID);
                        }
                        throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
                    })
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }
    }

    // POST /internal/inventory/reservations/{reservationId}/cancel (200 해제 성공 또는 이미 해제된 예약 → 성공)
    // 예약 없음(404)은 409(예약 없음), 이미 확정된 예약(409, 출고에 쓰임)은 409(상태), 그 밖의 응답·타임아웃·연결 실패는 503
    @Override
    public void cancelReservation(Long reservationId) {
        try {
            restClient.post()
                    .uri("/internal/inventory/reservations/{reservationId}/cancel", reservationId)
                    .retrieve()
                    .onStatus(status -> status.value() != 200, (request, errorResponse) -> {
                        String body = new String(errorResponse.getBody().readAllBytes(), StandardCharsets.UTF_8);
                        int statusCode = errorResponse.getStatusCode().value();
                        if (statusCode == 404 && body.contains(RESERVATION_NOT_FOUND)) {
                            throw new BusinessException(ErrorCode.SALES_ORDER_RESERVATION_INVALID);
                        }
                        if (statusCode == 409 && body.contains(INVALID_RESERVATION_STATUS)) {
                            throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
                        }
                        throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
                    })
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }
    }

    // POST /internal/inventory/outbounds/{referenceNo}/receive (201 처음 반영, 200 같은 내용으로 이미 반영 → 둘 다 성공)
    // 출고 기록 없음(404)·받는 창고나 품목이 출고와 맞지 않음(400)·같은 번호를 다른 내용으로 이미 반영(409)은 409,
    // 그 밖의 응답(200·201이 아닌 2xx·3xx 포함)·타임아웃·연결 실패는 503
    @Override
    public void receiveAtBranch(String referenceNo, String receivingWarehouseCode, String performedBy,
                                String performedByName, List<ReceivedItem> items) {
        try {
            restClient.post()
                    .uri("/internal/inventory/outbounds/{referenceNo}/receive", referenceNo)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new BranchInboundRequest(receivingWarehouseCode, performedBy, performedByName, items))
                    .retrieve()
                    .onStatus(status -> !isSuccess(status), (request, errorResponse) -> {
                        String body = new String(errorResponse.getBody().readAllBytes(), StandardCharsets.UTF_8);
                        int statusCode = errorResponse.getStatusCode().value();
                        if ((statusCode == 404 && body.contains(OUTBOUND_NOT_FOUND))
                                || (statusCode == 400 && (body.contains(INVALID_RECEIVING_WAREHOUSE)
                                || body.contains(INVALID_RECEIVED_ITEMS)))
                                || (statusCode == 409 && body.contains(REFERENCE_NO_CONFLICT))) {
                            throw new BusinessException(ErrorCode.SALES_ORDER_ARRIVAL_REJECTED);
                        }
                        throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
                    })
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }
    }

    // 창고 목록 조회 (200만 성공, 그 밖의 응답·타임아웃·연결 실패는 503)
    private List<WarehouseRow> fetchWarehouses() {
        try {
            WarehouseListResponse response = restClient.get()
                    .uri("/api/inventory/warehouses")
                    .headers(headers -> currentAuthorization().ifPresent(value -> headers.set(HttpHeaders.AUTHORIZATION, value)))
                    .retrieve()
                    .onStatus(status -> status.value() != 200, (request, errorResponse) -> {
                        throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
                    })
                    .body(WarehouseListResponse.class);
            if (response == null || response.data() == null) {
                throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
            }
            return response.data();
        } catch (RestClientException e) {
            throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }
    }

    // Inventory 예약 API가 약속한 성공 응답 (201 처음 예약, 200 이미 예약된 번호)
    private static boolean isSuccess(HttpStatusCode status) {
        return status.value() == 200 || status.value() == 201;
    }

    // 지금 처리 중인 요청의 Authorization 헤더가 있으면 그대로 전달한다 (창고 조회는 Inventory가 토큰을 요구하지 않는다)
    private Optional<String> currentAuthorization() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return Optional.ofNullable(attributes.getRequest().getHeader(HttpHeaders.AUTHORIZATION));
        }
        return Optional.empty();
    }

    // Inventory 예약 요청 본문
    record ReservationRequest(String referenceNo, String warehouseCode, String performedBy, List<ReservationItem> items) {
    }

    // Inventory 예약 확정 요청 본문
    record ConfirmRequest(String performedBy, String performedByName) {
    }

    // Inventory 지점 입고 요청 본문 (출고 번호는 주소로 보낸다)
    record BranchInboundRequest(String receivingWarehouseCode, String performedBy, String performedByName,
                                List<ReceivedItem> items) {
    }

    // Inventory 응답에서 필요한 필드만 읽는다 ({success, data, error})
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ReservationApiResponse(ReservationData data) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ReservationData(Long reservationId, String status) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record WarehouseListResponse(List<WarehouseRow> data) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record WarehouseRow(String code, String supplyWarehouseCode, boolean active) {
    }
}