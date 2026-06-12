#!/bin/bash
set -e

rabbitmq-server &
SERVER_PID=$!

echo "[C02] Waiting for RabbitMQ to start..."
until rabbitmqctl status > /dev/null 2>&1; do
  sleep 2
done
echo "[C02] RabbitMQ is up."

if ! rabbitmqctl list_users | grep -q "^admin"; then
  rabbitmqctl add_user admin admin123
  rabbitmqctl set_user_tags admin administrator
  rabbitmqctl set_permissions -p / admin ".*" ".*" ".*"
  echo "[C02] Admin user created."
fi

rabbitmqctl delete_user guest 2>/dev/null && echo "[C02] Guest user removed." || echo "[C02] Guest user already absent."

echo "[C02] Broker ready."

wait $SERVER_PID
