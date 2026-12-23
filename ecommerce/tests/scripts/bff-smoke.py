"""Smoke HTTP local do BFF. Execute com start-dev.ps1 -Bff e Python 3.

Cria identidades, cliente de serviço e registros de negócio exclusivos de teste.
Os redirects para a interface externa são inspecionados, sem acessá-la.
"""

import argparse
import base64
import copy
from datetime import datetime, timedelta, timezone
import hashlib
import http.cookiejar
import json
import os
import re
import secrets
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid


KRATOS = "http://127.0.0.1:4433"
HYDRA = "http://127.0.0.1:4444"
BFF = "http://127.0.0.1:8500"
MAILPIT = "http://127.0.0.1:8025"
GATEWAY = "http://127.0.0.1:8765"
EXTERNAL_UI = "http://127.0.0.1:4200"
AUDIENCE = "https://ecommerce.example.invalid/api"
ALLOWED_ORIGINS = {KRATOS, HYDRA, BFF, MAILPIT, GATEWAY}
BUYER_SCOPES = ("openid", "offline_access", "orders.read", "orders.write", "customers.read", "customers.write")
ADDITIONAL_BUYER_SCOPES = ("openid", "orders.read", "orders.write", "customers.read", "customers.write")
BUYER_FIXTURE_CALLBACK = EXTERNAL_UI + "/auth/buyer-validation-callback"


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def browser():
    return urllib.request.build_opener(
        NoRedirect(), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar())
    )


def cookies(opener):
    return next(handler.cookiejar for handler in opener.handlers
                if isinstance(handler, urllib.request.HTTPCookieProcessor))


def request(opener, url, body=None, *, method=None, headers=None, expected=(200,),
            accept="application/json", form=False):
    parsed = urllib.parse.urlsplit(url)
    origin = f"{parsed.scheme}://{parsed.netloc}"
    if origin not in ALLOWED_ORIGINS:
        raise AssertionError("Somente endpoints locais do backend são permitidos")
    request_headers = {"Accept": accept}
    if origin in {KRATOS, BFF}:
        request_headers["Origin"] = EXTERNAL_UI
    if headers:
        request_headers.update(headers)
    data = None
    if body is not None:
        request_headers["Content-Type"] = (
            "application/x-www-form-urlencoded" if form else "application/json"
        )
        data = (urllib.parse.urlencode(body) if form else json.dumps(body)).encode()
    req = urllib.request.Request(url, data=data, headers=request_headers, method=method)
    try:
        response = opener.open(req, timeout=20)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        status = response.code
        raw = response.read()
        try:
            result = json.loads(raw)
        except ValueError:
            result = {}
        if status not in expected:
            raise AssertionError(f"HTTP {status} inesperado em {parsed.path}; esperado {expected}")
        return status, result, response.headers


def query(url, key):
    return urllib.parse.parse_qs(urllib.parse.urlsplit(url).query)[key][0]


def csrf(flow):
    return next(node["attributes"]["value"] for node in flow["ui"]["nodes"]
                if node["attributes"].get("name") == "csrf_token")


def mail_ids(opener, email):
    _, result, _ = request(opener, MAILPIT + "/api/v1/messages")
    return {message["ID"] for message in result.get("messages", [])
            if any(address.get("Address") == email for address in message.get("To", []))}


def wait_code(opener, previous, email):
    for _ in range(30):
        new_messages = mail_ids(opener, email) - previous
        if new_messages:
            _, message, _ = request(opener, MAILPIT + "/api/v1/message/" + next(iter(new_messages)))
            codes = re.findall(r"(?<!\d)\d{6}(?!\d)", message.get("Text", ""))
            if not codes:
                codes = re.findall(r"(?<!\d)\d{6}(?!\d)", message.get("HTML", ""))
            assert codes, "Mensagem de teste sem código"
            return codes[0]
        time.sleep(1)
    raise AssertionError("Código Mailpit não recebido")


def create_identity():
    opener = browser()
    email = f"bff-smoke-{uuid.uuid4().hex}@example.invalid"
    password = "Dev-" + secrets.token_urlsafe(24) + "-9a!"
    _, flow, _ = request(opener, KRATOS + "/self-service/registration/browser")
    _, registration, _ = request(opener, flow["ui"]["action"], {
        "method": "password", "password": password, "traits": {"email": email}, "csrf_token": csrf(flow)
    })
    subject = registration["identity"]["id"]
    # A inscrição dispara uma mensagem. Aguarde-a antes de pedir o novo código.
    wait_code(opener, set(), email)
    _, flow, _ = request(opener, KRATOS + "/self-service/verification/browser")
    before = mail_ids(opener, email)
    _, flow, _ = request(opener, flow["ui"]["action"], {
        "method": "code", "email": email, "csrf_token": csrf(flow)
    })
    code = wait_code(opener, before, email)
    _, verification, _ = request(opener, flow["ui"]["action"], {
        "method": "code", "code": code, "csrf_token": csrf(flow)
    }, expected=(200, 422))
    assert verification["state"] == "passed_challenge"
    print("Kratos: cadastro e e-mail verificado")
    return email, password, subject


def follow_to_external(opener, redirect):
    for _ in range(5):
        if redirect.startswith(EXTERNAL_UI + "/"):
            return redirect
        _, _, headers = request(opener, redirect, expected=(302, 303), accept="text/html")
        redirect = headers["Location"]
    raise AssertionError("Redirecionamento externo esperado não encontrado")


def login_to_consent(opener, auth, email, password, subject):
    _, _, headers = request(opener, auth, expected=(302, 303), accept="text/html")
    login = headers["Location"]
    assert login.startswith(KRATOS + "/")
    status, flow, headers = request(opener, login, expected=(200, 302, 303, 422))
    if status in (302, 303, 422):
        external = headers.get("Location") or flow["redirect_browser_to"]
        assert external.startswith(EXTERNAL_UI + "/auth/login")
        _, flow, _ = request(opener, KRATOS + "/self-service/login/flows?id=" + query(external, "flow"))
    _, result, headers = request(opener, flow["ui"]["action"], {
        "method": "password", "identifier": email, "password": password, "csrf_token": csrf(flow)
    }, expected=(200, 302, 303, 422))
    redirect = headers.get("Location") or result.get("redirect_browser_to")
    if not redirect:
        redirect = next(action["redirect_browser_to"] for action in result.get("continue_with", [])
                        if action["action"] == "redirect_browser_to")
    _, identity_session, _ = request(opener, KRATOS + "/sessions/whoami")
    assert identity_session["active"] and identity_session["identity"]["id"] == subject
    redirect = follow_to_external(opener, redirect)
    assert redirect.startswith(EXTERNAL_UI + "/auth/consent")
    return query(redirect, "consent_challenge")


def approve_consent(opener, challenge, client_id, scopes):
    _, session, headers = request(opener, BFF + "/bff/session")
    assert headers.get("Access-Control-Allow-Origin") == EXTERNAL_UI and not session["authenticated"]
    consent_url = BFF + "/bff/consent?consent_challenge=" + urllib.parse.quote(challenge, safe="")
    request(browser(), consent_url, expected=(401,))
    _, consent, _ = request(opener, consent_url)
    assert consent["clientId"] == client_id and set(consent["scopes"]) == set(scopes)
    decision = {"consentChallenge": challenge, "accept": True}
    request(opener, BFF + "/bff/consent", decision, expected=(403,))
    _, result, _ = request(opener, BFF + "/bff/consent", decision,
                           headers={session["csrfHeader"]: session["csrfToken"]})
    return result["redirectUrl"]


def authenticate(opener, email, password, subject):
    _, _, headers = request(opener, BFF + "/oauth2/authorization/ecommerce", expected=(302, 303), accept="text/html")
    auth = headers["Location"]
    assert query(auth, "code_challenge_method") == "S256" and query(auth, "state") and query(auth, "nonce")
    challenge = login_to_consent(opener, auth, email, password, subject)
    redirect = approve_consent(opener, challenge, query(auth, "client_id"), BUYER_SCOPES)
    follow_to_external(opener, redirect)
    _, session, _ = request(opener, BFF + "/bff/session")
    assert session["authenticated"] and session["subject"] == subject
    assert not {"accessToken", "refreshToken", "idToken"}.intersection(session)
    print("OIDC: PKCE, consentimento protegido, callback e sessão BFF")
    return session


def hydra_container():
    containers = subprocess.check_output([
        "docker", "ps", "--filter", "label=com.docker.compose.project=ecommerce",
        "--filter", "label=com.docker.compose.service=hydra", "--format", "{{.ID}}"
    ], text=True).splitlines()
    if len(containers) != 1:
        raise AssertionError("Hydra exclusivo do Compose Ecommerce não identificado")
    container = containers[0]
    labels = subprocess.check_output([
        "docker", "inspect", "--format",
        '{{index .Config.Labels "com.docker.compose.project"}}|{{index .Config.Labels "com.docker.compose.service"}}',
        container
    ], text=True).strip()
    if labels != "ecommerce|hydra":
        raise AssertionError("Container Hydra sem vínculo exclusivo ao Ecommerce")
    return container


def fixture_headers(opener, scopes):
    container = hydra_container()
    client_id = "bff-validation-" + uuid.uuid4().hex
    client = json.loads(subprocess.check_output([
        "docker", "exec", container, "hydra", "create", "oauth2-client",
        "-e", "http://127.0.0.1:4445", "--id", client_id, "--grant-type", "client_credentials",
        "--scope", ",".join(scopes), "--audience", AUDIENCE,
        "--access-token-strategy", "jwt", "--token-endpoint-auth-method", "client_secret_basic", "--format", "json"
    ]))
    basic = base64.b64encode((client["client_id"] + ":" + client["client_secret"]).encode()).decode()
    _, tokens, _ = request(opener, HYDRA + "/oauth2/token", {
        "grant_type": "client_credentials", "scope": " ".join(scopes), "audience": AUDIENCE
    }, headers={"Authorization": "Basic " + basic}, form=True)
    return {"Authorization": "Bearer " + tokens["access_token"]}


def buyer_fixture(client_id, email, password, subject, *, authorized):
    """Obtain a real buyer token, or prove an unlisted client cannot consent."""
    client = json.loads(subprocess.check_output([
        "docker", "exec", hydra_container(), "hydra", "create", "oauth2-client",
        "-e", "http://127.0.0.1:4445", "--id", client_id, "--grant-type", "authorization_code",
        "--response-type", "code", "--redirect-uri", BUYER_FIXTURE_CALLBACK,
        "--scope", ",".join(ADDITIONAL_BUYER_SCOPES), "--audience", AUDIENCE,
        "--access-token-strategy", "jwt", "--token-endpoint-auth-method", "client_secret_basic", "--format", "json"
    ]))
    assert client["client_id"] == client_id
    opener = browser()
    verifier = secrets.token_urlsafe(48)
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode("ascii")).digest()).decode("ascii").rstrip("=")
    state = secrets.token_urlsafe(32)
    auth = HYDRA + "/oauth2/auth?" + urllib.parse.urlencode({
        "client_id": client_id, "response_type": "code", "redirect_uri": BUYER_FIXTURE_CALLBACK,
        "scope": " ".join(ADDITIONAL_BUYER_SCOPES), "audience": AUDIENCE, "state": state,
        "nonce": secrets.token_urlsafe(32), "code_challenge": challenge, "code_challenge_method": "S256"
    })
    consent_challenge = login_to_consent(opener, auth, email, password, subject)
    if not authorized:
        _, session, _ = request(opener, BFF + "/bff/session")
        request(opener, BFF + "/bff/consent?consent_challenge=" + urllib.parse.quote(consent_challenge, safe=""),
                expected=(403,))
        request(opener, BFF + "/bff/consent", {"consentChallenge": consent_challenge, "accept": True},
                headers={session["csrfHeader"]: session["csrfToken"]}, expected=(403,))
        logout_identity(opener)
        print("OIDC: cliente fora da lista recusado no consentimento")
        return None

    redirect = approve_consent(opener, consent_challenge, client_id, ADDITIONAL_BUYER_SCOPES)
    callback = follow_to_external(opener, redirect)
    parsed = urllib.parse.urlsplit(callback)
    assert parsed._replace(query="", fragment="").geturl() == BUYER_FIXTURE_CALLBACK
    assert not parsed.fragment and query(callback, "state") == state
    basic = base64.b64encode((client_id + ":" + client["client_secret"]).encode()).decode()
    _, tokens, _ = request(opener, HYDRA + "/oauth2/token", {
        "grant_type": "authorization_code", "code": query(callback, "code"),
        "redirect_uri": BUYER_FIXTURE_CALLBACK, "code_verifier": verifier
    }, headers={"Authorization": "Basic " + basic}, form=True)
    _, session, _ = request(opener, BFF + "/bff/session")
    assert not session["authenticated"], "Consentimento de outro cliente não pode estabelecer sessão BFF"
    print("OIDC: cliente adicional autorizado e token recebido pelo próprio cliente")
    return opener, {"Authorization": "Bearer " + tokens["access_token"]}, basic


def logout_identity(opener):
    _, flow, _ = request(opener, KRATOS + "/self-service/logout/browser")
    request(opener, flow["logout_url"], expected=(200, 204))


def close_buyer_fixture(fixture):
    opener, bearer, basic = fixture
    try:
        request(opener, HYDRA + "/oauth2/revoke", {
            "token": bearer["Authorization"].removeprefix("Bearer "), "token_type_hint": "access_token"
        }, headers={"Authorization": "Basic " + basic}, form=True, expected=(200,))
    finally:
        logout_identity(opener)


def wait_order(opener, order_id, state):
    for _ in range(45):
        _, order, _ = request(opener, BFF + "/api/orders/" + order_id)
        if order["status"] == state:
            return order
        time.sleep(1)
    raise AssertionError(f"Pedido não atingiu {state}")


def checkout(opener, session, subject, other, other_session, foreign_address_id, additional_buyer=None):
    admin = fixture_headers(opener, ("catalog.manage", "inventory.manage", "payment.manage", "orders.read", "orders.admin"))
    reader = fixture_headers(opener, ("orders.read",))
    other_headers = {other_session["csrfHeader"]: other_session["csrfToken"]}
    product = "bff-smoke-" + uuid.uuid4().hex
    family = "family-smoke-" + uuid.uuid4().hex
    sibling = "sku-smoke-" + uuid.uuid4().hex
    family_url = GATEWAY + "/api/product-families/" + family
    request(opener, family_url, {"name": "Fixture family"}, method="PUT", headers=reader, expected=(403,))
    request(opener, family_url, {"name": "Fixture family"}, method="PUT", headers=admin)
    request(opener, BFF + "/api/product-families/" + family, expected=(404,))
    sku = {"familyId": family, "brand": "Fixture", "weightGrams": 250, "lengthMm": 300,
           "widthMm": 200, "heightMm": 30, "ncm": "61091000", "attributes": {"Cor": "Azul", "Tamanho": "M"},
           "imageUrls": ["https://example.invalid/fixture.jpg"]}
    category = "category-smoke-" + uuid.uuid4().hex
    request(opener, GATEWAY + "/api/categories/" + category, {"name": "Fixture"}, method="PUT", expected=(401,))
    request(opener, GATEWAY + "/api/categories/" + category, {"name": "Fixture"},
            method="PUT", headers=reader, expected=(403,))
    request(opener, GATEWAY + "/api/categories/" + category, {"name": "Fixture"}, method="PUT", headers=admin)
    request(opener, GATEWAY + "/api/products/" + product, {
        "name": product, "unitPrice": 12.34, "active": True, "sku": sku
    }, method="PUT", headers=admin)
    request(opener, GATEWAY + "/api/products/" + sibling, {
        "name": sibling, "unitPrice": 19.90, "active": True,
        "sku": {**sku, "attributes": {"Cor": "Azul", "Tamanho": "G"}}
    }, method="PUT", headers=admin)
    _, family_read, _ = request(opener, BFF + "/api/product-families/" + family)
    assert family_read["id"] == family
    _, variants, _ = request(opener, BFF + "/api/product-families/" + family + "/variants")
    assert {item["id"] for item in variants["content"]} == {product, sibling}
    request(opener, BFF + "/api/products/" + family, expected=(404,))
    request(opener, BFF + "/api/product-families/admin/list", expected=(403,))
    request(opener, GATEWAY + "/api/products/" + product + "/category", {"categoryId": category}, method="PUT", headers=admin)
    parent = "category-parent-" + uuid.uuid4().hex
    secondary = "category-secondary-" + uuid.uuid4().hex
    for category_id in (parent, secondary):
        request(opener, GATEWAY + "/api/categories/" + category_id, {"name": "Fixture"}, method="PUT", headers=admin)
    parent_url = GATEWAY + "/api/categories/" + category + "/parent"
    request(opener, parent_url, {"parentId": parent}, method="PUT", headers=reader, expected=(403,))
    request(opener, parent_url, {"parentId": parent}, method="PUT", headers=admin)
    request(opener, GATEWAY + "/api/categories/" + parent + "/parent", {"parentId": category},
            method="PUT", headers=admin, expected=(400,))
    categories_url = GATEWAY + "/api/products/" + product + "/categories"
    request(opener, categories_url, {"categoryIds": [category, secondary]}, method="PUT", headers=reader, expected=(403,))
    _, classified, _ = request(opener, categories_url, {"categoryIds": [category, secondary]}, method="PUT", headers=admin)
    assert classified["categoryId"] == category and classified["categoryIds"] == [category, secondary]
    _, hierarchy, _ = request(opener, BFF + "/api/products?categoryId=" + parent)
    assert hierarchy["page"]["totalElements"] == 1 and hierarchy["content"][0]["id"] == product
    _, secondary_catalog, _ = request(opener, BFF + "/api/products?categoryId=" + secondary)
    assert secondary_catalog["page"]["totalElements"] == 1 and secondary_catalog["content"][0]["id"] == product
    _, catalog, _ = request(opener, BFF + "/api/products?categoryId=" + category)
    assert len(catalog["content"]) == 1 and catalog["content"][0]["id"] == product
    assert catalog["content"][0]["unitPrice"] == 12.34 and catalog["content"][0]["currency"] == "BRL"
    _, stock, _ = request(opener, BFF + "/api/inventory/availability/" + product)
    assert not stock["inStock"]
    stock_url = GATEWAY + "/api/inventory/stock/" + product
    request(opener, stock_url, headers=reader, expected=(403,))
    location = "location-smoke-" + uuid.uuid4().hex
    request(opener, GATEWAY + "/api/inventory/locations/" + location, {"name": "Fixture local"},
            method="PUT", headers=reader, expected=(403,))
    request(opener, GATEWAY + "/api/inventory/locations/" + location, {"name": "Fixture local"},
            method="PUT", headers=admin)
    request(opener, stock_url + "/adjustments", {"adjustmentId": str(uuid.uuid4()), "delta": 1}, headers=admin)
    request(opener, stock_url + "/adjustments", {"adjustmentId": str(uuid.uuid4()), "delta": 2, "locationId": location},
            headers=admin)
    request(opener, stock_url + "/adjustments", {"adjustmentId": str(uuid.uuid4()), "delta": 5, "locationId": location,
                                             "condition": "DAMAGED"}, headers=admin)
    _, sibling_stock, _ = request(opener, BFF + "/api/inventory/availability/" + sibling)
    assert not sibling_stock["inStock"]
    _, stock, _ = request(opener, BFF + "/api/inventory/availability/" + product)
    assert stock["inStock"]
    body = {"items": [{"productId": product, "quantity": 2}], "paymentMethod": "PIX"}
    request(opener, BFF + "/api/orders", body, expected=(403,))
    csrf_headers = {session["csrfHeader"]: session["csrfToken"]}
    request(opener, BFF + "/api/orders", body, headers=csrf_headers, expected=(400,))
    request(opener, BFF + "/api/orders", {**body, "shippingAddressId": foreign_address_id},
            headers=csrf_headers, expected=(404,))
    address_url = BFF + "/api/customers/me/addresses"
    address = {"label": "Checkout", "purpose": "BOTH", "recipient": "Fixture",
               "street": "Street", "number": "10", "city": "São Paulo", "region": "SP",
               "postalCode": "01000-000", "countryCode": "BR"}
    _, billing, _ = request(opener, address_url, {**address, "purpose": "BILLING"},
                            headers=csrf_headers, expected=(201,))
    request(opener, BFF + "/api/orders", {**body, "shippingAddressId": billing["id"]},
            headers=csrf_headers, expected=(400,))
    _, shipping, _ = request(opener, address_url, address, headers=csrf_headers, expected=(201,))
    body.update(shippingAddressId=shipping["id"], billingAddressId=shipping["id"])
    request(opener, BFF + "/api/orders", {**body, "items": [{"productId": family, "quantity": 1}]},
            headers=csrf_headers, expected=(404,))
    if additional_buyer:
        additional, bearer, _ = additional_buyer
        _, profile, _ = request(additional, GATEWAY + "/api/customers/me", headers=bearer)
        assert profile["subject"] == subject
        _, own_address, _ = request(additional, GATEWAY + "/api/customers/me/addresses/" + shipping["id"], headers=bearer)
        assert own_address["id"] == shipping["id"]
        request(additional, GATEWAY + "/api/customers/me/addresses/" + foreign_address_id,
                headers=bearer, expected=(404,))
    discounts_url = GATEWAY + "/api/orders/admin/discounts"
    request(opener, discounts_url, headers=reader, expected=(403,))
    request(opener, BFF + "/api/orders/admin/discounts", headers=csrf_headers, expected=(403,))
    now = datetime.now(timezone.utc)
    terms = {"name": "Fixture", "productId": product, "startsAt": (now - timedelta(minutes=1)).isoformat(),
             "endsAt": (now + timedelta(hours=2)).isoformat(), "stackable": True}
    _, promotion, _ = request(opener, discounts_url, {**terms, "kind": "PERCENT", "value": 10},
                              headers=admin, expected=(201,))
    code = "SMOKE-" + uuid.uuid4().hex[:16]
    _, coupon, _ = request(opener, discounts_url, {**terms, "kind": "FIXED", "value": 3, "couponCode": code,
                                                  "maxUses": 1, "maxUsesPerCustomer": 1}, headers=admin, expected=(201,))
    body["couponCode"] = code.lower()
    request(opener, BFF + "/api/orders/quote", body, expected=(403,))
    _, quoted, _ = request(opener, BFF + "/api/orders/quote", body, headers=csrf_headers)
    assert quoted["pricing"]["subtotal"] == 24.68 and quoted["pricing"]["discountAmount"] == 5.47
    assert quoted["pricing"]["totalAmount"] == 19.21 and quoted["pricing"]["shippingAmount"] is None
    assert [item["ruleId"] for item in quoted["pricing"]["discounts"]] == [promotion["id"], coupon["id"]]
    request(opener, BFF + "/api/orders", {**body, "expectedTotal": 24.68}, headers=csrf_headers, expected=(409,))
    insufficient = {**body, "items": [{"productId": product, "quantity": 4}]}
    failure_headers = {**csrf_headers, "Idempotency-Key": str(uuid.uuid4())}
    _, rejected, _ = request(opener, BFF + "/api/orders", insufficient, headers=failure_headers, expected=(201,))
    rejected_id = rejected["id"]
    try:
        rejected = wait_order(opener, rejected_id, "FAILED")
        assert rejected["failureReason"] == "INVENTORY_REJECTED"
        request(opener, GATEWAY + "/api/payments/orders/" + rejected_id, headers=admin, expected=(404,))
        _, unchanged_stock, _ = request(opener, stock_url, headers=admin)
        assert unchanged_stock["availableQuantity"] == 3
        _, replay, _ = request(opener, BFF + "/api/orders", insufficient, headers=failure_headers, expected=(201,))
        assert replay["id"] == rejected_id and replay["status"] == "FAILED"
    finally:
        request(opener, BFF + "/api/orders/" + rejected_id + "/cancel", {}, headers=csrf_headers)
    print("Estoque insuficiente: pedido FAILED, sem pagamento, saldo preservado e replay idempotente")
    request(opener, BFF + "/api/products/" + product, {"name": product, "unitPrice": 1, "active": True},
            method="PUT", headers=csrf_headers, expected=(403,))
    request(opener, BFF + "/api/inventory/stock/" + product + "/adjustments",
            {"adjustmentId": str(uuid.uuid4()), "delta": 10}, headers=csrf_headers, expected=(403,))
    _, quoted, _ = request(opener, BFF + "/api/orders/quote", body, headers=csrf_headers)
    assert quoted["pricing"]["totalAmount"] == 19.21, "Compensação deve liberar o único uso do cupom"
    body["expectedTotal"] = quoted["pricing"]["totalAmount"]
    creation_headers = {**csrf_headers, "Idempotency-Key": str(uuid.uuid4())}
    _, order, _ = request(opener, BFF + "/api/orders", body, headers=creation_headers, expected=(201,))
    order_id = order["id"]
    try:
        assert order["customerId"] == subject and order["totalAmount"] == 19.21
        assert order["pricing"] == quoted["pricing"]
        request(opener, BFF + "/api/orders/quote", body, headers=csrf_headers, expected=(400,))
        for rule in (promotion, coupon):
            request(opener, discounts_url + "/" + rule["id"] + "/deactivate", {}, headers=admin, expected=(204,))
        snapshot = order["items"][0]["sku"]
        assert snapshot["familyId"] == family and snapshot["attributes"] == {"cor": "Azul", "tamanho": "M"}
        assert snapshot["ncm"] == "61091000" and snapshot["weightGrams"] == 250
        assert order["shippingAddress"]["addressId"] == shipping["id"] and order["shippingAddress"]["number"] == "10"
        assert order["billingAddress"] == order["shippingAddress"]
        request(opener, address_url + "/" + shipping["id"], {**address, "number": "20"},
                method="PUT", headers=csrf_headers)
        request(opener, address_url + "/" + shipping["id"] + "/archive", {},
                headers=csrf_headers, expected=(204,))
        request(opener, BFF + "/api/orders", body, headers=csrf_headers, expected=(404,))
        request(opener, GATEWAY + "/api/products/" + product, {
            "name": product, "unitPrice": 99.00, "active": True,
            "sku": {**sku, "attributes": {"Cor": "Verde", "Tamanho": "M"}}
        }, method="PUT", headers=admin)
        request(opener, GATEWAY + "/api/products/" + product + "/deactivate", {}, headers=admin)
        request(opener, BFF + "/api/products/" + product, expected=(404,))
        _, repeated, _ = request(opener, BFF + "/api/orders", body, headers=creation_headers, expected=(201,))
        assert repeated["id"] == order_id and repeated["shippingAddress"]["number"] == "10"
        assert repeated["totalAmount"] == 19.21 and repeated["items"][0]["sku"] == snapshot
        assert repeated["pricing"] == order["pricing"]
        request(opener, BFF + "/api/orders", {**body, "billingAddressId": billing["id"]},
                headers=creation_headers, expected=(409,))
        request(opener, GATEWAY + "/api/orders/" + order_id, headers=reader, expected=(404,))
        request(opener, GATEWAY + "/internal/bff/api/orders/" + order_id + "/cancel", {},
                headers=reader, expected=(403,))
        request(other, BFF + "/api/orders/" + order_id, expected=(404,))
        request(other, BFF + "/api/orders/" + order_id + "/cancel", {}, headers=other_headers, expected=(404,))
        _, others, _ = request(other, BFF + "/api/orders")
        assert all(item["id"] != order_id for item in others["content"])
        _, inspected, _ = request(opener, GATEWAY + "/api/orders/" + order_id, headers=admin)
        assert inspected["customerId"] == subject
        wait_order(opener, order_id, "AWAITING_PAYMENT")
        _, payment, _ = request(opener, GATEWAY + "/api/payments/orders/" + order_id, headers=admin)
        assert payment["status"] == "PENDING" and payment["amount"] == 19.21
        request(opener, GATEWAY + "/api/payments/orders/" + order_id, headers=reader, expected=(403,))
        _, stock, _ = request(opener, stock_url, headers=admin)
        assert stock["availableQuantity"] == 1
        _, reservation, _ = request(opener, GATEWAY + "/api/inventory/reservations/" + order_id, headers=admin)
        assert reservation["allocations"] == [{"productId": product, "locationId": location, "quantity": 2}]
        if additional_buyer:
            additional, bearer, _ = additional_buyer
            _, owned, _ = request(additional, GATEWAY + "/api/orders/" + order_id, headers=bearer)
            assert owned["id"] == order_id and owned["customerId"] == subject
            _, repeated, _ = request(additional, GATEWAY + "/api/orders", body,
                                     headers={**bearer, "Idempotency-Key": creation_headers["Idempotency-Key"]},
                                     expected=(201,))
            assert repeated["id"] == order_id and repeated["shippingAddress"]["number"] == "10"
            request(additional, GATEWAY + "/api/payments/orders/" + order_id, headers=bearer, expected=(403,))
            request(additional, GATEWAY + "/api/orders/" + order_id + "/cancel", {}, headers=bearer)
            print("Cliente OAuth adicional: perfil e pedido próprios, endereço alheio recusado, replay e cancelamento")
        print("Pedido autenticado: CSRF, proprietário, descontos, cupom, idempotência, reserva Kafka")
    finally:
        request(opener, BFF + "/api/orders/" + order_id + "/cancel", {}, headers=csrf_headers)
    wait_order(opener, order_id, "CANCELLED")
    _, payment, _ = request(opener, GATEWAY + "/api/payments/orders/" + order_id, headers=admin)
    assert payment["status"] == "CANCELLED"
    _, stock, _ = request(opener, stock_url, headers=admin)
    assert stock["availableQuantity"] == 3
    _, balances, _ = request(opener, stock_url + "/locations", headers=admin)
    assert {(balance["locationId"], balance["condition"]): balance["availableQuantity"] for balance in balances} == {
        ("principal", "SELLABLE"): 1, (location, "SELLABLE"): 2, (location, "DAMAGED"): 5}
    print("Cancelamento e saldo restaurado")


def customer_profile(opener, session, subject):
    url = BFF + "/api/customers/me"
    headers = {session["csrfHeader"]: session["csrfToken"]}
    request(browser(), url, expected=(401,))
    request(opener, url, expected=(404,))
    profile = {"displayName": "Fixture customer", "phone": "123"}
    request(opener, url, profile, method="PUT", expected=(403,))
    _, saved, _ = request(opener, url, profile, method="PUT", headers=headers)
    assert saved["subject"] == subject and saved["displayName"] == profile["displayName"]
    request(opener, url, {"displayName": ""}, method="PUT", headers=headers, expected=(400,))
    request(opener, GATEWAY + "/api/customers/me",
            headers=fixture_headers(opener, ("customers.read",)), expected=(401,))
    address = {"label": "Home", "purpose": "BOTH", "recipient": "Fixture",
               "street": "Street", "number": "1", "city": "São Paulo", "region": "SP",
               "postalCode": "01000000", "countryCode": "BR", "defaultShipping": True, "defaultBilling": True}
    _, created, _ = request(opener, url + "/addresses", address, headers=headers, expected=(201,))
    assert created["postalCode"] == "01000-000" and created["defaultShipping"] and created["defaultBilling"]
    address_url = url + "/addresses/" + created["id"]
    _, listed, _ = request(opener, url + "/addresses")
    assert len(listed["content"]) == 1
    address["number"] = "2"
    _, changed, _ = request(opener, address_url, address, method="PUT", headers=headers)
    assert changed["number"] == "2"
    _, shipping, _ = request(opener, url + "/addresses", {**address, "purpose": "SHIPPING", "defaultBilling": False},
                             headers=headers, expected=(201,))
    _, billing, _ = request(opener, url + "/addresses", {**address, "purpose": "BILLING", "defaultShipping": False},
                            headers=headers, expected=(201,))
    request(opener, url + "/addresses", address, headers=headers, expected=(409,))
    _, changed, _ = request(opener, address_url)
    assert not changed["defaultShipping"] and not changed["defaultBilling"]
    request(opener, url + "/addresses/" + shipping["id"] + "/archive", {}, headers=headers, expected=(204,))
    request(opener, url + "/addresses/" + billing["id"] + "/archive", {}, headers=headers, expected=(204,))
    other = browser()
    email, password, other_subject = create_identity()
    other_session = authenticate(other, email, password, other_subject)
    mixed = browser()
    for source, name in ((opener, "ECOMMERCE_BFF_SESSION"), (other, "ory_kratos_session")):
        cookie = next(cookie for cookie in cookies(source) if cookie.name == name)
        cookies(mixed).set_cookie(copy.copy(cookie))
    _, mixed_session, _ = request(mixed, BFF + "/bff/session")
    assert not mixed_session["authenticated"]
    request(mixed, BFF + "/api/orders", expected=(401,))
    other_headers = {other_session["csrfHeader"]: other_session["csrfToken"]}
    request(other, url, profile, method="PUT", headers=other_headers)
    request(other, address_url, expected=(404,))
    request(other, address_url, address, method="PUT", headers=other_headers, expected=(404,))
    request(other, address_url + "/archive", {}, headers=other_headers, expected=(404,))
    _, foreign_address, _ = request(other, url + "/addresses", address, headers=other_headers, expected=(201,))
    request(opener, address_url + "/archive", {}, headers=headers, expected=(204,))
    request(opener, address_url + "/archive", {}, headers=headers, expected=(204,))
    request(opener, address_url, expected=(404,))
    _, listed, _ = request(opener, url + "/addresses")
    assert not listed["content"]
    print("Customer: perfil, endereco, CSRF, isolamento e arquivamento aprovados")
    return other, other_session, foreign_address["id"]


def wait_ready(opener, endpoints, timeout=90):
    for endpoint in endpoints:
        deadline = time.monotonic() + timeout
        while True:
            try:
                request(opener, endpoint)
                break
            except (AssertionError, urllib.error.URLError, ConnectionError, TimeoutError) as error:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise RuntimeError(f"Endpoint local indisponível: {endpoint}") from error
                time.sleep(min(2, remaining))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--refresh", action="store_true", help="Exercita checkout e aguarda a expiração do access token")
    modes.add_argument("--session-expiry", action="store_true", help="Requer BFF_SESSION_TIMEOUT=1m")
    modes.add_argument("--provider-revocation", action="store_true", help="Valida logout Kratos fora do BFF")
    parser.add_argument("--additional-buyer-client",
                        help="ID de fixture bff-buyer-validation-<uuid hex> previamente incluído na lista de compradores")
    parser.add_argument("--ready-timeout", type=float, default=90, help="Limite em segundos por endpoint")
    options = parser.parse_args()
    additional_id = options.additional_buyer_client
    if additional_id:
        configured = {item.strip() for item in os.environ.get("CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS", "").split(",")}
        if (not re.fullmatch(r"bff-buyer-validation-[0-9a-f]{32}", additional_id)
                or additional_id not in configured):
            parser.error("Configure um ID de fixture exclusivo em CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS antes de iniciar o Compose")
        if options.session_expiry or options.provider_revocation:
            parser.error("O cliente adicional exige o fluxo de checkout")
    opener = browser()
    wait_ready(opener, (KRATOS + "/health/ready", HYDRA + "/health/ready",
                        GATEWAY + "/actuator/health/readiness", BFF + "/actuator/health/readiness",
                        BFF + "/api/products"), options.ready_timeout)
    request(opener, GATEWAY + "/api/orders", expected=(401,))
    for path in ("/internal/bff/api/orders", "/internal/bff/api/customers/me"):
        _, _, headers = request(opener, GATEWAY + path, expected=(401,))
        assert headers.get("X-Ecommerce-Protected-Gateway") == "true"
    request(opener, BFF + "/api/orders", expected=(401,))
    request(opener, BFF + "/api/products")
    email, password, subject = create_identity()
    session = authenticate(opener, email, password, subject)
    request(opener, BFF + "/api/orders")
    request(opener, BFF + "/api/products")
    if options.session_expiry:
        time.sleep(75)
        request(opener, BFF + "/api/orders", expected=(401,))
        _, expired, _ = request(opener, BFF + "/bff/session")
        assert not expired["authenticated"]
        _, flow, _ = request(opener, KRATOS + "/self-service/logout/browser")
        request(opener, flow["logout_url"], expected=(200, 204))
        print("Expiração da sessão BFF aprovada")
        return
    if options.provider_revocation:
        _, flow, _ = request(opener, KRATOS + "/self-service/logout/browser")
        request(opener, flow["logout_url"], expected=(200, 204))
        request(opener, BFF + "/api/orders", expected=(401,))
        _, provider_revoked, _ = request(opener, BFF + "/bff/session")
        assert not provider_revoked["authenticated"]
        request(opener, BFF + "/bff/logout", {}, headers={session["csrfHeader"]: session["csrfToken"]}, expected=(204, 502))
        print("Sessão Kratos revogada: BFF recusou acesso")
        return
    other, other_session, foreign_address_id = customer_profile(opener, session, subject)
    additional_buyer = None
    try:
        if additional_id:
            additional_buyer = buyer_fixture(additional_id, email, password, subject, authorized=True)
            buyer_fixture("bff-denied-validation-" + uuid.uuid4().hex, email, password, subject, authorized=False)
        checkout(opener, session, subject, other, other_session, foreign_address_id, additional_buyer)
    finally:
        try:
            if additional_buyer:
                close_buyer_fixture(additional_buyer)
        finally:
            request(other, BFF + "/bff/logout", {},
                    headers={other_session["csrfHeader"]: other_session["csrfToken"]}, expected=(204,))
    if options.refresh:
        print("Aguardando expiração real do access token", flush=True)
        time.sleep(310)
        request(opener, BFF + "/api/orders")
        print("Renovação de token aprovada")
    request(opener, BFF + "/bff/logout", {}, expected=(403,))
    request(opener, BFF + "/api/orders")
    request(opener, BFF + "/bff/logout", {}, headers={session["csrfHeader"]: session["csrfToken"]}, expected=(204,))
    request(opener, BFF + "/api/orders", expected=(401,))
    request(opener, KRATOS + "/sessions/whoami", expected=(401,))
    _, logged_out, _ = request(opener, BFF + "/bff/session")
    assert not logged_out["authenticated"]
    print("Logout coordenado BFF e Kratos; sessão invalidada")


if __name__ == "__main__":
    main()
