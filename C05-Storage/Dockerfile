FROM critoma/amd64_u24_noble_ism_security:latest

RUN which mysqld > /dev/null 2>&1 || \
    (apt-get update && \
    apt-get install -y --no-install-recommends mysql-server && \
    apt-get clean && rm -rf /var/lib/apt/lists/*)

RUN which node > /dev/null 2>&1 || \
    (apt-get update && \
    apt-get install -y --no-install-recommends nodejs npm && \
    apt-get clean && rm -rf /var/lib/apt/lists/*)

WORKDIR /app

COPY package.json .
RUN npm install --omit=dev

COPY server.js .
COPY init.sql .
COPY entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh

EXPOSE 8081

CMD ["/entrypoint.sh"]
