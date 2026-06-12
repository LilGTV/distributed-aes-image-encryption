FROM critoma/amd64_u24_noble_ism_security:latest
RUN apt-get update && apt-get install -y --no-install-recommends \
    openjdk-17-jdk \
    maven \
    openmpi-bin \
    libopenmpi-dev \
    gcc \
    libssl-dev \
    openssh-server \
    curl \
    && apt-get clean && rm -rf /var/lib/apt/lists/*

ENV JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
ENV PATH="$JAVA_HOME/bin:$PATH"

ENV TOMEE_VERSION=9.1.2
RUN curl -fSL \
    "https://archive.apache.org/dist/tomee/tomee-${TOMEE_VERSION}/apache-tomee-${TOMEE_VERSION}-plus.tar.gz" \
    -o /tmp/tomee.tar.gz \
    && tar -xzf /tmp/tomee.tar.gz -C /opt \
    && mv /opt/apache-tomee-plus-${TOMEE_VERSION} /opt/tomee \
    && rm /tmp/tomee.tar.gz

ENV CATALINA_HOME=/opt/tomee

WORKDIR /build
COPY pom.xml .
RUN mvn dependency:resolve -B -q
COPY src ./src
RUN mvn package -B -DskipTests -q
RUN cp /build/target/c03-master.war /opt/tomee/webapps/c03-master.war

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