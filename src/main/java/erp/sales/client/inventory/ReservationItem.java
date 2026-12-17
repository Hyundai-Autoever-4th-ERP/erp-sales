package erp.sales.client.inventory;

// Inventory 재고 예약 요청의 품목 한 줄 (부품 코드, 예약할 수량)
public record ReservationItem(String sku, int quantity) {
}