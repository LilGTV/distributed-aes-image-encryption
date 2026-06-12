const form = document.getElementById("uploadForm");
const submitBtn = document.getElementById("submitBtn");
const statusDiv = document.getElementById("status");
const statusText = document.getElementById("statusText");
const resultDiv = document.getElementById("result");
const downloadLink = document.getElementById("downloadLink");
const errorDiv = document.getElementById("error");

function showError(msg) {
  errorDiv.textContent = msg;
  errorDiv.classList.remove("hidden");
  statusDiv.classList.add("hidden");
  submitBtn.disabled = false;
}

function reset() {
  errorDiv.classList.add("hidden");
  resultDiv.classList.add("hidden");
  statusDiv.classList.add("hidden");
}

form.addEventListener("submit", async (e) => {
  e.preventDefault();
  reset();

  const key = document.getElementById("key").value.trim();
  if (!/^[0-9a-fA-F]{32}$|^[0-9a-fA-F]{48}$|^[0-9a-fA-F]{64}$/.test(key)) {
    return showError(
      "AES key must be 32, 48, or 64 hex characters (128, 192, or 256 bits).",
    );
  }

  submitBtn.disabled = true;
  statusDiv.classList.remove("hidden");
  statusText.textContent = "Uploading…";

  const formData = new FormData(form);

  let correlationId;
  try {
    const res = await fetch("/upload", { method: "POST", body: formData });
    if (!res.ok) {
      const { error } = await res.json();
      return showError(`Upload failed: ${error}`);
    }
    ({ correlationId } = await res.json());
  } catch (err) {
    return showError(`Upload error: ${err.message}`);
  }

  statusText.textContent = "Processing on the cluster…";

  const sse = new EventSource(`/status/${correlationId}`);

  sse.onmessage = (event) => {
    sse.close();
    const { downloadUrl } = JSON.parse(event.data);
    statusDiv.classList.add("hidden");
    downloadLink.href = downloadUrl;
    resultDiv.classList.remove("hidden");
    submitBtn.disabled = false;
  };

  sse.onerror = () => {
    sse.close();
    showError(
      "Lost connection while waiting for result. The job may still be running.",
    );
  };
});
