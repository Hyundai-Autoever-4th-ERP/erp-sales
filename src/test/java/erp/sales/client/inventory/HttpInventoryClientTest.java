package erp.sales.client.inventory;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpInventoryClientTest {

    private static final String WAREHOUSES = """
            {"success": true, "data": [
              {"id": 1, "code": "WH-HQ-001", "name": "본사 창고", "type": "HQ", "address": "서울", "supplyWarehouseCode": null, "active": true},
              {"id": 2, "code": "WH-HQ-002", "name": "본사 창고 2", "type": "HQ", "address": "부산", "supplyWarehouseCode": null, "active": false},
              {"id": 3, "code": "WH-BR-001", "name": "강남 지점", "type": "BRANCH", "address": "서울", "supplyWarehouseCode": "WH-HQ-001", "active": true},
              {"id": 4, "code": "WH-BR-002", "name": "해운대 지점", "type": "BRANCH", "address": "부산", "supplyWarehouseCode": "WH-HQ-002", "active": true},
              {"id": 5, "code": "WH-BR-003", "name": "폐점 지점", "type": "BRANCH", "address": "대구", "supplyWarehouseCode": "WH-HQ-001", "active": false}
            ], "error": null}
            """;

    HttpServer server;
    HttpInventoryClient inventoryClient;
    AtomicInteger warehouseStatus = new AtomicInteger(200);
    AtomicReference<String> warehouseBody = new AtomicReference<>(WAREHOUSES);
    AtomicInteger reservationStatus = new AtomicInteger(201);
    AtomicReference<String> reservationBody = new AtomicReference<>("");
    AtomicReference<String> receivedReservation = new AtomicReference<>();
    AtomicInteger confirmStatus = new AtomicInteger(200);
    AtomicReference<String> confirmBody = new AtomicReference<>("");
    AtomicReference<String> receivedConfirmPath = new AtomicReference<>();
    AtomicReference<String> receivedConfirm = new AtomicReference<>();
    AtomicInteger cancelStatus = new AtomicInteger(200);
    AtomicReference<String> cancelBody = new AtomicReference<>("");
    AtomicReference<String> receivedCancelPath = new AtomicReference<>();
    AtomicInteger arrivalStatus = new AtomicInteger(201);
    AtomicReference<String> arrivalBody = new AtomicReference<>("");
    AtomicReference<String> receivedArrivalPath = new AtomicReference<>();
    AtomicReference<String> receivedArrival = new AtomicReference<>();

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/inventory/warehouses", exchange -> {
            respond(exchange, warehouseStatus.get(), warehouseBody.get());
        });
        server.createContext("/internal/inventory/reservations", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (exchange.getRequestURI().getPath().endsWith("/confirm")) {
                receivedConfirmPath.set(exchange.getRequestURI().getPath());
                receivedConfirm.set(body);
                respond(exchange, confirmStatus.get(), confirmBody.get());
                return;
            }
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                receivedCancelPath.set(exchange.getRequestURI().getPath());
                respond(exchange, cancelStatus.get(), cancelBody.get());
                return;
            }
            receivedReservation.set(body);
            respond(exchange, reservationStatus.get(), reservationBody.get());
        });
        server.createContext("/internal/inventory/outbounds", exchange -> {
            receivedArrivalPath.set(exchange.getRequestURI().getPath());
            receivedArrival.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, arrivalStatus.get(), arrivalBody.get());
        });
        server.start();
        inventoryClient = new HttpInventoryClient(RestClient.builder(), "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    @DisplayName("지점 창고가 공급받는 본사 창고 코드를 찾는다")
    void findSupplyWarehouseCode() {
        assertThat(inventoryClient.findSupplyWarehouseCode("WH-BR-001")).isEqualTo("WH-HQ-001");
    }

    @Test
    @DisplayName("없는 지점, 사용 중이 아닌 지점, 사용 중이 아닌 공급 창고는 409")
    void findSupplyWarehouseCode_invalid() {
        for (String branchCode : List.of("WH-BR-999", "WH-BR-003", "WH-BR-002")) {
            assertThatThrownBy(() -> inventoryClient.findSupplyWarehouseCode(branchCode))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_SUPPLY_WAREHOUSE);
        }
    }

    @Test
    @DisplayName("창고 조회가 200이 아니면 503")
    void findSupplyWarehouseCode_notOk() {
        warehouseStatus.set(500);
        warehouseBody.set("{\"success\": false}");

        assertThatThrownBy(() -> inventoryClient.findSupplyWarehouseCode("WH-BR-001"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("재고 예약 201이면 예약 ID를 돌려주고 요청서 번호를 referenceNo로 보낸다")
    void reserve_created() {
        reservationBody.set(reservationResponse(7L));

        Long reservationId = inventoryClient.reserve("SO-2026-0001", "WH-HQ-001", "HQ002",
                List.of(new ReservationItem("OIL-FLT-001", 3), new ReservationItem("AIR-FLT-002", 2)));

        assertThat(reservationId).isEqualTo(7L);
        assertThat(receivedReservation.get())
                .contains("\"referenceNo\":\"SO-2026-0001\"")
                .contains("\"warehouseCode\":\"WH-HQ-001\"")
                .contains("\"performedBy\":\"HQ002\"")
                .contains("{\"sku\":\"OIL-FLT-001\",\"quantity\":3}")
                .contains("{\"sku\":\"AIR-FLT-002\",\"quantity\":2}");
    }

    @Test
    @DisplayName("이미 예약된 번호라 200이 와도 성공으로 보고 처음 예약 ID를 돌려준다")
    void reserve_alreadyReserved() {
        reservationStatus.set(200);
        reservationBody.set(reservationResponse(7L));

        assertThat(inventoryClient.reserve("SO-2026-0001", "WH-HQ-001", "HQ002",
                List.of(new ReservationItem("OIL-FLT-001", 3)))).isEqualTo(7L);
    }

    @Test
    @DisplayName("가용 재고 부족(409 INSUFFICIENT_STOCK)은 409")
    void reserve_insufficientStock() {
        reservationStatus.set(409);
        reservationBody.set(errorResponse("INSUFFICIENT_STOCK"));

        assertThatThrownBy(() -> inventoryClient.reserve("SO-2026-0001", "WH-HQ-001", "HQ002",
                List.of(new ReservationItem("OIL-FLT-001", 3))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SALES_ORDER_INSUFFICIENT_STOCK);
    }

    @Test
    @DisplayName("같은 번호의 예약이 이미 해제(CANCELED)됐다는 200 응답은 409")
    void reserve_alreadyCanceled() {
        reservationStatus.set(200);
        reservationBody.set(reservationResponse(7L, "CANCELED"));

        assertThatThrownBy(() -> inventoryClient.reserve("SO-2026-0001", "WH-HQ-001", "HQ002",
                List.of(new ReservationItem("OIL-FLT-001", 3))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SALES_ORDER_RESERVATION_RELEASED);
    }

    @Test
    @DisplayName("예약 중(RESERVED)도 해제(CANCELED)도 아닌 상태(CONFIRMED, 상태 없음)는 결과를 모르는 것으로 보고 503")
    void reserve_unexpectedStatus() {
        reservationStatus.set(200);
        for (String body : List.of(reservationResponse(7L, "CONFIRMED"), reservationResponse(7L, null))) {
            reservationBody.set(body);

            assertThatThrownBy(() -> inventoryClient.reserve("SO-2026-0001", "WH-HQ-001", "HQ002",
                    List.of(new ReservationItem("OIL-FLT-001", 3))))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }
    }

    @Test
    @DisplayName("예약 창고 거절(400 INVALID_OUTBOUND_WAREHOUSE)은 409")
    void reserve_invalidWarehouse() {
        reservationStatus.set(400);
        reservationBody.set(errorResponse("INVALID_OUTBOUND_WAREHOUSE"));

        assertThatThrownBy(() -> inventoryClient.reserve("SO-2026-0001", "WH-HQ-002", "HQ002",
                List.of(new ReservationItem("OIL-FLT-001", 3))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_SUPPLY_WAREHOUSE);
    }

    @Test
    @DisplayName("200·201이 아닌 응답(202, 그 밖의 409, 500)은 결과를 모르는 것으로 보고 503")
    void reserve_unknownResult() {
        List<Integer> statuses = List.of(202, 409, 500);
        List<String> bodies = List.of(reservationResponse(7L), errorResponse("REFERENCE_NO_CONFLICT"), "");
        for (int i = 0; i < statuses.size(); i++) {
            reservationStatus.set(statuses.get(i));
            reservationBody.set(bodies.get(i));

            assertThatThrownBy(() -> inventoryClient.reserve("SO-2026-0001", "WH-HQ-001", "HQ002",
                    List.of(new ReservationItem("OIL-FLT-001", 3))))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }
    }

    @Test
    @DisplayName("Inventory에 연결하지 못하면 503")
    void reserve_connectionFailed() {
        server.stop(0);

        assertThatThrownBy(() -> inventoryClient.reserve("SO-2026-0001", "WH-HQ-001", "HQ002",
                List.of(new ReservationItem("OIL-FLT-001", 3))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("예약 확정 200이면 성공으로 보고 예약 ID 경로로 출고자 사번·이름을 보낸다")
    void confirmReservation() {
        confirmBody.set(reservationResponse(7L));

        inventoryClient.confirmReservation(7L, "HQ002", "박철수");

        assertThat(receivedConfirmPath.get()).isEqualTo("/internal/inventory/reservations/7/confirm");
        assertThat(receivedConfirm.get()).isEqualTo("{\"performedBy\":\"HQ002\",\"performedByName\":\"박철수\"}");
    }

    @Test
    @DisplayName("예약 없음(404), 해제된 예약·이미 쓰인 번호(409)는 409")
    void confirmReservation_invalidReservation() {
        List<Integer> statuses = List.of(404, 409, 409);
        List<String> codes = List.of("RESERVATION_NOT_FOUND", "INVALID_RESERVATION_STATUS", "REFERENCE_NO_CONFLICT");
        for (int i = 0; i < statuses.size(); i++) {
            confirmStatus.set(statuses.get(i));
            confirmBody.set(errorResponse(codes.get(i)));

            assertThatThrownBy(() -> inventoryClient.confirmReservation(7L, "HQ002", "박철수"))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.SALES_ORDER_RESERVATION_INVALID);
        }
    }

    @Test
    @DisplayName("200이 아닌 그 밖의 응답(201, 경로 없는 404, 500)은 결과를 모르는 것으로 보고 503")
    void confirmReservation_unknownResult() {
        List<Integer> statuses = List.of(201, 404, 500);
        List<String> bodies = List.of(reservationResponse(7L), "", "");
        for (int i = 0; i < statuses.size(); i++) {
            confirmStatus.set(statuses.get(i));
            confirmBody.set(bodies.get(i));

            assertThatThrownBy(() -> inventoryClient.confirmReservation(7L, "HQ002", "박철수"))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }
    }

    @Test
    @DisplayName("예약 해제 200이면 성공으로 보고 예약 ID 경로로 요청한다")
    void cancelReservation() {
        cancelBody.set(reservationResponse(7L, "CANCELED"));

        inventoryClient.cancelReservation(7L);

        assertThat(receivedCancelPath.get()).isEqualTo("/internal/inventory/reservations/7/cancel");
    }

    @Test
    @DisplayName("예약 없음(404)은 409 예약 없음, 이미 확정된 예약(409)은 409 상태 오류")
    void cancelReservation_rejected() {
        cancelStatus.set(404);
        cancelBody.set(errorResponse("RESERVATION_NOT_FOUND"));
        assertThatThrownBy(() -> inventoryClient.cancelReservation(7L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SALES_ORDER_RESERVATION_INVALID);

        cancelStatus.set(409);
        cancelBody.set(errorResponse("INVALID_RESERVATION_STATUS"));
        assertThatThrownBy(() -> inventoryClient.cancelReservation(7L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SALES_ORDER_INVALID_STATUS);
    }

    @Test
    @DisplayName("200이 아닌 그 밖의 응답(201, 코드 없는 404·409, 500)과 연결 실패는 결과를 모르는 것으로 보고 503")
    void cancelReservation_unknownResult() {
        List<Integer> statuses = List.of(201, 404, 409, 500);
        for (int status : statuses) {
            cancelStatus.set(status);
            cancelBody.set("");

            assertThatThrownBy(() -> inventoryClient.cancelReservation(7L))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }

        server.stop(0);
        assertThatThrownBy(() -> inventoryClient.cancelReservation(7L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("지점 입고 201·200이면 성공으로 보고, 요청 번호 경로로 받는 지점 창고·수령자 사번과 이름·받은 수량을 보낸다")
    void receiveAtBranch() {
        for (int status : List.of(201, 200)) {
            arrivalStatus.set(status);
            arrivalBody.set("{\"success\": true, \"data\": {}, \"error\": null}");

            inventoryClient.receiveAtBranch("SO-2026-0001", "WH-BR-001", "BR001", "이상철",
                    List.of(new ReceivedItem("OIL-FLT-001", 3), new ReceivedItem("AIR-FLT-002", 1)));

            assertThat(receivedArrivalPath.get()).isEqualTo("/internal/inventory/outbounds/SO-2026-0001/receive");
            assertThat(receivedArrival.get())
                    .contains("\"receivingWarehouseCode\":\"WH-BR-001\"")
                    .contains("\"performedBy\":\"BR001\"")
                    .contains("\"performedByName\":\"이상철\"")
                    .contains("{\"sku\":\"OIL-FLT-001\",\"receivedQuantity\":3}")
                    .contains("{\"sku\":\"AIR-FLT-002\",\"receivedQuantity\":1}");
        }
    }

    @Test
    @DisplayName("출고 기록 없음(404), 받는 창고·품목 불일치(400), 다른 내용으로 이미 반영(409)은 409")
    void receiveAtBranch_rejected() {
        List<Integer> statuses = List.of(404, 400, 400, 409);
        List<String> codes = List.of("OUTBOUND_NOT_FOUND", "INVALID_RECEIVING_WAREHOUSE", "INVALID_RECEIVED_ITEMS",
                "REFERENCE_NO_CONFLICT");
        for (int i = 0; i < statuses.size(); i++) {
            arrivalStatus.set(statuses.get(i));
            arrivalBody.set(errorResponse(codes.get(i)));

            assertThatThrownBy(() -> inventoryClient.receiveAtBranch("SO-2026-0001", "WH-BR-001", "BR001", "이상철",
                    List.of(new ReceivedItem("OIL-FLT-001", 3))))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.SALES_ORDER_ARRIVAL_REJECTED);
        }
    }

    @Test
    @DisplayName("200·201이 아닌 그 밖의 응답(202, 코드 없는 404, 500)과 연결 실패는 결과를 모르는 것으로 보고 503")
    void receiveAtBranch_unknownResult() {
        List<Integer> statuses = List.of(202, 404, 500);
        for (int status : statuses) {
            arrivalStatus.set(status);
            arrivalBody.set("");

            assertThatThrownBy(() -> inventoryClient.receiveAtBranch("SO-2026-0001", "WH-BR-001", "BR001", "이상철",
                    List.of(new ReceivedItem("OIL-FLT-001", 3))))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
        }

        server.stop(0);
        assertThatThrownBy(() -> inventoryClient.receiveAtBranch("SO-2026-0001", "WH-BR-001", "BR001", "이상철",
                List.of(new ReceivedItem("OIL-FLT-001", 3))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    private static String reservationResponse(Long reservationId) {
        return reservationResponse(reservationId, "RESERVED");
    }

    private static String reservationResponse(Long reservationId, String status) {
        String statusJson = status == null ? "null" : "\"" + status + "\"";
        return """
                {"success": true, "data": {"reservationId": %d, "referenceNo": "SO-2026-0001", "warehouseCode": "WH-HQ-001",
                  "status": %s, "items": [{"sku": "OIL-FLT-001", "quantity": 3}]}, "error": null}
                """.formatted(reservationId, statusJson);
    }

    private static String errorResponse(String code) {
        return """
                {"success": false, "data": null, "error": {"code": "%s", "message": "거절"}}
                """.formatted(code);
    }
}