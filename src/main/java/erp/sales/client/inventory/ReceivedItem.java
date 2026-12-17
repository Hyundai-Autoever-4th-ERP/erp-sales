package erp.sales.client.inventory;

// Inventory 지점 입고 요청의 품목 한 줄 (부품 코드, 지점이 실제로 받은 수량)
public record ReceivedItem(String sku, int receivedQuantity) {
}