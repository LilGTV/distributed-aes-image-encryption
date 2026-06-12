#!/bin/bash
set -e

mkdir -p /var/run/mysqld
chown -R mysql:mysql /var/run/mysqld /var/lib/mysql

mysqld_safe --skip-networking=0 &

echo "[C05] Waiting for MySQL to start..."
until mysqladmin ping --silent 2>/dev/null; do
  sleep 2
done
echo "[C05] MySQL is up."

mysql -u root < /app/init.sql
echo "[C05] Schema initialised."

echo "[C05] Starting Node.js API on port 8081..."
exec node /app/server.js
