-- One database per service, and one user that may use them. No service ever reads another service's database:
-- that is a rule of the design, which a shared development user cannot enforce for you.
CREATE DATABASE IF NOT EXISTS catalog      CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS pricing      CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS orders       CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS inventory    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS notification CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

GRANT ALL PRIVILEGES ON catalog.*      TO 'shopcentral'@'%';
GRANT ALL PRIVILEGES ON pricing.*      TO 'shopcentral'@'%';
GRANT ALL PRIVILEGES ON orders.*       TO 'shopcentral'@'%';
GRANT ALL PRIVILEGES ON inventory.*    TO 'shopcentral'@'%';
GRANT ALL PRIVILEGES ON notification.* TO 'shopcentral'@'%';
