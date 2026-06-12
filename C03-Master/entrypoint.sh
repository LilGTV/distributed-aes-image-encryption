#!/bin/bash
set -e

mkdir -p /root/.ssh /ssh-keys
chmod 700 /root/.ssh

ssh-keygen -t rsa -b 2048 -N "" -f /root/.ssh/mpi_rsa -C "mpi@c03-master"
chmod 600 /root/.ssh/mpi_rsa
chmod 644 /root/.ssh/mpi_rsa.pub

cat /root/.ssh/mpi_rsa.pub > /root/.ssh/authorized_keys
chmod 600 /root/.ssh/authorized_keys

cat > /root/.ssh/config << 'SSHCFG'
Host *
    StrictHostKeyChecking no
    UserKnownHostsFile /dev/null
    IdentityFile /root/.ssh/mpi_rsa
    BatchMode yes
SSHCFG
chmod 600 /root/.ssh/config

rm -f /ssh-keys/mpi_rsa.pub /ssh-keys/mpi_rsa.ready
cp /root/.ssh/mpi_rsa.pub /ssh-keys/mpi_rsa.pub
touch /ssh-keys/mpi_rsa.ready
echo "[C03] SSH public key written to /ssh-keys/mpi_rsa.pub"

mkdir -p /run/sshd
/usr/sbin/sshd
echo "[C03] sshd started"

export OMPI_ALLOW_RUN_AS_ROOT=1
export OMPI_ALLOW_RUN_AS_ROOT_CONFIRM=1
exec /opt/tomee/bin/catalina.sh run
