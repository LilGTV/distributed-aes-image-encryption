package com.bmp;

import jakarta.ejb.ActivationConfigProperty;
import jakarta.ejb.EJB;
import jakarta.ejb.MessageDriven;
import jakarta.jms.BytesMessage;
import jakarta.jms.Message;
import jakarta.jms.MessageListener;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

@MessageDriven(
    activationConfig = {
        @ActivationConfigProperty(propertyName = "destinationType", propertyValue = "jakarta.jms.Queue"),
        @ActivationConfigProperty(propertyName = "destination",     propertyValue = "BmpJobsQueue")
    }
)
public class BmpJobMDB implements MessageListener {

    private static final Logger LOG = Logger.getLogger(BmpJobMDB.class.getName());
    private static final String C05_URL = "http://c05-storage:8081";
    private static final int    MPI_NP  = 2;

    @EJB
    private RabbitMqBridge bridge;

    @Override
    public void onMessage(Message message) {
        String correlationId = null;
        Path inputPath  = null;
        Path outputPath = null;

        try {
            BytesMessage bm = (BytesMessage) message;

            correlationId    = bm.getStringProperty("correlationId");
            String operation = bm.getStringProperty("operation");
            String mode      = bm.getStringProperty("mode");
            String hexKey    = bm.getStringProperty("hexKey");
            String filename  = bm.getStringProperty("filename");

            long bodyLength = bm.getBodyLength();
            byte[] bmpBytes = new byte[(int) bodyLength];
            bm.readBytes(bmpBytes);

            LOG.info("[MDB] Received job " + correlationId + " op=" + operation + " mode=" + mode);

            inputPath  = Path.of("/tmp", correlationId + "_input.bmp");
            outputPath = Path.of("/tmp", correlationId + "_output.bmp");
            Files.write(inputPath, bmpBytes);

            runMpi(inputPath.toString(), outputPath.toString(), hexKey, operation, mode);

            byte[] outputBytes = Files.readAllBytes(outputPath);

            int imageId = storeInC05(outputBytes, filename, operation, mode);

            bridge.publishResult(correlationId, imageId);

            LOG.info("[MDB] Job " + correlationId + " done, imageId=" + imageId);

        } catch (Exception e) {
            LOG.log(Level.SEVERE, "[MDB] Job failed: " + correlationId, e);
            throw new RuntimeException("MDB processing failed", e);
        } finally {
            delete(inputPath);
            delete(outputPath);
        }
    }

    private void runMpi(String input, String output, String hexKey, String operation, String mode)
            throws IOException, InterruptedException {
        String[] cmd = {
            "mpirun",
            "-np", String.valueOf(MPI_NP),
            "--allow-run-as-root",
            "--host", "c03-master:1,c04-worker:1",
            "--mca", "plm_rsh_agent", "ssh",
            "/opt/aes_mpi",
            input, output, hexKey, operation, mode
        };

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().put("OMPI_ALLOW_RUN_AS_ROOT", "1");
        pb.environment().put("OMPI_ALLOW_RUN_AS_ROOT_CONFIRM", "1");
        pb.redirectErrorStream(true);

        Process proc = pb.start();
        String mpiOut = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = proc.waitFor();

        if (exitCode != 0) {
            LOG.severe("[MDB] mpirun failed (exit " + exitCode + "):\n" + mpiOut);
            throw new RuntimeException("mpirun exited with code " + exitCode);
        }
        LOG.info("[MDB] mpirun output:\n" + mpiOut);
    }

    private int storeInC05(byte[] data, String filename, String operation, String mode)
            throws IOException, InterruptedException {
        String encodedName = URLEncoder.encode(filename, StandardCharsets.UTF_8);
        String url = C05_URL + "/store?filename=" + encodedName
                   + "&operation=" + operation
                   + "&mode=" + mode;

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest req = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .header("Content-Type", "application/octet-stream")
            .POST(HttpRequest.BodyPublishers.ofByteArray(data))
            .build();

        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            throw new RuntimeException("C05 /store returned HTTP " + resp.statusCode());
        }

        String body = resp.body();
        int i = body.indexOf("\"id\"");
        if (i < 0) throw new RuntimeException("Unexpected C05 response: " + body);
        i += 4;
        while (i < body.length() && !Character.isDigit(body.charAt(i))) i++;
        int j = i;
        while (j < body.length() && Character.isDigit(body.charAt(j))) j++;
        return Integer.parseInt(body.substring(i, j));
    }

    private static void delete(Path p) {
        if (p != null) { try { Files.deleteIfExists(p); } catch (IOException ignored) {} }
    }
}
