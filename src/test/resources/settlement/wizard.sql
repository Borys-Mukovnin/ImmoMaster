-- Settlement wizard pages (#98, UC-10). Fixed IDs 78xx; rolled back. Cost data comes from mocks in the test.
--   7801: active property without periods. 7802: deactivated property.
INSERT INTO property (id, name, street, house_number, postal_code, city, active) OVERRIDING SYSTEM VALUE
VALUES (7801, 'Assistentenhaus', 'Teststraße', '78', '42651', 'Solingen', TRUE),
       (7802, 'Altbau', 'Teststraße', '79', '42651', 'Solingen', FALSE);
