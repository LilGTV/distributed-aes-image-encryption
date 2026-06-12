FROM critoma/amd64_u24_noble_ism_security:latest

RUN apt-get update && apt-get install -y --no-install-recommends \
    openmpi-bin \
    libopenmpi-dev \
    gcc \
    libssl-dev \
    openssh-server \
    && apt-get clean && rm -rf /var/lib/apt/lists/*

COPY aes_mpi.c /opt/aes_mpi.c
RUN mpicc -O2 -fopenmp -o /opt/aes_mpi /opt/aes_mpi.c -lssl -lcrypto

RUN ssh-keygen -A
RUN sed -i 's/#PermitRootLogin.*/PermitRootLogin yes/' /etc/ssh/sshd_config \
    && sed -i 's/PermitRootLogin prohibit-password/PermitRootLogin yes/' /etc/ssh/sshd_config \
    && echo "PubkeyAuthentication yes" >> /etc/ssh/sshd_config
RUN mkdir -p /run/sshd /root/.ssh && chmod 700 /root/.ssh

COPY entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh

EXPOSE 8080
CMD ["/entrypoint.sh"]
