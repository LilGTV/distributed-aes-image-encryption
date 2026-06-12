const express = require("express");
const mysql = require("mysql2/promise");

const app = express();
const PORT = 8081;

const dbConfig = {
  host: "localhost",
  user: "root",
  password: "",
  database: "bmpstore",
  socketPath: "/var/run/mysqld/mysqld.sock",
};

app.use((req, res, next) => {
  if (req.method === "POST" && req.path === "/store") {
    let chunks = [];
    req.on("data", (chunk) => chunks.push(chunk));
    req.on("end", () => {
      req.rawBody = Buffer.concat(chunks);
      next();
    });
  } else {
    express.json()(req, res, next);
  }
});

app.get("/health", (req, res) => res.json({ status: "ok" }));

app.post("/store", async (req, res) => {
  const {
    filename = "image.bmp",
    operation = "encrypt",
    mode = "ECB",
  } = req.query;
  const data = req.rawBody;

  if (!data || data.length === 0) {
    return res.status(400).json({ error: "Empty body" });
  }

  try {
    const db = await mysql.createConnection(dbConfig);
    const [result] = await db.execute(
      "INSERT INTO images (filename, operation, mode, data) VALUES (?, ?, ?, ?)",
      [filename, operation, mode, data],
    );
    await db.end();
    console.log(
      `[C05] Stored image id=${result.insertId} filename=${filename}`,
    );
    res.json({ id: result.insertId });
  } catch (err) {
    console.error("[C05] Store error:", err.message);
    res.status(500).json({ error: err.message });
  }
});

app.get("/download/:id", async (req, res) => {
  const id = parseInt(req.params.id, 10);
  if (isNaN(id)) return res.status(400).json({ error: "Invalid id" });

  try {
    const db = await mysql.createConnection(dbConfig);
    const [rows] = await db.execute(
      "SELECT filename, operation, mode, data FROM images WHERE id = ?",
      [id],
    );
    await db.end();

    if (rows.length === 0) return res.status(404).json({ error: "Not found" });

    const { filename, operation, data } = rows[0];
    const downloadName = `${operation}_${filename}`;
    res.setHeader("Content-Type", "image/bmp");
    res.setHeader(
      "Content-Disposition",
      `attachment; filename="${downloadName}"`,
    );
    res.send(data);
    console.log(`[C05] Served image id=${id} as ${downloadName}`);
  } catch (err) {
    console.error("[C05] Download error:", err.message);
    res.status(500).json({ error: err.message });
  }
});

app.listen(PORT, () => {
  console.log(`[C05] Storage API listening on port ${PORT}`);
});
