#!/bin/bash
set -e

mkdir -p /root/.ssh
chmod 700 /root/.ssh

echo "[C04] Waiting for SSH public key from C03 (/ssh-keys/mpi_rsa.ready)..."
while [ ! -f /ssh-keys/mpi_rsa.ready ]; do
    sleep 2
done

cat /ssh-keys/mpi_rsa.pub > /root/.ssh/authorized_keys
chmod 600 /root/.ssh/authorized_keys
echo "[C04] SSH key installed, starting sshd..."

mkdir -p /run/sshd
exec /usr/sbin/sshd -D
