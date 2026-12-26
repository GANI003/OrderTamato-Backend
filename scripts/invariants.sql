-- Every query must return ZERO rows. Run: psql -U tomato -d tomato -f scripts/invariants.sql
\echo 'I1 order with more than one accepted offer (double assignment)'
SELECT order_id FROM offers WHERE status = 'ACCEPTED' GROUP BY order_id HAVING count(*) > 1;

\echo 'I2 order with more than one pending offer'
SELECT order_id FROM offers WHERE status = 'PENDING' GROUP BY order_id HAVING count(*) > 1;

\echo 'I3 rider over capacity'
SELECT r.id FROM riders r
JOIN orders o ON o.rider_id = r.id AND o.status IN ('READY','PICKED_UP')
GROUP BY r.id, r.capacity HAVING count(*) > r.capacity;

\echo 'I4 slot counter drift (check when the system is quiet)'
WITH expected AS (
  SELECT r.id, r.used_slots,
         (SELECT count(*) FROM orders o WHERE o.rider_id = r.id AND o.status IN ('READY','PICKED_UP'))
       + (SELECT count(*) FROM offers f WHERE f.rider_id = r.id AND f.status = 'PENDING') AS should_be
  FROM riders r)
SELECT id, used_slots, should_be FROM expected WHERE used_slots <> should_be;

\echo 'I5 order rider differs from accepted offer rider'
SELECT o.id FROM orders o JOIN offers f ON f.order_id = o.id AND f.status = 'ACCEPTED'
WHERE o.rider_id IS DISTINCT FROM f.rider_id;

\echo 'I6 assigned order without an accepted offer'
SELECT o.id FROM orders o WHERE o.rider_id IS NOT NULL
AND NOT EXISTS (SELECT 1 FROM offers f WHERE f.order_id = o.id AND f.status = 'ACCEPTED');

\echo 'I7 picked up / delivered without a rider'
SELECT id FROM orders WHERE status IN ('PICKED_UP','DELIVERED') AND rider_id IS NULL;
