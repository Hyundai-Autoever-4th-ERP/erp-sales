package erp.sales.salesorder;

import erp.sales.client.inventory.InventoryClient;
import erp.sales.client.inventory.ReceivedItem;
import erp.sales.client.inventory.ReservationItem;
import erp.sales.client.item.ItemClient;
import erp.sales.client.item.ItemInfo;
import erp.sales.common.auth.AuthUser;
import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import erp.sales.salesorder.dto.response.SalesOrderListResponse;
import erp.sales.salesorder.dto.response.StatusCounts;
import org.springframework.data.domain.Page;
import erp.sales.salesorder.dto.request.SalesOrderCreateRequest;
import erp.sales.salesorder.dto.request.SalesOrderLineRequest;
import erp.sales.salesorder.dto.request.SalesOrderReceiveItemRequest;
import erp.sales.salesorder.dto.request.SalesOrderReceiveRequest;
import erp.sales.salesorder.dto.request.SalesOrderSearchCondition;
import erp.sales.salesorder.dto.request.SalesOrderUpdateRequest;
import erp.sales.salesorder.dto.response.SalesOrderDetailResponse;
import erp.sales.salesorder.dto.response.SalesOrderKpiResponse;
import erp.sales.salesorder.dto.response.SalesOrderSummaryResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class SalesOrderService {

    // 업무 기준 시간대
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");

    // 요청 번호 형식 (SO-연도-순번, 순번은 최소 4자리로 앞을 0으로 채움. 예: SO-2026-0001, SO-2026-10000)
    private static final String SO_NUMBER_FORMAT = "SO-%d-%04d";

    // 요청 번호 UNIQUE 제약 이름(schema.sql)과 PostgreSQL의 UNIQUE 위반 코드
    private static final String SO_NUMBER_UNIQUE = "sales_orders_so_number_key";
    private static final String UNIQUE_VIOLATION = "23505";

    // 목록 정렬을 허용하는 필드 → 엔티티 경로 (그 외 필드는 400)
    private static final Map<String, String> SORT_PROPERTIES = Map.of(
            "requestedAt", "requestedAt",
            "requestedDeliveryDate", "requestedDeliveryDate",
            "totalQuantity", "totalQuantity",
            "totalAmount", "totalAmount");

    // 정렬 필드 중 값이 비어 있을 수 있는 필드 (단위가 섞인 요청서의 총 수량)
    private static final String NULLABLE_SORT_PROPERTY = "totalQuantity";

    // 정렬 값이 같을 때 순서를 고정하는 기준 (요청 번호는 문자열이라 9999와 10000의 순서가 뒤집혀서 id를 쓴다)
    private static final String TIE_BREAKER = "id";

    // 상태를 고르지 않았을 때 목록에 보이는 상태 (거절은 직접 골랐을 때만, 이슈 #6)
    // 새 상태가 생기면 기본 목록에 넣을지 여기서 정한다
    // 작성 중(DRAFT)·취소(CANCELLED)도 직접 골랐을 때만 (이슈 #11)
    private static final List<SalesOrderStatus> DEFAULT_STATUSES = List.of(
            SalesOrderStatus.REQUESTED, SalesOrderStatus.APPROVING, SalesOrderStatus.APPROVED,
            SalesOrderStatus.SHIPPED, SalesOrderStatus.RECEIVED);

    // 목록 페이지 크기 (화면 SO-01·SO-04 선택지)
    private static final Set<Integer> PAGE_SIZES = Set.of(10, 20, 50);

    // 요청일 기간: 생략하면 최근 90일, 최대 365일 (목록·KPI 공통)
    private static final int DEFAULT_PERIOD_DAYS = 90;
    private static final int MAX_PERIOD_DAYS = 365;

    // 생성자 주입
    private final SalesOrderRepository salesOrderRepository;
    private final ItemClient itemClient;
    private final InventoryClient inventoryClient;
    // 현재 시각 (테스트에서 날짜를 고정할 수 있게 주입받는다)
    private final Clock clock;
    // 요청서 버전을 바로 올리는 잠금에 쓴다 (수정·제출·취소 응답에 새 버전을 담기 위해)
    private final EntityManager entityManager;
    // 승인을 여러 트랜잭션으로 나눠 실행할 때 쓴다 (Inventory 호출을 트랜잭션 밖에서 하기 위해)
    private final PlatformTransactionManager transactionManager;

    // 요청서 작성: 바로 REQUESTED로 저장하고, 품목의 부품명·단가는 지금 Item 값을 복사한다
    // 요청 지점·요청자는 로그인 사용자에서 정한다 (지점 코드가 없는 지점 계정이면 403)
    @Transactional
    public SalesOrderDetailResponse createSalesOrder(SalesOrderCreateRequest request, AuthUser user) {
        return create(SalesOrderStatus.REQUESTED, request, user);
    }

    // 임시저장: DRAFT로 저장한다 (검사·부품 스냅샷·요청 번호는 작성과 같다)
    @Transactional
    public SalesOrderDetailResponse createDraft(SalesOrderCreateRequest request, AuthUser user) {
        return create(SalesOrderStatus.DRAFT, request, user);
    }

    // 목록 조회 (SO-01 본사·SO-04 지점). 지점 사용자는 자기 지점만, 본사는 지점 코드로 거를 수 있다
    public SalesOrderListResponse getSalesOrders(SalesOrderSearchCondition condition,
                                                 Pageable pageable, AuthUser user) {
        String scope = branchScope(user);
        String branchCode = scope != null ? scope : blankToNull(condition.branchCode());
        // 임시저장(DRAFT)은 지점 사용자에게만 보인다 (본사는 status=DRAFT로 골라도 나오지 않는다)
        boolean includeDraft = scope != null;

        // 페이지 크기·정렬 검사
        if (!PAGE_SIZES.contains(pageable.getPageSize())) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        Pageable sortedPageable = PageRequest.of(
                pageable.getPageNumber(), pageable.getPageSize(), toSort(pageable.getSort()));

        LocalDate today = today();
        RequestedPeriod period = resolvePeriod(condition.from(), condition.to(), today);
        String pattern = toPattern(condition.keyword());

        Page<SalesOrderSummaryResponse> page = salesOrderRepository.search(branchCode, includeDraft,
                toStatuses(condition.statuses()), period.start(), period.end(), condition.delayed(), today,
                pattern, sortedPageable);
        // 상태 탭 건수는 같은 조건에서 상태만 빼고 센다
        StatusCounts statusCounts = StatusCounts.from(salesOrderRepository.countByStatus(branchCode, includeDraft,
                period.start(), period.end(), condition.delayed(), today, pattern));

        return SalesOrderListResponse.of(page, statusCounts);
    }

    // 상세 조회 (SO-02). 지점 사용자가 다른 지점 요청서를 보면 없는 것과 같게 404
    public SalesOrderDetailResponse getSalesOrder(String soNumber, AuthUser user) {
        String scope = branchScope(user);
        SalesOrder salesOrder = salesOrderRepository.findDetailBySoNumber(soNumber)
                .filter(order -> scope == null || scope.equals(order.getBranchCode()))
                // 임시저장(DRAFT)은 지점 사용자에게만 보인다 (본사에는 없는 것과 같게 404)
                .filter(order -> scope != null || order.getStatus() != SalesOrderStatus.DRAFT)
                .orElseThrow(() -> new BusinessException(ErrorCode.SALES_ORDER_NOT_FOUND));
        return SalesOrderDetailResponse.from(salesOrder);
    }

    // KPI 요약 (SO-01·SO-04 상단 카드). 지점 사용자는 자기 지점만, 요청일 기간은 목록과 같은 규칙
    // (카드를 눌러 여는 목록과 건수가 같도록)
    public SalesOrderKpiResponse getKpi(LocalDate from, LocalDate to, AuthUser user) {
        String scope = branchScope(user);
        LocalDate today = today();
        RequestedPeriod period = resolvePeriod(from, to, today);
        return salesOrderRepository.summarize(scope, period.start(), period.end(), today);
    }

    // 초안 수정: 보낸 값만 바꾸고, 품목을 보내면 통째로 바꾼다
    // 이미 있던 SKU는 처음 저장한 부품명·단위·단가를 그대로 쓰고, 새 SKU만 지금 Item 값을 복사한다
    @Transactional
    public SalesOrderDetailResponse updateDraft(String soNumber, SalesOrderUpdateRequest request, AuthUser user) {
        // 바꿀 값이 하나도 없으면 400
        if (!request.hasChanges()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }

        // 도착 희망일을 바꾼다면 오늘 ~ 60일 이후, 품목을 바꾼다면 같은 SKU가 두 줄이면 400 (부품 조회 전에)
        LocalDateTime now = LocalDateTime.now(clock.withZone(BUSINESS_ZONE));
        if (request.requestedDeliveryDate() != null) {
            SalesOrder.validateDeliveryDate(now, request.requestedDeliveryDate());
        }
        if (request.lines() != null) {
            validateUniqueSkus(request.lines());
        }

        SalesOrder salesOrder = findForUpdate(soNumber, request.version(), user);

        // Item을 부르기 전에 상태부터 확인한다 (제출된 요청서에 없는 SKU를 보내도 404가 아니라 409가 나오게)
        if (salesOrder.getStatus() != SalesOrderStatus.DRAFT) {
            throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
        }

        List<RequestLine> requestLines = request.lines() == null ? null : toRevisedLines(salesOrder, request.lines());
        salesOrder.revise(
                request.requestedDeliveryDate(),
                toNote(request.note(), salesOrder.getNote()),
                requestLines,
                now);
        // 바뀐 내용과 버전을 바로 DB에 반영해서 응답에 새 버전을 담는다
        salesOrderRepository.flush();
        return SalesOrderDetailResponse.from(salesOrder);
    }

    // 제출: DRAFT → REQUESTED (요청 시각은 제출 시각)
    @Transactional
    public SalesOrderDetailResponse submitSalesOrder(String soNumber, Long version, AuthUser user) {
        SalesOrder salesOrder = findForUpdate(soNumber, version, user);
        salesOrder.submit(LocalDateTime.now(clock.withZone(BUSINESS_ZONE)));
        salesOrderRepository.flush();
        return SalesOrderDetailResponse.from(salesOrder);
    }

    // 취소: DRAFT·REQUESTED → CANCELLED (취소자는 로그인 사용자, 취소 시각은 지금, 사유는 요청에서)
    @Transactional
    public SalesOrderDetailResponse cancelSalesOrder(String soNumber, Long version, String reason, AuthUser user) {
        SalesOrder salesOrder = findForUpdate(soNumber, version, user);
        salesOrder.cancel(user.employeeNumber(), user.name(), LocalDateTime.now(clock.withZone(BUSINESS_ZONE)), reason);
        salesOrderRepository.flush();
        return SalesOrderDetailResponse.from(salesOrder);
    }

    // 승인: REQUESTED → APPROVING → APPROVED (승인자는 로그인 사용자, 승인 시각은 지금)
    // Inventory 재고 예약을 DB 트랜잭션 밖에서 부르려고 단계마다 트랜잭션을 나눈다
    // 예약 결과를 모르면(503) APPROVING으로 남겨 지점 취소·반려를 막고, 다시 승인하면 같은 요청 번호로 예약한다
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public SalesOrderDetailResponse approveSalesOrder(String soNumber, AuthUser user) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // 0. 상태를 확인한다 (승인 대기·승인 처리 중이 아니면 Inventory를 부르기 전에 409)
        //    승인 대기면 재고를 잡을 지점의 공급 본사 창고를 찾고, 승인 처리 중이면 처음 정한 창고를 그대로 쓴다
        // 창고 확인 중에는 주문을 잠그지 않는다. 상태 변경 직전에 잠금을 얻고 다시 검사한다.
        SalesOrder preview = salesOrderRepository.findBySoNumber(soNumber)
                .filter(order -> order.getStatus() != SalesOrderStatus.DRAFT)
                .orElseThrow(() -> new BusinessException(ErrorCode.SALES_ORDER_NOT_FOUND));
        String supplyWarehouseCode = switch (preview.getStatus()) {
            case REQUESTED -> inventoryClient.findSupplyWarehouseCode(preview.getBranchCode());
            case APPROVING -> null;
            default -> throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
        };

        // 1. 승인 처리 중으로 바꾸고 결과를 기다리는 시도를 하나 늘린 뒤, Inventory에 보낼 내용을 꺼내 둔다
        ApprovingAttempt attempt = transaction.execute(status -> {
            SalesOrder salesOrder = findForReview(soNumber);
            // 0단계 뒤에 다른 승인 시도가 예약 거절로 승인 대기로 되돌렸으면, 창고를 찾지 않았으므로 다시 승인하게 한다
            if (salesOrder.getStatus() == SalesOrderStatus.REQUESTED && supplyWarehouseCode == null) {
                throw new BusinessException(ErrorCode.CONCURRENT_MODIFICATION);
            }
            salesOrder.startApproving(supplyWarehouseCode);
            salesOrderRepository.flush();
            return new ApprovingAttempt(salesOrder.getFromWarehouseCode(), toReservationItems(salesOrder));
        });

        // 2. 재고 예약 (요청 번호를 예약 번호로 보내므로 다시 요청해도 Inventory는 한 번만 잡는다)
        Long reservationId;
        try {
            reservationId = inventoryClient.reserve(soNumber, attempt.fromWarehouseCode(), user.employeeNumber(),
                    attempt.items());
        } catch (RuntimeException e) {
            // 거절(재고 부족·창고 사용 중지·해제된 예약)은 이번 요청이 처리된 그 순간 재고가 잡혀 있지 않았다는 뜻일 뿐이다
            // 아직 결과를 기다리는 다른 시도나 결과를 모르고 끝난 시도의 요청이 나중에 재고를 잡을 수 있으므로,
            // 그런 시도가 하나도 없을 때만 승인 대기로 되돌린다 (요청서가 시도 기록으로 판단)
            // 그 밖의 실패(503 등)는 재고가 이미 잡혔을 수 있으므로 결과를 모르는 시도로 남긴다
            if (e instanceof BusinessException rejected && isRejectedByInventory(rejected)) {
                boolean released = rejected.getErrorCode() == ErrorCode.SALES_ORDER_RESERVATION_RELEASED;
                SalesOrderStatus after = transaction.execute(status -> {
                    SalesOrder salesOrder = findForReview(soNumber);
                    salesOrder.finishApprovalRejected(released);
                    return salesOrder.getStatus();
                });
                // 거절됐지만 다른 시도 때문에 되돌리지 못했으면, 승인 처리 중으로 남았다는 것을 따로 알린다
                if (after == SalesOrderStatus.APPROVING) {
                    throw new BusinessException(ErrorCode.SALES_ORDER_STILL_APPROVING);
                }
            } else {
                transaction.executeWithoutResult(status -> findForReview(soNumber).finishApprovalUnknown());
            }
            throw e;
        }

        // 3. 승인 완료
        //    예약 성공은 어느 시도의 것이든 이 요청 번호의 재고가 잡혔다는 뜻이므로 그대로 반영하고,
        //    다른 시도가 먼저 승인했으면 승인된 상세를 돌려준다
        return transaction.execute(status -> {
            SalesOrder salesOrder = findForReview(soNumber);
            if (salesOrder.getStatus() != SalesOrderStatus.APPROVED) {
                salesOrder.approve(reservationId, user.employeeNumber(), user.name(),
                        LocalDateTime.now(clock.withZone(BUSINESS_ZONE)));
                salesOrderRepository.flush();
            }
            return SalesOrderDetailResponse.from(salesOrder);
        });
    }

    // 출고: APPROVED → SHIPPED
    // 승인할 때 잡은 재고 예약을 Inventory에서 확정해 본사 창고 재고를 실제로 뺀다
    // 확정 결과를 모르고 끝나 다른 직원이 다시 출고해도 두 서비스의 출고자가 같도록,
    // 처음 출고를 누른 사람·시각을 먼저 저장하고 Inventory에는 매번 그 사람으로 확정을 요청한다
    // 출고 대기에서는 출고 말고 갈 상태가 없어 중간 상태 없이 APPROVED로 두고 다시 출고하면 된다
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public SalesOrderDetailResponse shipSalesOrder(String soNumber, Long version, ShippingInfo shipping, AuthUser user) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // 1. 처음 출고하는 사람·시각을 저장하고, Inventory에 보낼 예약 ID와 출고자를 꺼내 둔다
        ShippingAttempt attempt = transaction.execute(status -> {
            SalesOrder salesOrder = findForReview(soNumber);
            // 이미 출고를 시작한 요청서는 그때 버전이 올라가 있으므로, 다시 출고할 때는 처음 누른 화면의 버전(현재 - 1)과 현재 버전만 받는다
            if (!isRetryVersionAccepted(salesOrder.getVersion(), salesOrder.isShippingStarted(), version)) {
                throw new BusinessException(ErrorCode.CONCURRENT_MODIFICATION);
            }

            // Inventory를 부르기 전에 상태와 예약부터 확인한다
            // (재고 예약을 도입하기 전에 승인된 요청서는 예약 ID가 없어 출고할 수 없다)
            if (salesOrder.getStatus() != SalesOrderStatus.APPROVED) {
                throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
            }
            if (salesOrder.getReservationId() == null) {
                throw new BusinessException(ErrorCode.SALES_ORDER_RESERVATION_INVALID);
            }

            salesOrder.startShipping(user.employeeNumber(), user.name(), LocalDateTime.now(clock.withZone(BUSINESS_ZONE)),
                    shipping);
            salesOrderRepository.flush();
            return new ShippingAttempt(salesOrder.getReservationId(), salesOrder.getShippedBy(),
                    salesOrder.getShippedByName());
        });

        // 2. 재고 확정 (이미 확정된 예약이면 Inventory는 다시 빼지 않고 성공을 돌려준다)
        //    실패하면 APPROVED로 남고, 다시 출고하면 처음 출고자로 확정을 요청한다
        try {
            inventoryClient.confirmReservation(attempt.reservationId(), attempt.shippedBy(), attempt.shippedByName());
        } catch (RuntimeException e) {
            // Inventory가 거절했으면(예약이 없거나 확정할 수 없음) 결과가 분명하므로 그대로 돌려준다
            if (e instanceof BusinessException rejected
                    && rejected.getErrorCode() == ErrorCode.SALES_ORDER_RESERVATION_INVALID) {
                throw e;
            }
            // 결과를 모르고 끝났어도(503) 응답을 기다리는 사이 다른 직원의 출고가 끝났을 수 있으므로 다시 읽는다
            // 이미 출고됐으면 출고된 상세를 돌려주고, 아직 출고 대기면 결과를 모르는 그대로 오류를 돌려준다
            SalesOrderDetailResponse alreadyShipped = transaction.execute(status -> {
                SalesOrder salesOrder = findForReview(soNumber);
                return salesOrder.getStatus() == SalesOrderStatus.SHIPPED
                        || salesOrder.getStatus() == SalesOrderStatus.RECEIVED
                        ? SalesOrderDetailResponse.from(salesOrder)
                        : null;
            });
            if (alreadyShipped != null) {
                return alreadyShipped;
            }
            throw e;
        }

        // 3. 출고 완료 (다른 시도가 먼저 출고했으면 출고된 상세를 돌려준다)
        return transaction.execute(status -> {
            SalesOrder salesOrder = findForReview(soNumber);
            if (salesOrder.getStatus() != SalesOrderStatus.SHIPPED) {
                salesOrder.ship();
                salesOrderRepository.flush();
            }
            return SalesOrderDetailResponse.from(salesOrder);
        });
    }

    // 본사 취소: APPROVED → CANCELLED (관리자·본사 매니저)
    // 승인할 때 잡은 재고 예약을 Inventory에서 해제한다 (재고 예약 도입 전에 승인돼 예약이 없으면 부르지 않는다)
    // 해제 결과를 모르고 끝나 다른 직원이 다시 취소해도 같은 취소 기록이 남도록, 처음 취소를 누른 사람·시각·사유를 먼저 저장한다
    // 해제 결과를 모르면(503) APPROVED로 두고 출고를 막는다, 다시 취소하면 처음 취소자로 끝낸다
    // Inventory에 예약이 없으면 잡혀 있는 재고도 없으므로 해제 없이 취소를 끝낸다
    // 예약이 이미 확정됐으면(출고에 쓰임) 취소할 수 없으므로 시작 기록을 지운다
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public SalesOrderDetailResponse hqCancelSalesOrder(String soNumber, Long version, String reason, AuthUser user) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // 1. 처음 취소하는 사람·시각·사유를 저장하고, Inventory에 보낼 예약 ID를 꺼내 둔다
        HqCancelAttempt attempt = transaction.execute(status -> {
            SalesOrder salesOrder = findForReview(soNumber);
            // 이미 본사 취소를 시작한 요청서는 그때 버전이 올라가 있으므로, 다시 취소할 때는 처음 누른 화면의 버전(현재 - 1)과 현재 버전만 받는다
            if (!isRetryVersionAccepted(salesOrder.getVersion(), salesOrder.isHqCancelStarted(), version)) {
                throw new BusinessException(ErrorCode.CONCURRENT_MODIFICATION);
            }
            salesOrder.startHqCancel(user.employeeNumber(), user.name(), LocalDateTime.now(clock.withZone(BUSINESS_ZONE)),
                    reason);
            salesOrderRepository.flush();
            return new HqCancelAttempt(salesOrder.getReservationId());
        });

        // 2. 예약 해제 (이미 해제된 예약이면 Inventory는 다시 풀지 않고 성공을 돌려준다)
        if (attempt.reservationId() != null) {
            try {
                inventoryClient.cancelReservation(attempt.reservationId());
            } catch (RuntimeException e) {
                ErrorCode errorCode = e instanceof BusinessException business ? business.getErrorCode() : null;
                // Inventory에 예약이 없으면(404) 잡혀 있는 재고도 없으므로, 예약이 없는 요청서처럼 해제 없이 3단계로 넘어가 취소를 끝낸다
                if (errorCode != ErrorCode.SALES_ORDER_RESERVATION_INVALID) {
                    // 예약이 이미 확정됐으면(출고에 쓰임) 결과가 분명하므로 시작 기록을 지우고 그대로 돌려준다 (다시 출고하면 출고가 끝난다)
                    // 그사이 다른 시도가 취소를 끝냈으면 그대로 둔다
                    if (errorCode == ErrorCode.SALES_ORDER_INVALID_STATUS) {
                        transaction.executeWithoutResult(status -> {
                            SalesOrder salesOrder = findForReview(soNumber);
                            if (salesOrder.getStatus() == SalesOrderStatus.APPROVED && salesOrder.isHqCancelStarted()) {
                                salesOrder.abortHqCancel();
                                salesOrderRepository.flush();
                            }
                        });
                        throw e;
                    }
                    // 결과를 모르고 끝났어도(503) 응답을 기다리는 사이 다른 직원의 취소가 끝났을 수 있으므로 다시 읽는다
                    // 이미 취소됐으면 취소된 상세를 돌려주고, 아직 출고 대기면 결과를 모르는 그대로 오류를 돌려준다
                    SalesOrderDetailResponse alreadyCancelled = transaction.execute(status -> {
                        SalesOrder salesOrder = findForReview(soNumber);
                        return salesOrder.getStatus() == SalesOrderStatus.CANCELLED
                                ? SalesOrderDetailResponse.from(salesOrder)
                                : null;
                    });
                    if (alreadyCancelled != null) {
                        return alreadyCancelled;
                    }
                    throw e;
                }
            }
        }

        // 3. 취소 완료 (다른 시도가 먼저 취소했으면 취소된 상세를 돌려준다)
        return transaction.execute(status -> {
            SalesOrder salesOrder = findForReview(soNumber);
            if (salesOrder.getStatus() != SalesOrderStatus.CANCELLED) {
                salesOrder.hqCancel();
                salesOrderRepository.flush();
            }
            return SalesOrderDetailResponse.from(salesOrder);
        });
    }

    // 도착 확인: SHIPPED → RECEIVED (지점 사용자, 자기 지점 요청서만)
    // 출고된 물품이 지점에 도착하면 Inventory에서 지점 창고 재고를 늘린다 (품목별 도착 수량만큼)
    // 지점 재고 반영 결과를 모르고 끝나 다른 직원이 다시 확인해도 두 서비스의 수령자가 같도록,
    // 처음 도착 확인을 누른 사람·시각을 먼저 저장하고 Inventory에는 매번 그 사람으로 지점 입고를 요청한다
    // 배송 중에는 도착 확인 말고 갈 상태가 없어 중간 상태 없이 SHIPPED로 두고 다시 확인하면 된다
    // 지점 입고가 거절되면 반영되지 않은 것이므로 시작 기록을 지워 도착 수량을 다시 입력하게 한다
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public SalesOrderDetailResponse receiveSalesOrder(String soNumber, SalesOrderReceiveRequest request, AuthUser user) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        Long version = request.version();
        // 같은 SKU가 두 줄이면 400 (요청서를 읽기 전에)
        ArrivalCheck arrival = toArrivalCheck(request);

        // 1. 처음 도착 확인한 사람·시각을 저장하고, Inventory에 보낼 지점 창고·수령자·품목을 꺼내 둔다
        ReceivingAttempt attempt = transaction.execute(status -> {
            SalesOrder salesOrder = findForArrival(soNumber, user);
            // 이미 도착 확인을 시작한 요청서는 그때 버전이 올라가 있으므로, 다시 확인할 때는 처음 누른 화면의 버전(현재 - 1)과 현재 버전만 받는다
            if (!isRetryVersionAccepted(salesOrder.getVersion(), salesOrder.isReceivingStarted(), version)) {
                throw new BusinessException(ErrorCode.CONCURRENT_MODIFICATION);
            }
            // Inventory를 부르기 전에 상태부터 확인한다
            if (salesOrder.getStatus() != SalesOrderStatus.SHIPPED) {
                throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
            }

            salesOrder.startReceiving(user.employeeNumber(), user.name(),
                    LocalDateTime.now(clock.withZone(BUSINESS_ZONE)), arrival);
            salesOrderRepository.flush();
            return new ReceivingAttempt(salesOrder.getBranchCode(), salesOrder.getReceivedBy(),
                    salesOrder.getReceivedByName(), salesOrder.getReceivedAt(), toReceivedItems(salesOrder));
        });

        // 2. 지점 입고 (요청 번호가 출고 번호이고, 같은 내용으로 다시 요청하면 Inventory는 다시 늘리지 않는다)
        //    결과를 모르면(503) SHIPPED로 남고 다시 확인하면 처음 수령자로 지점 입고를 요청한다, 거절되면 시작 기록을 지운다
        try {
            inventoryClient.receiveAtBranch(soNumber, attempt.branchCode(), attempt.receivedBy(), attempt.receivedByName(),
                    attempt.items());
        } catch (RuntimeException e) {
            // Inventory가 거절했으면(출고 기록과 맞지 않음) 결과가 분명하므로 그대로 돌려준다
            if (e instanceof BusinessException rejected
                    && rejected.getErrorCode() == ErrorCode.SALES_ORDER_ARRIVAL_REJECTED) {
                // 이 내용으로는 지점 재고에 반영되지 않으므로, 시작 기록을 지워 도착 수량을 다시 입력할 수 있게 한다
                // 그사이 다른 시도가 도착을 끝냈으면 그대로 둔다
                transaction.executeWithoutResult(status -> {
                    SalesOrder salesOrder = findForArrival(soNumber, user);
                    if (salesOrder.getStatus() == SalesOrderStatus.SHIPPED && salesOrder.isReceivingStarted()) {
                        salesOrder.cancelReceiving();
                        salesOrderRepository.flush();
                    }
                });
                throw e;
            }
            // 결과를 모르고 끝났어도(503) 응답을 기다리는 사이 다른 직원의 도착 확인이 끝났을 수 있으므로 다시 읽는다
            // 이미 도착했으면 도착한 상세를 돌려주고, 아직 배송 중이면 결과를 모르는 그대로 오류를 돌려준다
            SalesOrderDetailResponse alreadyReceived = transaction.execute(status -> {
                SalesOrder salesOrder = findForArrival(soNumber, user);
                return salesOrder.getStatus() == SalesOrderStatus.RECEIVED
                        ? SalesOrderDetailResponse.from(salesOrder)
                        : null;
            });
            if (alreadyReceived != null) {
                return alreadyReceived;
            }
            throw e;
        }

        // 3. 도착 완료 (다른 시도가 먼저 끝냈으면 도착한 상세를 돌려준다)
        return transaction.execute(status -> {
            SalesOrder salesOrder = findForArrival(soNumber, user);
            if (salesOrder.getStatus() != SalesOrderStatus.RECEIVED) {
                // 지점 재고에는 이 시도의 내용이 반영됐으므로, 그사이 다른 시도의 거절로 시작 기록이 지워졌어도 이 값으로 남긴다
                salesOrder.recordAcceptedArrival(attempt.receivedBy(), attempt.receivedByName(), attempt.receivedAt(),
                        arrival);
                salesOrder.receive();
                salesOrderRepository.flush();
            }
            return SalesOrderDetailResponse.from(salesOrder);
        });
    }

    // 반려: REQUESTED → REJECTED (반려자는 로그인 사용자, 반려 시각은 지금, 사유는 요청에서)
    @Transactional
    public SalesOrderDetailResponse rejectSalesOrder(String soNumber, String reason, AuthUser user) {
        SalesOrder salesOrder = findForReview(soNumber);
        salesOrder.reject(user.employeeNumber(), user.name(), LocalDateTime.now(clock.withZone(BUSINESS_ZONE)), reason);
        salesOrderRepository.flush();
        return SalesOrderDetailResponse.from(salesOrder);
    }

    // 작성·임시저장 공통: 검사 → 부품 스냅샷 → 저장 (요청 번호가 겹치면 409)
    private SalesOrderDetailResponse create(SalesOrderStatus status, SalesOrderCreateRequest request, AuthUser user) {
        // 요청 지점: 지점 코드가 없는 지점 계정이면 403 (빈 지점 코드로 저장되지 않게, 검사·부품 조회 전에)
        // 작성·임시저장은 지점 역할만 호출할 수 있어서(@RequireRoles) 여기서는 항상 지점 코드가 나온다
        String branchCode = branchScope(user);

        // 같은 SKU가 두 줄이면 400 (부품 조회 전에)
        validateUniqueSkus(request.lines());

        // 도착 희망일이 오늘 ~ 60일 이후가 아니면 400 (부품 조회 전에)
        LocalDateTime now = LocalDateTime.now(clock.withZone(BUSINESS_ZONE));
        SalesOrder.validateDeliveryDate(now, request.requestedDeliveryDate());

        // 부품: 지금 이름·단가를 가져와 스냅샷으로 쓴다 (없으면 404, 거래 중단이면 409)
        List<RequestLine> requestLines = toRequestLines(request.lines());

        String soNumber = nextSoNumber(now.getYear());
        SalesOrder salesOrder = status == SalesOrderStatus.DRAFT
                ? SalesOrder.draft(soNumber, branchCode, request.note(), user.employeeNumber(), user.name(),
                now, request.requestedDeliveryDate(), requestLines)
                : SalesOrder.request(soNumber, branchCode, request.note(), user.employeeNumber(), user.name(),
                now, request.requestedDeliveryDate(), requestLines);

        try {
            // 바로 INSERT를 실행해서 요청 번호 UNIQUE 위반을 이 자리에서 잡는다
            salesOrderRepository.saveAndFlush(salesOrder);
        } catch (DataIntegrityViolationException e) {
            // 동시에 작성되어 같은 번호를 받은 경우 → DB UNIQUE 제약이 막음 → 409 (다시 요청하면 다음 번호를 받는다)
            if (isSoNumberConflict(e)) {
                throw new BusinessException(ErrorCode.SALES_ORDER_NUMBER_CONFLICT);
            }
            throw e;
        }
        return SalesOrderDetailResponse.from(salesOrder);
    }

    // 수정·제출·취소할 요청서 (지점 사용자는 자기 지점 요청서만, 다른 지점이면 없는 것과 같게 404)
    // 행을 잠근 뒤 화면을 열 때 받은 버전과 비교하고, 다르면 그 사이 다른 사람이 바꾼 것이므로 409
    // 같으면 버전을 바로 올려 둔다 (품목만 바뀌고 헤더 값이 그대로여도 다음 비교에서 바뀐 것을 알 수 있게)
    private SalesOrder findForUpdate(String soNumber, Long version, AuthUser user) {
        String scope = branchScope(user);
        SalesOrder salesOrder = salesOrderRepository.findForUpdateBySoNumber(soNumber)
                .filter(order -> scope == null || scope.equals(order.getBranchCode()))
                .orElseThrow(() -> new BusinessException(ErrorCode.SALES_ORDER_NOT_FOUND));
        if (!salesOrder.getVersion().equals(version)) {
            throw new BusinessException(ErrorCode.CONCURRENT_MODIFICATION);
        }
        entityManager.lock(salesOrder, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        return salesOrder;
    }

    // Inventory가 예약을 확실히 거절했는지 (재고 부족, 창고 사용 중지, 이미 해제된 예약 → 재고가 잡히지 않았다)
    private boolean isRejectedByInventory(BusinessException e) {
        return e.getErrorCode() == ErrorCode.SALES_ORDER_INSUFFICIENT_STOCK
                || e.getErrorCode() == ErrorCode.INVALID_SUPPLY_WAREHOUSE
                || e.getErrorCode() == ErrorCode.SALES_ORDER_RESERVATION_RELEASED;
    }

    // 요청서 품목 → Inventory 예약 품목 (부품 코드, 수량)
    private List<ReservationItem> toReservationItems(SalesOrder salesOrder) {
        return salesOrder.getLines().stream()
                .map(line -> new ReservationItem(line.getSku(), line.getQuantity()))
                .toList();
    }

    // 도착 확인할 요청서 (지점 사용자는 자기 지점 요청서만, 다른 지점이면 404)
    // 행을 잠가서 같은 요청서에 도착 확인이 동시에 들어오면 앞 요청이 끝날 때까지 기다리게 한다
    // 화면 버전 비교는 도착 확인을 시작했는지에 따라 서비스에서 한다
    private SalesOrder findForArrival(String soNumber, AuthUser user) {
        String scope = branchScope(user);
        return salesOrderRepository.findForUpdateBySoNumber(soNumber)
                .filter(order -> scope == null || scope.equals(order.getBranchCode()))
                .orElseThrow(() -> new BusinessException(ErrorCode.SALES_ORDER_NOT_FOUND));
    }

    // 요청서 품목 → Inventory 지점 입고 품목 (처음 도착 확인할 때 남긴 품목별 도착 수량)
    private List<ReceivedItem> toReceivedItems(SalesOrder salesOrder) {
        return salesOrder.getLines().stream()
                .map(line -> new ReceivedItem(line.getSku(), line.getReceivedQuantity()))
                .toList();
    }

    // 출고·도착 확인 요청의 화면 버전을 받을 수 있는지
    // 시작 전: 지금 버전과 같아야 한다
    // 시작한 뒤: 시작할 때 버전이 한 번 올라가고, 다시 시도해도 바뀌는 값이 없어 그대로다
    //   그래서 처음 누른 화면의 버전(지금 - 1)과 새로고침한 화면의 버전(지금)만 받고, 그 밖의 값은 409
    private boolean isRetryVersionAccepted(long current, boolean started, Long version) {
        if (!started) {
            return version == current;
        }
        return version == current || version == current - 1;
    }

    // 도착 확인 요청 → 도메인이 쓰는 검수 내용 (같은 SKU가 두 줄이면 400)
    private ArrivalCheck toArrivalCheck(SalesOrderReceiveRequest request) {
        Map<String, Integer> receivedQuantities = new HashMap<>();
        for (SalesOrderReceiveItemRequest item : request.items()) {
            if (receivedQuantities.put(item.sku(), item.receivedQuantity()) != null) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST);
            }
        }
        return new ArrivalCheck(receivedQuantities, request.discrepancyReason(), request.memo());
    }

    // 승인·반려할 요청서 (본사 전용이라 지점 범위는 보지 않고, 임시저장은 본사에 없는 것과 같게 404)
    // 행을 잠가서 같은 요청서에 승인·반려·지점 취소가 동시에 들어오면 앞 요청이 끝날 때까지 기다리게 한다
    // REQUESTED 요청서는 내용이 바뀌지 않으므로 화면의 버전은 비교하지 않는다
    private SalesOrder findForReview(String soNumber) {
        return salesOrderRepository.findForUpdateBySoNumber(soNumber)
                .filter(order -> order.getStatus() != SalesOrderStatus.DRAFT)
                .orElseThrow(() -> new BusinessException(ErrorCode.SALES_ORDER_NOT_FOUND));
    }

    // 조회 범위: 지점 사용자는 자기 지점 코드, 본사·관리자는 null(전체)
    // 지점 사용자인데 지점 코드가 없으면 null(전체)이 되지 않게 403
    private String branchScope(AuthUser user) {
        if (!user.role().isBranch()) {
            return null;
        }
        if (user.tenancyCode() == null || user.tenancyCode().isBlank()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return user.tenancyCode();
    }

    // 업무 기준 오늘 (지연 판정·기본 기간 기준)
    private LocalDate today() {
        return LocalDate.now(clock.withZone(BUSINESS_ZONE));
    }

    // 요청일 기간: 둘 다 생략하면 최근 90일(오늘 포함), from 0시부터 to 다음 날 0시 전까지
    // 하나만 보내거나, 시작일이 종료일보다 늦거나, 365일을 넘으면 400
    private RequestedPeriod resolvePeriod(LocalDate from, LocalDate to, LocalDate today) {
        if (from == null && to == null) {
            from = today.minusDays(DEFAULT_PERIOD_DAYS - 1);
            to = today;
        }
        if (from == null || to == null
                || from.isAfter(to)
                || ChronoUnit.DAYS.between(from, to) >= MAX_PERIOD_DAYS) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        return new RequestedPeriod(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }

    // 상태: 빈 값(null)은 무시하고, 고른 상태가 없으면 기본 목록 상태
    private List<SalesOrderStatus> toStatuses(List<SalesOrderStatus> requested) {
        List<SalesOrderStatus> statuses = requested == null ? List.of()
                : requested.stream().filter(Objects::nonNull).toList();
        return statuses.isEmpty() ? DEFAULT_STATUSES : statuses;
    }

    // 요청 정렬을 엔티티 경로로 바꾸고, 마지막에 id 내림차순을 붙여 순서를 고정한다
    private Sort toSort(Sort requested) {
        List<Sort.Order> orders = new ArrayList<>();
        for (Sort.Order order : requested) {
            String property = SORT_PROPERTIES.get(order.getProperty());
            if (property == null) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST);
            }
            // 총 수량이 비어 있는 요청서는 방향과 상관없이 맨 뒤로
            Sort.Order converted = new Sort.Order(order.getDirection(), property);
            orders.add(property.equals(NULLABLE_SORT_PROPERTY) ? converted.nullsLast() : converted);
        }
        orders.add(Sort.Order.desc(TIE_BREAKER));
        return Sort.by(orders);
    }

    // 검색어 정리
    private String toPattern(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        // LIKE 특수문자를 글자 그대로 찾도록 \를 붙인다 (\ 자체를 먼저 바꿔야 뒤에서 붙인 \와 섞이지 않는다)
        String escaped = keyword.trim().toLowerCase()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    // 빈 문자열은 조건 없음으로 본다
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    // 같은 SKU가 두 줄이면 400 (부품을 조회하기 전에 확인해야 없는·거래 중단 SKU를 두 줄 보내도 404·409가 아니라 400이 된다)
    private void validateUniqueSkus(List<SalesOrderLineRequest> lines) {
        long distinctSkus = lines.stream().map(SalesOrderLineRequest::sku).distinct().count();
        if (distinctSkus != lines.size()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
    }

    // 요청 품목 + Item 부품 정보 → 도메인이 쓰는 작성 재료
    private List<RequestLine> toRequestLines(List<SalesOrderLineRequest> lines) {
        Map<String, ItemInfo> items = itemClient.findBySkus(
                lines.stream().map(SalesOrderLineRequest::sku).toList());

        List<RequestLine> requestLines = new ArrayList<>();
        for (SalesOrderLineRequest line : lines) {
            requestLines.add(toRequestLine(items.get(line.sku()), line));
        }
        return requestLines;
    }

    // 초안 수정 품목: 이미 있던 SKU는 처음 저장한 부품명·단위·단가, 새 SKU만 지금 Item 값 (수량·우선순위는 요청 값)
    private List<RequestLine> toRevisedLines(SalesOrder salesOrder, List<SalesOrderLineRequest> lines) {
        Map<String, SalesOrderLine> currentLines = salesOrder.getLines().stream()
                .collect(Collectors.toMap(SalesOrderLine::getSku, Function.identity()));
        List<String> newSkus = lines.stream()
                .map(SalesOrderLineRequest::sku)
                .filter(sku -> !currentLines.containsKey(sku))
                .toList();
        Map<String, ItemInfo> newItems = newSkus.isEmpty() ? Map.of() : itemClient.findBySkus(newSkus);

        List<RequestLine> requestLines = new ArrayList<>();
        for (SalesOrderLineRequest line : lines) {
            SalesOrderLine current = currentLines.get(line.sku());
            if (current != null) {
                requestLines.add(new RequestLine(current.getSku(), current.getNameSnapshot(), current.getUnitSnapshot(),
                        current.getUnitPriceSnapshot(), line.quantity(), line.priority()));
            } else {
                requestLines.add(toRequestLine(newItems.get(line.sku()), line));
            }
        }
        return requestLines;
    }

    // Item 부품 하나 → 작성 재료 (없으면 404, 거래 중단이면 409)
    private RequestLine toRequestLine(ItemInfo item, SalesOrderLineRequest line) {
        if (item == null) {
            throw new BusinessException(ErrorCode.ITEM_NOT_FOUND);
        }
        if (!item.active()) {
            throw new BusinessException(ErrorCode.ITEM_INACTIVE);
        }
        return new RequestLine(item.sku(), item.name(), item.unit(), item.unitPrice(), line.quantity(), line.priority());
    }

    // 비고: 보내지 않으면(null) 그대로, 빈 문자열이면 지운다
    private String toNote(String requested, String current) {
        if (requested == null) {
            return current;
        }
        return requested.isBlank() ? null : requested;
    }

    // 다음 요청 번호 (해당 연도 가장 큰 순번 + 1)
    private String nextSoNumber(int year) {
        String prefix = "SO-" + year + "-";
        salesOrderRepository.lockNumberYear(year);
        int next = salesOrderRepository.findMaxSoSequence(prefix + "%", prefix.length() + 1)
                .orElse(0) + 1;
        return String.format(SO_NUMBER_FORMAT, year, next);
    }

    // 요청 번호 UNIQUE 위반일 때만 true. 다른 무결성 오류는 다시 시도해도 성공할 수 없으므로 그대로 던진다 (→ 500)
    private boolean isSoNumberConflict(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException violation
                && UNIQUE_VIOLATION.equals(violation.getSQLState())
                && SO_NUMBER_UNIQUE.equals(violation.getConstraintName());
    }

    // 요청일 기간 (시작 시각 포함, 끝 시각 제외)
    private record RequestedPeriod(LocalDateTime start, LocalDateTime end) {
    }

    // 승인 한 번의 시도: 재고를 잡을 본사 창고, 예약할 품목
    private record ApprovingAttempt(String fromWarehouseCode, List<ReservationItem> items) {
    }

    // 출고 한 번의 시도: 확정할 예약 ID, 처음 출고자 사번
    private record ShippingAttempt(Long reservationId, String shippedBy, String shippedByName) {
    }

    // 본사 취소 한 번의 시도: 해제할 예약 ID (재고 예약 도입 전에 승인된 요청서는 null)
    private record HqCancelAttempt(Long reservationId) {
    }

    // 도착 확인 한 번의 시도: 받는 지점 창고, 처음 수령자 사번·이름·수령 시각, 받은 품목
    private record ReceivingAttempt(String branchCode, String receivedBy, String receivedByName,
                                    LocalDateTime receivedAt, List<ReceivedItem> items) {
    }
}