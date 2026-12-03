-- Settlement wizard pages (#98, UC-10). Fixed IDs 78xx; rolled back. Cost data comes from mocks in the test.
--   7801: active property without periods. 7802: deactivated property.
INSERT INTO property (id, name, street, house_number, postal_code, city, active) OVERRIDING SYSTEM VALUE
VALUES (7801, 'Assistentenhaus', 'Teststraße', '78', '42651', 'Solingen', TRUE),
       (7802, 'Altbau', 'Teststraße', '79', '42651', 'Solingen', FALSE);
--   7831: lease V-2025-783 of Mieter4 on EG_R (7811), for the result overview of step 4.
INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (7811, 7801, 'EG_R', 'APARTMENT', 60);
INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES (7821, 'Mia', 'Mieter4');
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE
VALUES (7831, 'V-2025-783', 'RESIDENTIAL', '2024-01-01', NULL, FALSE);
INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from) OVERRIDING SYSTEM VALUE
VALUES (7841, 7831, 7811, 1, '2024-01-01');
INSERT INTO lease_party (lease_id, person_id, party_role, valid_from) VALUES (7831, 7821, 'MAIN_TENANT', '2024-01-01');
