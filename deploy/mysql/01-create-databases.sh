#!/bin/bash
# MySQL 首次初始化时执行：主库由 MYSQL_DATABASE 创建，这里再建各模拟服务的独立库并授权给应用账号。
set -euo pipefail
mysql -uroot -p"${MYSQL_ROOT_PASSWORD}" <<SQL
CREATE DATABASE IF NOT EXISTS mock_wechatpay CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS mock_sms       CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS mock_logistics CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS mock_map       CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
GRANT ALL PRIVILEGES ON mock_wechatpay.* TO '${MYSQL_USER}'@'%';
GRANT ALL PRIVILEGES ON mock_sms.*       TO '${MYSQL_USER}'@'%';
GRANT ALL PRIVILEGES ON mock_logistics.* TO '${MYSQL_USER}'@'%';
GRANT ALL PRIVILEGES ON mock_map.*       TO '${MYSQL_USER}'@'%';
SQL
