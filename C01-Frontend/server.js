const express = require("express");
const multer = require("multer");
const amqplib = require("amqplib");
const { v4: uuidv4 } = require("uuid");
const path = require("path");

const app = express();
const PORT = 3000;
const RABBITMQ_URL = "amqp://admin:admin123@c02-broker:5672";

const pendingClients = new Map();

let amqpChannel = null;

async function connectRabbitMQ() {
  while (true) {
    try {
      const conn = await amqplib.connect(RABBITMQ_URL);
      const ch = await conn.createChannel();
      amqpChannel = ch;
      console.log("[C01] Connected to RabbitMQ.");

      await ch.consume("bmp-results", (msg) => {
        if (!msg) return;
        const { correlationId, imageId } = JSON.parse(msg.content.toString());
        console.log(
          `[C01] Result: correlationId=${correlationId} imageId=${imageId}`,
        );

        const client = pendingClients.get(correlationId);
        if (client) {
          const downloadUrl = `http://localhost:8806/download/${imageId}`;
          client.write(`data: ${JSON.stringify({ downloadUrl })}\n\n`);
          client.end();
          pendingClients.delete(correlationId);
        }
        ch.ack(msg);
      });

      conn.on("error", () => {
        amqpChannel = null;
        console.log("[C01] RabbitMQ connection lost, reconnecting...");
        setTimeout(connectRabbitMQ, 3000);
      });

      return;
    } catch (err) {
      console.log(
        `[C01] RabbitMQ not ready (${err.message}), retrying in 3s...`,
      );
      await new Promise((r) => setTimeout(r, 3000));
    }
  }
}

app.use(express.static(path.join(__dirname, "public")));

const upload = multer({ storage: multer.memoryStorage() });

app.post("/upload", upload.single("image"), async (req, res) => {
  if (!req.file) return res.status(400).json({ error: "No file uploaded" });
  if (!amqpChannel) return res.status(503).json({ error: "Broker not ready" });

  const { operation, mode, key } = req.body;
  const correlationId = uuidv4();

  amqpChannel.publish("bmp-exchange", "bmp.job", req.file.buffer, {
    persistent: true,
    headers: {
      operation,
      mode,
      key,
      correlationId,
      filename: req.file.originalname,
    },
  });

  console.log(
    `[C01] Published job correlationId=${correlationId} op=${operation} mode=${mode}`,
  );
  res.json({ correlationId });
});

app.get("/status/:correlationId", (req, res) => {
  res.setHeader("Content-Type", "text/event-stream");
  res.setHeader("Cache-Control", "no-cache");
  res.setHeader("Connection", "keep-alive");
  res.flushHeaders();

  const { correlationId } = req.params;
  pendingClients.set(correlationId, res);
  console.log(`[C01] SSE client waiting for correlationId=${correlationId}`);

  req.on("close", () => pendingClients.delete(correlationId));
});

connectRabbitMQ();

app.listen(PORT, () => console.log(`[C01] Server listening on port ${PORT}`));
