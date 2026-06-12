# Distributed Parallel AES Image Encryption

A distributed system that encrypts and decrypts large BMP images using AES symmetric encryption, spread across **5 Docker containers**. Pixel data is split between compute nodes and processed in parallel using **OpenMPI** for inter-node distribution and **OpenMP** for intra-node parallelism, with **OpenSSL EVP** handling the actual cryptographic operations.

---

## Architecture

```
┌─────────────────────────────────────────────────────────────────────┐
│                         hpc-security-net                            │
│                                                                     │
│  ┌──────────────┐    publish     ┌──────────────┐                  │
│  │              │ ─────bmp.job──▶│              │                  │
│  │  C01         │                │  C02         │                  │
│  │  Frontend    │◀────bmp.result─│  RabbitMQ    │                  │
│  │  Node.js     │                │  Broker      │                  │
│  │  :3000       │                │  :5672       │                  │
│  └──────────────┘                └──────┬───────┘                  │
│         ▲                               │ bmp-jobs queue           │
│         │ SSE                           ▼                           │
│      Browser                    ┌──────────────┐                   │
│                                 │  C03         │──MPI/SSH──▶┌────┐ │
│                                 │  Master      │            │ C04│ │
│                                 │  TomEE+Java  │◀──result───│    │ │
│                                 │  OpenMPI     │            └────┘ │
│                                 └──────┬───────┘   Worker         │
│                                        │ POST /store               │
│                                        ▼                           │
│                                 ┌──────────────┐                   │
│                                 │  C05         │◀──── download ────┤
│                                 │  MySQL       │                   │
│                                 │  Node.js API │                   │
│                                 │  :8081       │                   │
│                                 └──────────────┘                   │
└─────────────────────────────────────────────────────────────────────┘
```

### Data Flow

1. User uploads a `.bmp` file + AES key (hex) + operation + mode via the browser
2. **C01** receives the upload via REST, publishes raw BMP bytes to **C02** (RabbitMQ `bmp-exchange`, routing key `bmp.job`)
3. **C03** bridges the AMQP message into its local JMS queue, activating an EJB `@MessageDriven` bean
4. The MDB shells out to `mpirun`, which SSHes into **C04** and launches the worker process
5. **C03** (rank 0) and **C04** (rank 1) each encrypt/decrypt their half of the pixel data; rank 0 reassembles the full image
6. **C03** POSTs the processed BMP to **C05**, which stores it as a `LONGBLOB` in MySQL and returns an `imageId`
7. **C03** publishes `{ correlationId, imageId }` back to **C02** (`bmp.result` routing key)
8. **C01** picks up the result, pushes the download URL to the browser over **SSE**
9. Browser downloads the processed image directly from **C05**

---

## Containers

| Container | Role | Key Technologies |
|-----------|------|-----------------|
| **C01** Frontend | Upload UI · REST API · RabbitMQ publisher · SSE notifier | Node.js, Express, amqplib, multer |
| **C02** Broker | RabbitMQ message bus — topic exchange + two durable queues | RabbitMQ, AMQP |
| **C03** Master | EJB MDB subscriber · MPI rank 0 · result store · result publisher | Java 17, TomEE Plus, Jakarta EE, OpenMPI, OpenSSL, Maven |
| **C04** Worker | MPI rank 1 — pure compute node | OpenMPI, OpenMP, OpenSSL, sshd |
| **C05** Storage | MySQL blob store · download REST API | Node.js, Express, MySQL |

All containers are built from [`critoma/amd64_u24_noble_ism_security`](https://hub.docker.com/r/critoma/amd64_u24_noble_ism_security) (Ubuntu 24 LTS, x86-64).

---

## Encryption Details

| Parameter | Options |
|-----------|---------|
| **Key size** | AES-128 (32 hex chars) · AES-192 (48 hex chars) · AES-256 (64 hex chars) |
| **Modes** | ECB · CBC · CTR · OFB · CFB |
| **Operation** | Encrypt · Decrypt |

The BMP header is always preserved — only the raw pixel data (from the offset stored at bytes 10–13) is encrypted, so the output is a valid, openable BMP file in all modes.

**Parallelism:** In ECB mode, each 16-byte block is fully independent and is processed with `#pragma omp parallel for` across CPU threads on each node. In chaining modes (CBC, CTR, OFB, CFB), OpenSSL EVP manages state within each node's chunk sequentially, while the chunks themselves are still distributed across nodes via MPI.

---

## Prerequisites

- [Docker Desktop](https://www.docker.com/products/docker-desktop/) (with WSL2 backend on Windows)
- Docker Compose (included with Docker Desktop)
- x86-64 host (the base image does not support ARM/AArch64)

> **Windows note:** Windows Hyper-V reserves TCP port ranges dynamically. If you hit bind errors, check `netsh interface ipv4 show excludedportrange protocol=tcp` and adjust port mappings in `docker-compose.yml` accordingly.

---

## Running the Project

```bat
.\run_project.bat
```

This runs `docker-compose down --remove-orphans` followed by `docker-compose up --build`, rebuilding all images from scratch.

Alternatively, run Docker Compose directly:

```bash
docker-compose down --remove-orphans
docker-compose up --build
```

### Startup order

Docker Compose enforces the following startup sequence via health checks:

```
C02 (RabbitMQ) ──healthy──▶ C01, C03
C05 (MySQL + API) ──healthy──▶ C03
C03 ──started──▶ C04
```

C03 and C04 additionally coordinate via a shared volume (`ssh-keys`) — C03 generates an RSA key pair on startup and signals readiness with a sentinel file; C04 polls for it before starting `sshd`.

Full startup (including Maven build and image compilation inside C03) typically takes **2–4 minutes** on first run.

---

## Using the Application

1. Open **[http://localhost:3000](http://localhost:3000)** in your browser
2. Select a `.bmp` file
3. Enter your AES key as a hex string:
   - `32 hex characters` → AES-128
   - `48 hex characters` → AES-192
   - `64 hex characters` → AES-256
4. Choose **Encrypt** or **Decrypt**
5. Choose a mode (**ECB**, **CBC**, **CTR**, **OFB**, or **CFB**)
6. Click **Submit** — a spinner appears while the cluster processes the image
7. When done, a download link appears — click it to retrieve the processed BMP from C05

---

## Port Reference

| Host Port | Container | Purpose |
|-----------|-----------|---------|
| `3000` | C01 | Frontend + REST API |
| `5672` | C02 | RabbitMQ AMQP |
| `15672` | C02 | RabbitMQ Management UI (`admin` / `admin123`) |
| `8806` | C05 | Node.js download API |
| `3306` | C05 | MySQL (direct access) |

---

## Project Structure

```
.
├── docker-compose.yml
├── run_project.bat
├── C01-Frontend/
│   ├── Dockerfile
│   ├── server.js           # Express backend — upload, publish, SSE
│   ├── package.json
│   └── public/
│       ├── index.html
│       ├── app.js          # Frontend — form submission + SSE listener
│       └── style.css
├── C02-Broker/
│   ├── Dockerfile
│   ├── entrypoint.sh       # Starts RabbitMQ, creates admin user
│   ├── rabbitmq.conf
│   └── definitions.json    # Pre-seeds exchange, queues, bindings
├── C03-Master/
│   ├── Dockerfile          # Java 17 + TomEE + OpenMPI + compile aes_mpi.c
│   ├── entrypoint.sh       # SSH keygen → sshd → TomEE
│   ├── aes_mpi.c           # MPI+OpenMP AES program (rank 0 logic)
│   ├── pom.xml
│   └── src/main/java/com/bmp/
│       ├── RabbitMqBridge.java   # @Singleton @Startup — AMQP→JMS bridge + result publisher
│       └── BmpJobMDB.java        # @MessageDriven — drives the full processing pipeline
├── C04-Worker/
│   ├── Dockerfile          # OpenMPI + sshd + compile aes_mpi.c
│   ├── entrypoint.sh       # Wait for SSH key → install → start sshd
│   └── aes_mpi.c           # Identical to C03's copy (MPI requires same binary path)
└── C05-Storage/
    ├── Dockerfile
    ├── entrypoint.sh       # Start MySQL → init schema → start Node.js
    ├── init.sql            # Creates bmpstore DB and images table
    ├── server.js           # Express API — /health, /store, /download/:id
    └── package.json
```
