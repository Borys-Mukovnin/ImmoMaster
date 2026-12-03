-- LeaseWriteServiceCommitTests (#28, F-85): data that is really committed. IDs in the 86xx range, leases start in
-- 2027 (numbers V-2027-…), so the cleanup script can find everything this test created.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (8601, 'Commithaus', 'Teststraße', '50', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (8611, 8601, 'GA_C1', 'GARAGE', NULL), (8612, 8601, 'GA_C2', 'GARAGE', NULL);

INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (8621, 'Clara', 'Commitmieterin');
