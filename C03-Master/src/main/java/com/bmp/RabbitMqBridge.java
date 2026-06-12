package com.bmp;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.DeliverCallback;

import org.apache.activemq.ActiveMQConnectionFactory;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.ejb.Singleton;
import jakarta.ejb.Startup;
import jakarta.jms.BytesMessage;
import jakarta.jms.MessageProducer;
import jakarta.jms.Queue;
import jakarta.jms.Session;

import java.util.logging.Level;
import java.util.logging.Logger;

@Singleton
@Startup
public class RabbitMqBridge {

    private static final Logger LOG = Logger.getLogger(RabbitMqBridge.class.getName());

    private static final String RABBIT_HOST = "c02-broker";
    private static final int    RABBIT_PORT = 5672;
    private static final String RABBIT_USER = "admin";
    private static final String RABBIT_PASS = "admin123";

    private jakarta.jms.ConnectionFactory jmsCF;

    private volatile Channel publishChannel;
    private Connection publishConn;
    private jakarta.jms.Connection jmsConn;

    @PostConstruct
    public void init() {
        Thread t = new Thread(this::bridgeLoop, "rabbit-bridge");
        t.setDaemon(true);
        t.start();
    }

    private void bridgeLoop() {
        try { Thread.sleep(4000); } catch (InterruptedException e) { return; }

        jmsCF = new ActiveMQConnectionFactory("vm://localhost?create=false");
        LOG.info("[Bridge] JMS ConnectionFactory created (ActiveMQ vm://localhost)");

        while (!Thread.currentThread().isInterrupted()) {
            try {
                ConnectionFactory cf = new ConnectionFactory();
                cf.setHost(RABBIT_HOST);
                cf.setPort(RABBIT_PORT);
                cf.setUsername(RABBIT_USER);
                cf.setPassword(RABBIT_PASS);
                cf.setAutomaticRecoveryEnabled(true);

                Connection consumeConn = cf.newConnection();
                Channel consumeCh = consumeConn.createChannel();
                consumeCh.basicQos(1);

                publishConn = cf.newConnection();
                publishChannel = publishConn.createChannel();

                jmsConn = jmsCF.createConnection();
                jmsConn.start();
                Session jmsSession = jmsConn.createSession(false, Session.AUTO_ACKNOWLEDGE);
                Queue bmpQueue = jmsSession.createQueue("BmpJobsQueue");
                MessageProducer producer = jmsSession.createProducer(bmpQueue);

                LOG.info("[Bridge] Connected to RabbitMQ and local JMS");

                DeliverCallback onDeliver = (tag, delivery) -> {
                    try {
                        var headers = delivery.getProperties().getHeaders();
                        byte[] body = delivery.getBody();

                        BytesMessage msg = jmsSession.createBytesMessage();
                        msg.writeBytes(body);
                        msg.setStringProperty("operation",     str(headers.get("operation")));
                        msg.setStringProperty("mode",          str(headers.get("mode")));
                        msg.setStringProperty("hexKey",        str(headers.get("key")));
                        msg.setStringProperty("correlationId", str(headers.get("correlationId")));
                        msg.setStringProperty("filename",      str(headers.get("filename")));
                        producer.send(msg);

                        consumeCh.basicAck(delivery.getEnvelope().getDeliveryTag(), false);
                        LOG.info("[Bridge] Forwarded job " + str(headers.get("correlationId")));
                    } catch (Exception e) {
                        LOG.log(Level.SEVERE, "[Bridge] Error forwarding message", e);
                        try {
                            consumeCh.basicNack(delivery.getEnvelope().getDeliveryTag(), false, true);
                        } catch (Exception ignored) {}
                    }
                };

                consumeCh.basicConsume("bmp-jobs", false, onDeliver, tag -> {});

                Object lock = new Object();
                consumeConn.addShutdownListener(cause -> {
                    synchronized (lock) { lock.notifyAll(); }
                });
                synchronized (lock) { lock.wait(); }

            } catch (Exception e) {
                LOG.log(Level.WARNING, "[Bridge] Connection error, retrying in 5s: " + e.getMessage());
                try { Thread.sleep(5000); } catch (InterruptedException ie) { return; }
            }
        }
    }

    public void publishResult(String correlationId, int imageId) {
        Channel ch = publishChannel;
        int attempts = 0;
        while (ch == null && attempts++ < 15) {
            try { Thread.sleep(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            ch = publishChannel;
        }
        if (ch == null) {
            LOG.severe("[Bridge] Cannot publish result — no RabbitMQ channel");
            return;
        }
        try {
            String json = "{\"correlationId\":\"" + correlationId + "\",\"imageId\":" + imageId + "}";
            ch.basicPublish("bmp-exchange", "bmp.result", null, json.getBytes());
            LOG.info("[Bridge] Published result correlationId=" + correlationId + " imageId=" + imageId);
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "[Bridge] Failed to publish result", e);
        }
    }

    @PreDestroy
    public void cleanup() {
        try { if (jmsConn != null)     jmsConn.close();     } catch (Exception ignored) {}
        try { if (publishConn != null) publishConn.close();  } catch (Exception ignored) {}
    }

    private static String str(Object v) {
        return v == null ? "" : v.toString();
    }
}
