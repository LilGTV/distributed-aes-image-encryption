FROM critoma/amd64_u24_noble_ism_security:latest

RUN which rabbitmq-server > /dev/null 2>&1 || \
    (apt-get update && \
    apt-get install -y --no-install-recommends rabbitmq-server && \
    apt-get clean && rm -rf /var/lib/apt/lists/*)

RUN rabbitmq-plugins enable rabbitmq_management

COPY rabbitmq.conf /etc/rabbitmq/rabbitmq.conf
COPY definitions.json /etc/rabbitmq/definitions.json
COPY entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh

EXPOSE 5672 15672

CMD ["/entrypoint.sh"]