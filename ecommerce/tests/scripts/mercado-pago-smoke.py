"""Aceite HTTP de sandbox via BFF. Exige o Payment em MERCADO_PAGO_MODE=test."""

import argparse
import importlib.util
import os
from pathlib import Path
import subprocess
import time
import uuid


spec = importlib.util.spec_from_file_location("bff_smoke", Path(__file__).with_name("bff-smoke.py"))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)


def require_test_container():
    compose = ["docker", "compose", "-p", "ecommerce", "-f", "compose.yaml",
               "-f", "compose.identity.yaml", "--profile", "apps", "--profile", "identity", "--profile", "bff"]
    result = subprocess.run(compose + ["exec", "-T", "payment-service", "printenv", "MERCADO_PAGO_MODE"],
                            capture_output=True, text=True, timeout=20)
    if result.returncode or result.stdout.strip() != "test":
        raise RuntimeError("Payment Service precisa estar em execução no modo test do Compose Ecommerce.")


def wait_for(opener, url, predicate, timeout):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        _, state, _ = smoke.request(opener, url)
        if predicate(state):
            return state
        time.sleep(2)
    raise AssertionError("Estado esperado não confirmado no prazo.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--payer-email", required=True, help="E-mail do pagador de sandbox")
    parser.add_argument("--method", choices=("pix", "card"), default="pix")
    parser.add_argument("--card-method", help="Bandeira do cartão de teste, conforme MercadoPago.js")
    parser.add_argument("--installments", type=int, default=1, choices=range(1, 37))
    parser.add_argument("--expect-card", choices=("approved", "rejected"), default="approved")
    parser.add_argument("--timeout", type=int, default=180)
    opts = parser.parse_args()
    if not __debug__ or opts.timeout <= 0:
        parser.error("Execute sem otimização e com timeout positivo.")
    payload = {"email": opts.payer_email, "state": "BR-SP"}
    if opts.method == "card":
        token = os.environ.get("MERCADO_PAGO_TEST_CARD_TOKEN")
        if not token or not opts.card_method:
            parser.error("Configure o token de cartão de teste no ambiente e informe --card-method.")
        payload.update(paymentMethodId=opts.card_method, cardToken=token, installments=opts.installments)
    require_test_container()
    opener = smoke.browser()
    smoke.wait_ready(opener, (smoke.KRATOS + "/health/ready", smoke.HYDRA + "/health/ready",
                              smoke.BFF + "/actuator/health/readiness"), opts.timeout)
    email, password, subject = smoke.create_identity()
    session = smoke.authenticate(opener, email, password, subject)
    csrf = {session["csrfHeader"]: session["csrfToken"]}
    order_url = None
    try:
        admin = smoke.fixture_headers(opener, ("catalog.manage", "inventory.manage", "payment.manage", "orders.admin"))
        product = "mp-sandbox-" + uuid.uuid4().hex
        smoke.request(opener, smoke.GATEWAY + "/api/products/" + product,
                      {"name": product, "unitPrice": 12.34, "active": True}, method="PUT", headers=admin)
        stock_url = smoke.GATEWAY + "/api/inventory/stock/" + product
        smoke.request(opener, stock_url + "/adjustments", {"adjustmentId": str(uuid.uuid4()), "delta": 2}, headers=admin)
        smoke.request(opener, smoke.BFF + "/api/customers/me", {"displayName": "Fixture MP"},
                      method="PUT", headers=csrf)
        _, address, _ = smoke.request(opener, smoke.BFF + "/api/customers/me/addresses",
            {"label": "Sandbox", "purpose": "BOTH", "recipient": "Fixture", "street": "Rua Exemplo",
             "number": "1", "city": "São Paulo", "region": "SP", "postalCode": "01000-000", "countryCode": "BR"},
            headers=csrf, expected=(201,))
        _, order, _ = smoke.request(opener, smoke.BFF + "/api/orders",
            {"items": [{"productId": product, "quantity": 1}], "shippingAddressId": address["id"],
             "paymentMethod": "PIX" if opts.method == "pix" else "CREDIT_CARD"},
            headers={**csrf, "Idempotency-Key": str(uuid.uuid4())}, expected=(201,))
        order_id = order["id"]
        order_url = smoke.BFF + "/api/orders/" + order_id
        checkout_url = smoke.BFF + "/api/payments/orders/" + order_id + "/checkout"
        wait_for(opener, order_url, lambda value: value["status"] == "AWAITING_PAYMENT", opts.timeout)
        smoke.request(smoke.browser(), checkout_url, expected=(401,))
        smoke.request(opener, checkout_url, payload, expected=(403,))
        _, initial, _ = smoke.request(opener, checkout_url)
        assert initial["status"] == "PENDING" and not initial["checkoutStarted"]
        smoke.request(opener, checkout_url, payload, headers=csrf, expected=(200, 503))
        pending = wait_for(opener, checkout_url,
            lambda value: bool(value.get("providerOrderId")) and
                (opts.method != "pix" or bool(value.get("pixCode")) and bool(value.get("pixQrCodeBase64"))),
            opts.timeout)
        assert pending["providerOrderId"].startswith("ORDTST"), "Order precisa ser de teste."
        assert pending["amount"] == 12.34 and pending["currency"] == "BRL"
        _, replay, _ = smoke.request(opener, checkout_url, payload, headers=csrf)
        assert replay["id"] == pending["id"] and replay["providerOrderId"] == pending["providerOrderId"]
        print("Checkout sandbox registrado; idempotência e conta de teste conferidas.", flush=True)
        if opts.method == "pix":
            assert pending["status"] == "PENDING"
            smoke.request(opener, order_url + "/cancel", {}, headers=csrf)
            wait_for(opener, order_url, lambda value: value["status"] == "CANCELLED", opts.timeout)
            wait_for(opener, checkout_url, lambda value: value["status"] == "CANCELLED", opts.timeout)
            expected_stock = 2
            print("Pix pendente, QR/copia e cola e cancelamento confirmados.", flush=True)
        elif opts.expect_card == "rejected":
            wait_for(opener, order_url, lambda value: value["status"] == "FAILED", opts.timeout)
            wait_for(opener, checkout_url, lambda value: value["status"] == "FAILED", opts.timeout)
            expected_stock = 2
            print("Recusa do cartão de teste confirmada; reserva compensada.", flush=True)
        else:
            wait_for(opener, order_url, lambda value: value["status"] == "COMPLETED", opts.timeout)
            smoke.request(opener, smoke.GATEWAY + "/api/orders/" + order_id + "/refund", {}, headers=admin)
            wait_for(opener, order_url, lambda value: value["status"] == "REFUNDED", opts.timeout)
            wait_for(opener, checkout_url, lambda value: value["status"] == "REFUNDED", opts.timeout)
            expected_stock = 1
            print("Cartão de teste aprovado, estoque confirmado e estorno integral confirmado.", flush=True)
        _, stock, _ = smoke.request(opener, stock_url, headers=admin)
        assert stock["availableQuantity"] == expected_stock
        print("RESULT=PASS sandbox Mercado Pago", flush=True)
    finally:
        # Preserve the fixture and order identifier for diagnosis on failure.
        if order_url:
            print("Pedido de fixture: " + order_url.rsplit("/", 1)[1], flush=True)
        smoke.request(opener, smoke.BFF + "/bff/logout", {}, headers=csrf, expected=(204, 502))


if __name__ == "__main__":
    main()
