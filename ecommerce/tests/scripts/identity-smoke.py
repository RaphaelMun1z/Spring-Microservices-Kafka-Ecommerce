"""Kratos browser recovery and MFA checks using exclusive local fixtures."""
import base64
import argparse
import hashlib
import hmac
import importlib.util
import pathlib
import secrets
import struct
import time

spec = importlib.util.spec_from_file_location("bff_smoke", pathlib.Path(__file__).with_name("bff-smoke.py"))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)
K = smoke.KRATOS


def login(browser, email, password):
    _, flow, _ = smoke.request(browser, K + "/self-service/login/browser")
    return smoke.request(browser, flow["ui"]["action"], {
        "method": "password", "identifier": email, "password": password,
        "csrf_token": smoke.csrf(flow)
    }, expected=(200, 422))


def logout(browser):
    _, flow, _ = smoke.request(browser, K + "/self-service/logout/browser")
    smoke.request(browser, flow["logout_url"], expected=(200, 204))


def totp(secret):
    # RFC 6238 fixture-only authenticator; Kratos verifies the code.
    key = base64.b32decode(secret + "=" * (-len(secret) % 8), casefold=True)
    counter = int(time.time()) // 30
    digest = hmac.new(key, struct.pack(">Q", counter), hashlib.sha1).digest()
    offset = digest[-1] & 15
    return f"{(int.from_bytes(digest[offset:offset + 4], 'big') & 0x7fffffff) % 1000000:06d}"


def mfa():
    email, password, subject = smoke.create_identity()
    browser = smoke.browser()
    login(browser, email, password)
    _, settings, _ = smoke.request(browser, K + "/self-service/settings/browser")
    secret = next(n["attributes"]["text"]["text"] for n in settings["ui"]["nodes"]
                  if n["attributes"].get("id") == "totp_secret_key")
    code = totp(secret)
    smoke.request(browser, settings["ui"]["action"], {
        "method": "totp", "totp_code": code, "csrf_token": smoke.csrf(settings)
    }, expected=(200, 422))
    logout(browser)
    browser = smoke.browser()
    login(browser, email, password)
    smoke.request(browser, K + "/sessions/whoami", expected=(403,))
    _, flow, _ = smoke.request(browser, K + "/self-service/login/browser?aal=aal2")
    _, rejected, _ = smoke.request(browser, flow["ui"]["action"], {
        "method": "totp", "totp_code": "invalid", "csrf_token": smoke.csrf(flow)
    }, expected=(400,))
    while totp(secret) == code:
        time.sleep(1)
    smoke.request(browser, rejected["ui"]["action"], {
        "method": "totp", "totp_code": totp(secret), "csrf_token": smoke.csrf(rejected)
    }, expected=(200, 422))
    _, session, _ = smoke.request(browser, K + "/sessions/whoami")
    assert session["identity"]["id"] == subject and session["authenticator_assurance_level"] == "aal2"
    logout(browser)
    print("TOTP: enrollment, rejeição de código inválido e sessão AAL2 aprovados")


def recovery():
    email, password, subject = smoke.create_identity()
    browser = smoke.browser()
    _, flow, _ = smoke.request(browser, K + "/self-service/recovery/browser")
    before = smoke.mail_ids(browser, email)
    _, flow, _ = smoke.request(browser, flow["ui"]["action"], {
        "method": "code", "email": email, "csrf_token": smoke.csrf(flow)
    })
    code = smoke.wait_code(browser, before, email)
    smoke.request(browser, flow["ui"]["action"], {
        "method": "code", "code": code, "csrf_token": smoke.csrf(flow)
    }, expected=(200, 422))
    _, session, _ = smoke.request(browser, K + "/sessions/whoami")
    assert session["identity"]["id"] == subject
    _, settings, _ = smoke.request(browser, K + "/self-service/settings/browser")
    new_password = "Recovered-" + secrets.token_urlsafe(24) + "-9a!"
    smoke.request(browser, settings["ui"]["action"], {
        "method": "password", "password": new_password, "csrf_token": smoke.csrf(settings)
    }, expected=(200, 422))
    logout(browser)
    browser = smoke.browser()
    _, flow, _ = smoke.request(browser, K + "/self-service/login/browser")
    smoke.request(browser, flow["ui"]["action"], {
        "method": "password", "identifier": email, "password": password, "csrf_token": smoke.csrf(flow)
    }, expected=(400,))
    browser = smoke.browser()
    login(browser, email, new_password)
    _, session, _ = smoke.request(browser, K + "/sessions/whoami")
    assert session["identity"]["id"] == subject
    logout(browser)
    print("Recuperação: código Mailpit, troca de senha e rejeição da senha anterior aprovados")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ready-timeout", type=float, default=90, help="Limite em segundos por endpoint")
    options = parser.parse_args()
    smoke.wait_ready(smoke.browser(), (K + "/health/ready", smoke.MAILPIT + "/api/v1/messages"),
                     options.ready_timeout)
    recovery()
    mfa()
