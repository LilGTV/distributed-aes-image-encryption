CREATE DATABASE IF NOT EXISTS bmpstore;

USE bmpstore;

CREATE TABLE IF NOT EXISTS images (
  id          INT AUTO_INCREMENT PRIMARY KEY,
  filename    VARCHAR(255)  NOT NULL,
  operation   VARCHAR(20)   NOT NULL,
  mode        VARCHAR(20)   NOT NULL,
  data        LONGBLOB      NOT NULL,
  created_at  TIMESTAMP     DEFAULT CURRENT_TIMESTAMP
);

ALTER USER 'root'@'localhost' IDENTIFIED WITH mysql_native_password BY '';
FLUSH PRIVILEGES;
