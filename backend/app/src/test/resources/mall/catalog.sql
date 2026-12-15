DELETE FROM inv_sku_stock WHERE merchant_id = 59101;
DELETE FROM prd_sku WHERE merchant_id = 59101;
DELETE FROM prd_product WHERE merchant_id = 59101;
DELETE FROM prd_category WHERE merchant_id = 59101;
DELETE FROM store_pickup_slot_rule WHERE merchant_id = 59101;

INSERT INTO store_pickup_slot_rule (id, merchant_id, location_id, weekdays, start_time, end_time,
    slot_minutes, capacity_per_slot, created_at, updated_at)
VALUES (591010, 59101, 59101001, '1,2,3,4,5,6,7', '10:00', '11:00', 30, 6, NOW(3), NOW(3));

INSERT INTO prd_category (id, merchant_id, name, created_at, updated_at)
VALUES (5910101, 59101, '生日蛋糕', NOW(3), NOW(3));

INSERT INTO prd_product (id, merchant_id, owner_type, location_id, source_product_id, category_id,
    title, main_image_key, image_keys, detail_html, fulfillment_type, presale_lead_minutes, status, created_at, updated_at)
VALUES
    (5001, 59101, 'HQ', 0, 0, 5910101, '柑橘伯爵鲜奶生日蛋糕', '', '[]', '', 'BOTH', 240, 'ON_SALE', NOW(3), NOW(3)),
    (5002, 59101, 'HQ', 0, 0, 5910101, '法式焦糖海盐千层', '', '[]', '', 'PICKUP_ONLY', 0, 'ON_SALE', NOW(3), NOW(3)),
    (5101, 59101, 'BRANCH', 59101001, 5001, 5910101, '柑橘伯爵鲜奶生日蛋糕',
     'product/59101/0123456789abcdef0123456789abcdef.jpg', '[]', '<p>现裱直出</p>', 'BOTH', 240, 'ON_SALE', NOW(3), NOW(3)),
    (5102, 59101, 'BRANCH', 59101001, 5002, 5910101, '法式焦糖海盐千层', '', '[]', '', 'PICKUP_ONLY', 0, 'ON_SALE', NOW(3), NOW(3)),
    (5201, 59101, 'BRANCH', 59101002, 5001, 5910101, '柑橘伯爵鲜奶生日蛋糕', '', '[]', '', 'BOTH', 240, 'ON_SALE', NOW(3), NOW(3));

INSERT INTO prd_sku (id, merchant_id, product_id, owner_type, location_id, source_sku_id,
    spec_json, spec_text, price, original_price, status, created_at, updated_at)
VALUES
    (50011, 59101, 5001, 'HQ', 0, 0, '{}', '6寸', 19800, 23800, 'ACTIVE', NOW(3), NOW(3)),
    (50012, 59101, 5001, 'HQ', 0, 0, '{}', '8寸', 26800, 29800, 'ACTIVE', NOW(3), NOW(3)),
    (50021, 59101, 5002, 'HQ', 0, 0, '{}', '6寸', 15800, 18800, 'ACTIVE', NOW(3), NOW(3)),
    (51011, 59101, 5101, 'BRANCH', 59101001, 50011, '{}', '6寸 / 海盐橘子', 19800, 23800, 'ACTIVE', NOW(3), NOW(3)),
    (51012, 59101, 5101, 'BRANCH', 59101001, 50012, '{}', '8寸 / 伯爵红茶', 26800, 29800, 'ACTIVE', NOW(3), NOW(3)),
    (51021, 59101, 5102, 'BRANCH', 59101001, 50021, '{}', '6寸', 15800, 18800, 'ACTIVE', NOW(3), NOW(3)),
    (52011, 59101, 5201, 'BRANCH', 59101002, 50011, '{}', '6寸 / 海盐橘子', 21800, 23800, 'ACTIVE', NOW(3), NOW(3));

INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
VALUES
    (591011, 59101, 59101001, 51011, 15, NOW(3), NOW(3)),
    (591012, 59101, 59101002, 52011, 3, NOW(3), NOW(3)),
    (591013, 59101, 59101004, 50011, 32, NOW(3), NOW(3));
