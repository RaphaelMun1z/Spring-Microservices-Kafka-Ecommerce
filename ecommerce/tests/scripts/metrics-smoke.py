"""Verify protected metrics directly without running Prometheus or Grafana."""
import argparse
import base64
import importlib.util
import json
import math
from pathlib import Path
import subprocess
import urllib.parse
import urllib.request
import uuid

spec = importlib.util.spec_from_file_location("bff_smoke", Path(__file__).with_name("bff-smoke.py"))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--service", choices=["api-gateway", "order-service", "inventory-service",
                                             "payment-service", "customer-service", "product-service", "bff"])
    options = parser.parse_args()
    container = smoke.hydra_container()
    fixture = json.loads(subprocess.check_output([
        "docker", "exec", container, "hydra", "create", "oauth2-client",
        "-e", "http://127.0.0.1:4445", "--id", "metrics-fixture-" + uuid.uuid4().hex,
        "--grant-type", "client_credentials", "--scope", "ops.read", "--audience",
        "https://ecommerce.example.invalid/api", "--access-token-strategy", "jwt",
        "--token-endpoint-auth-method", "client_secret_basic", "--format", "json"
    ]))
    basic = base64.b64encode((fixture["client_id"] + ":" + fixture["client_secret"]).encode()).decode()
    form = urllib.parse.urlencode({"grant_type": "client_credentials", "scope": "ops.read",
                                    "audience": "https://ecommerce.example.invalid/api"}).encode()
    request = urllib.request.Request("http://127.0.0.1:4444/oauth2/token", data=form,
                                    headers={"Authorization": "Basic " + basic,
                                             "Content-Type": "application/x-www-form-urlencoded"})
    with urllib.request.urlopen(request, timeout=15) as response:
        token = json.load(response)["access_token"]
    for service, port, route in [("api-gateway", 8765, "gateway"), ("order-service", 8300, "orders"),
                                 ("inventory-service", 8200, "inventory"), ("payment-service", 8400, "payments"),
                                 ("customer-service", 8100, None), ("product-service", 8150, None),
                                 ("bff", 8500, None)]:
        if options.service and options.service != service:
            continue
        def get(path):
            # Pass the token on stdin so a failed subprocess does not print it in its command line.
            command = 'IFS= read -r token; token=$(printf "%s" "$token" | tr -d \'\\r\'); exec wget -qO- --header "Authorization: Bearer $token" "$1"'
            return subprocess.check_output(["docker", "exec", "-i", container, "sh", "-ec", command,
                                            "sh", f"http://{service}:{port}{path}"],
                                           input=token + "\n", text=True)
        if service == "product-service":
            get("/api/products")
        get(f"/api/{route}/instance" if route else "/actuator/health")
        raw = get("/actuator/prometheus")
        keys = {line.split("{")[0].split(" ")[0] for line in raw.splitlines() if line and not line.startswith("#")}
        assert "http_server_requests_seconds_count" in keys, f"HTTP metrics missing for {service}"
        if service in {"order-service", "inventory-service", "payment-service"}:
            assert {"ecommerce_saga_outbox_pending", "ecommerce_saga_outbox_retry_pending",
                    "ecommerce_saga_outbox_oldest_seconds"} <= keys, f"Outbox metrics missing for {service}"
            assert "kafka_consumer_fetch_manager_records_lag_max" in keys, f"Kafka lag missing for {service}; lag metrics: {sorted(key for key in keys if 'lag' in key)}"
            metric = {"order-service": "orders", "inventory-service": "reservations",
                      "payment-service": "payments"}[service]
            name = f"ecommerce_{metric}_count"
            samples = [float(line.rsplit(" ", 1)[1]) for line in raw.splitlines()
                       if line.startswith(name + "{")]
            assert samples and all(math.isfinite(value) and value >= 0 for value in samples), (
                f"Business metrics missing or invalid for {service}")
        print(service, "metrics HTTP/Kafka/outbox OK" if service in {"order-service", "inventory-service", "payment-service"} else "metrics HTTP OK")


if __name__ == "__main__":
    main()
