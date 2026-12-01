-- Keep existing persisted order states readable after PaymentAuthorized now maps to PAID.
UPDATE orders
SET status = 'PAID'
WHERE status = 'CONFIRMED';
