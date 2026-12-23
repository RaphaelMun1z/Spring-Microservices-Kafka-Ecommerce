"""Validacao real da stack Compose de observabilidade, sem alterar dados de negocio."""
import argparse
import base64
import json
import math
import secrets
import subprocess
import time
import urllib.parse
import urllib.request


PROMETHEUS = "http://127.0.0.1:9090"
GRAFANA = "http://127.0.0.1:3000"
TEMPO = "http://127.0.0.1:3200"
SERVICES = {"api-gateway": 8765, "order-service": 8300, "inventory-service": 8200,
            "payment-service": 8400, "product-service": 8150}
RULES = {"EcommerceServiceUnavailable", "EcommerceOutboxDelayed", "EcommerceHttpErrors"}


def get(url, headers=None):
    with urllib.request.urlopen(urllib.request.Request(url, headers=headers or {}), timeout=10) as response:
        return response.read()


def get_json(url, headers=None):
    return json.loads(get(url, headers))


def eventually(check, timeout=120):
    deadline = time.monotonic() + timeout
    while True:
        try:
            return check()
        except (AssertionError, OSError, ValueError):
            if time.monotonic() >= deadline:
                raise
            time.sleep(3)


def query(expression):
    result = get_json(PROMETHEUS + "/api/v1/query?" + urllib.parse.urlencode({"query": expression}))
    assert result["status"] == "success"
    return result["data"]["result"]


def verify_targets(services):
    expected = {f"{service}:{port}" for service, port in services.items()}
    targets = get_json(PROMETHEUS + "/api/v1/targets")["data"]["activeTargets"]
    actual = {target["labels"]["instance"] for target in targets
              if target["labels"].get("job") == "spring" and target["health"] == "up"}
    assert expected <= actual, f"Coleta ausente: {sorted(expected - actual)}"
    healthy_samples = {sample["metric"]["instance"] for sample in query('up{job="spring"}')
                       if float(sample["value"][1]) == 1}
    assert expected <= healthy_samples, f"Series up ausentes: {sorted(expected - healthy_samples)}"
    samples = query("http_server_requests_seconds_count")
    observed = {sample["metric"].get("application") or sample["metric"].get("exported_application")
                for sample in samples if math.isfinite(float(sample["value"][1]))}
    assert services.keys() <= observed, f"Metricas HTTP ausentes: {sorted(services.keys() - observed)}"
    for metric in ("ecommerce_saga_outbox_pending", "ecommerce_saga_outbox_retry_pending",
                   "ecommerce_saga_outbox_oldest_seconds", "kafka_consumer_fetch_manager_records_lag_max",
                   "ecommerce_orders_count", "ecommerce_reservations_count", "ecommerce_payments_count"):
        samples = query(metric)
        assert samples and all(math.isfinite(float(sample["value"][1])) for sample in samples), metric
    print("Prometheus: targets, HTTP, Kafka, outbox e estados de negocio conferidos", flush=True)


def verify_grafana():
    config = json.loads(subprocess.check_output([
        "docker", "compose", "--project-name", "ecommerce", "--profile", "observability", "config", "--format", "json"
    ]))
    password = config["services"]["grafana"]["environment"]["GF_SECURITY_ADMIN_PASSWORD"]
    assert password, "Credencial local Grafana ausente"
    basic = base64.b64encode(("admin:" + password).encode()).decode()
    headers = {"Authorization": "Basic " + basic}
    dashboard = get_json(GRAFANA + "/api/dashboards/uid/ecommerce-backend", headers)["dashboard"]
    panels = {panel["id"]: panel for panel in dashboard["panels"]}
    assert set(range(1, 9)) <= panels.keys(), "Paineis obrigatorios ausentes"
    for uid in ("prometheus", "tempo"):
        source = get_json(GRAFANA + "/api/datasources/uid/" + uid, headers)
        assert source["uid"] == uid
        health = get_json(GRAFANA + "/api/datasources/uid/" + uid + "/health", headers)
        assert health["status"].lower() == "ok", f"Datasource {uid} indisponivel"
    for panel_id in range(1, 9):
        panel = panels[panel_id]
        assert panel["datasource"]["uid"] == "prometheus"
        assert panel["targets"], f"Painel sem consultas: {panel_id}"
        for target in panel["targets"]:
            samples = query(target["expr"])
            # O painel de erros 5xx pode ficar vazio em um ambiente saudável.
            assert samples or panel_id == 2, f"Painel sem series: {panel['title']}"
            assert all(math.isfinite(float(sample["value"][1])) for sample in samples), panel["title"]
    print("Grafana: oito paineis, consultas e datasources Prometheus/Tempo conferidos", flush=True)


def verify_rules():
    groups = get_json(PROMETHEUS + "/api/v1/rules")["data"]["groups"]
    rules = {rule["name"]: rule for group in groups for rule in group["rules"]}
    assert RULES <= rules.keys(), f"Alertas ausentes: {sorted(RULES - rules.keys())}"
    assert all(rules[name]["health"] == "ok" for name in RULES)
    print("Prometheus: tres regras carregadas e avaliadas sem erro", flush=True)


def verify_trace(local, timeout):
    trace_id = secrets.token_hex(16)
    parent_id = secrets.token_hex(8)
    port = 8765 if local else 8500
    get(f"http://127.0.0.1:{port}/api/products?size=1",
        {"traceparent": f"00-{trace_id}-{parent_id}-01"})
    expected = {"api-gateway", "product-service"} if local else {"bff", "api-gateway", "product-service"}

    def trace_services():
        trace = get_json(TEMPO + "/api/traces/" + trace_id)
        batches = trace.get("batches", trace.get("resourceSpans", []))
        services = {attribute["value"]["stringValue"] for batch in batches
                    for attribute in batch["resource"]["attributes"]
                    if attribute["key"] == "service.name"}
        assert expected <= services, f"Servicos ausentes no trace: {sorted(expected - services)}"
        return services

    observed = eventually(trace_services, timeout)
    print(f"Tempo: trace {trace_id}, servicos {sorted(observed)}", flush=True)


def verify_logs(services):
    compose = ["docker", "compose", "--project-name", "ecommerce", "-f", "compose.yaml"]
    if "bff" in services:
        compose += ["-f", "compose.identity.yaml", "--profile", "bff", "--profile", "identity"]
    compose += ["--profile", "apps"]
    traces = {}
    for service in services:
        raw = subprocess.check_output(compose + ["logs", "--no-color", "--no-log-prefix", "--tail", "500", service], text=True)
        records = []
        for line in raw.splitlines():
            try:
                record = json.loads(line)
            except ValueError:
                continue
            if isinstance(record, dict) and "message" in record:
                records.append(record)
                if record.get("traceId") and record.get("spanId"):
                    traces.setdefault(record["traceId"], set()).add(service)
        assert records, f"Logs JSON ausentes: {service}"
        print(f"Logs {service}: {len(records)} registros JSON", flush=True)
    shared = [trace for trace, sources in traces.items() if len(sources) > 1]
    assert shared, "Nenhum traceId comum em logs recentes; execute uma operacao Saga de fixture com tracing habilitado."
    print(f"Logs: {len(shared)} traceIds compartilhados entre servicos", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--local", action="store_true", help="Perfil local, sem coleta autenticada")
    parser.add_argument("--ready-timeout", type=float, default=120, help="Prazo por verificacao em segundos")
    options = parser.parse_args()
    services = dict(SERVICES)
    if not options.local:
        services.update({"customer-service": 8100, "bff": 8500})
    for url in (PROMETHEUS + "/-/ready", GRAFANA + "/api/health", TEMPO + "/ready"):
        eventually(lambda: get(url), options.ready_timeout)
        print(f"HTTP 200 {url}", flush=True)
    eventually(lambda: verify_targets(services), options.ready_timeout)
    eventually(verify_grafana, options.ready_timeout)
    eventually(verify_rules, options.ready_timeout)
    verify_trace(options.local, options.ready_timeout)
    verify_logs(services)
    print("Observabilidade: cenarios aprovados", flush=True)


if __name__ == "__main__":
    main()
