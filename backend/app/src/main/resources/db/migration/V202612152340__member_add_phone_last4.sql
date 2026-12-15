-- 会员表冗余手机号后四位并建索引，支持后台按后四位走索引筛选（issue #40）。
ALTER TABLE mbr_member
    ADD COLUMN phone_last4 CHAR(4) NULL COMMENT '手机号后四位（冗余自 auth_customer.phone，供后台筛选走索引）' AFTER customer_id,
    ADD KEY idx_merchant_phone_last4 (merchant_id, phone_last4);

-- 回填已有会员的手机号后四位
UPDATE mbr_member m
JOIN auth_customer c ON c.id = m.customer_id
SET m.phone_last4 = RIGHT(c.phone, 4)
WHERE m.phone_last4 IS NULL AND CHAR_LENGTH(c.phone) >= 4;
