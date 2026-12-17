-- psql -v ON_ERROR_STOP=1 -f scripts/test-notification-outbox.sql
BEGIN;
DO $$
DECLARE
    order_no TEXT := 'SO-' || gen_random_uuid();
BEGIN
    INSERT INTO sales_orders (so_number, branch_code, status, requested_by, requested_at,
                              requested_delivery_date, priority, total_amount)
    VALUES (order_no, 'BR1', 'DRAFT', 'requester', now(), current_date, 'NORMAL', 0);
    ASSERT NOT EXISTS (SELECT FROM notification_outbox WHERE source_id = order_no);
    UPDATE sales_orders SET status = 'REQUESTED' WHERE so_number = order_no;
    UPDATE sales_orders SET status = 'APPROVING' WHERE so_number = order_no;
    UPDATE sales_orders SET status = 'REQUESTED' WHERE so_number = order_no;
    ASSERT (SELECT count(*) FROM notification_outbox WHERE source_id = order_no
            AND event_type = 'SO_REQUESTED' AND recipient IS NULL) = 1;
    UPDATE sales_orders SET status = 'APPROVING' WHERE so_number = order_no;
    UPDATE sales_orders SET status = 'APPROVED', approved_at = now() WHERE so_number = order_no;
    UPDATE sales_orders SET status = 'SHIPPED', shipped_at = now() WHERE so_number = order_no;
    UPDATE sales_orders SET status = 'RECEIVED', received_at = now() WHERE so_number = order_no;
    ASSERT (SELECT array_agg(event_type::text ORDER BY event_type) FROM notification_outbox
            WHERE source_id = order_no AND recipient = 'requester')
        = ARRAY['SO_APPROVED','SO_ARRIVED','SO_SHIPPED'];
    order_no := 'SO-' || gen_random_uuid();
    INSERT INTO sales_orders (so_number, branch_code, status, requested_by, requested_at,
                              requested_delivery_date, priority, total_amount)
    VALUES (order_no, 'BR1', 'REQUESTED', 'requester', now(), current_date, 'NORMAL', 0);
    UPDATE sales_orders SET status = 'REJECTED', rejected_at = now() WHERE so_number = order_no;
    ASSERT (SELECT count(*) FROM notification_outbox WHERE source_id = order_no) = 2;
    ASSERT EXISTS (SELECT FROM notification_outbox WHERE source_id = order_no
                   AND event_type = 'SO_REJECTED' AND recipient = 'requester');
END $$;
ROLLBACK;
