import importlib.util
import json
from pathlib import Path
import unittest
from unittest.mock import patch


SCRIPT = Path(__file__).with_name("observability-smoke.py")
spec = importlib.util.spec_from_file_location("observability_smoke", SCRIPT)
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)
DASHBOARD = SCRIPT.parents[2] / "infrastructure/observability/grafana/ecommerce-dashboard.json"


class DashboardTests(unittest.TestCase):
    def setUp(self):
        self.dashboard = json.loads(DASHBOARD.read_text(encoding="utf-8"))
        self.config = {"services": {"grafana": {"environment": {"GF_SECURITY_ADMIN_PASSWORD": "fixture"}}}}

    def grafana_response(self, url, headers=None):
        if "/api/dashboards/" in url:
            return {"dashboard": self.dashboard}
        if url.endswith("/health"):
            return {"status": "OK"}
        return {"uid": url.rsplit("/", 1)[-1]}

    def verify(self, query):
        with patch.object(smoke.subprocess, "check_output", return_value=json.dumps(self.config)), \
                patch.object(smoke, "get_json", side_effect=self.grafana_response), \
                patch.object(smoke, "query", side_effect=query) as run_query:
            smoke.verify_grafana()
            return run_query.call_count

    @staticmethod
    def sample(expression):
        return [] if 'status=~"5.."' in expression else [{"value": [0, "1"]}]

    def test_all_dashboard_queries_with_no_http_errors(self):
        expected = sum(len(panel["targets"]) for panel in self.dashboard["panels"])
        self.assertEqual(self.verify(self.sample), expected)

    def test_missing_business_series_fails(self):
        def query(expression):
            return [] if expression == "ecommerce_payments_count" else self.sample(expression)

        with self.assertRaisesRegex(AssertionError, "Painel sem series"):
            self.verify(query)

    def test_nonfinite_outbox_sample_fails(self):
        def query(expression):
            return [{"value": [0, "NaN"]}] if expression == "ecommerce_saga_outbox_pending" else self.sample(expression)

        with self.assertRaisesRegex(AssertionError, "Outbox"):
            self.verify(query)

    def test_idle_kafka_consumer_displays_latest_partition_lag(self):
        def query(expression):
            if "kafka_consumer_fetch_manager_records_lag_max" in expression:
                return [{"value": [0, "NaN"]}]
            if "kafka_consumer_fetch_manager_records_lag" in expression:
                return [{"value": [0, "0"]}]
            return self.sample(expression)

        expected = sum(len(panel["targets"]) for panel in self.dashboard["panels"])
        self.assertEqual(self.verify(query), expected)

    def test_missing_panel_fails(self):
        self.dashboard["panels"].pop()
        with self.assertRaisesRegex(AssertionError, "Paineis obrigatorios"):
            self.verify(self.sample)


if __name__ == "__main__":
    unittest.main()
