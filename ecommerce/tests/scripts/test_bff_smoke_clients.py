"""Directed tests for the optional additional-client smoke, without local Ory."""
import base64
import hashlib
import importlib.util
import json
import pathlib
import unittest
import urllib.parse
from unittest.mock import Mock, patch


spec = importlib.util.spec_from_file_location("bff_smoke", pathlib.Path(__file__).with_name("bff-smoke.py"))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)


class AdditionalBuyerTests(unittest.TestCase):
    def setUp(self):
        self.client_id = "bff-buyer-validation-" + "0" * 32
        self.opener = object()
        self.auth_url = None

    def login(self, opener, auth_url, email, password, subject):
        self.assertIs(opener, self.opener)
        self.assertEqual(smoke.query(auth_url, "client_id"), self.client_id)
        self.assertEqual(smoke.query(auth_url, "redirect_uri"), smoke.BUYER_FIXTURE_CALLBACK)
        self.assertEqual(smoke.query(auth_url, "code_challenge_method"), "S256")
        self.assertEqual(set(smoke.query(auth_url, "scope").split()), set(smoke.ADDITIONAL_BUYER_SCOPES))
        self.auth_url = auth_url
        return "consent-fixture"

    def fixture(self, authorized, request, callback_state=None):
        client = json.dumps({"client_id": self.client_id, "client_secret": "fixture-secret"}).encode()
        with patch.object(smoke, "hydra_container", return_value="test-container"), \
             patch.object(smoke.subprocess, "check_output", return_value=client) as create, \
             patch.object(smoke, "browser", return_value=self.opener), \
             patch.object(smoke, "login_to_consent", side_effect=self.login), \
             patch.object(smoke, "approve_consent", return_value="http://hydra/consent") as approve, \
             patch.object(smoke, "follow_to_external") as follow, \
             patch.object(smoke, "logout_identity") as logout, \
             patch.object(smoke, "request", side_effect=request):
            follow.side_effect = lambda *_: smoke.BUYER_FIXTURE_CALLBACK + "?" + urllib.parse.urlencode({
                "code": "fixture-code",
                "state": callback_state if callback_state is not None else smoke.query(self.auth_url, "state")
            })
            result = smoke.buyer_fixture(self.client_id, "fixture@example.invalid", "fixture-password", "subject",
                                         authorized=authorized)
            args = create.call_args.args[0]
            self.assertEqual(args[args.index("--grant-type") + 1], "authorization_code")
            self.assertEqual(args[args.index("--redirect-uri") + 1], smoke.BUYER_FIXTURE_CALLBACK)
            if not authorized:
                approve.assert_not_called()
                follow.assert_not_called()
                logout.assert_called_once_with(self.opener)
            return result

    def test_authorized_client_exchanges_code_with_matching_pkce_without_bff_session(self):
        def requests(opener, url, body=None, **kwargs):
            if url == smoke.HYDRA + "/oauth2/token":
                digest = hashlib.sha256(body["code_verifier"].encode("ascii")).digest()
                self.assertEqual(base64.urlsafe_b64encode(digest).decode("ascii").rstrip("="),
                                 smoke.query(self.auth_url, "code_challenge"))
                self.assertEqual(body["code"], "fixture-code")
                self.assertEqual(body["redirect_uri"], smoke.BUYER_FIXTURE_CALLBACK)
                self.assertTrue(kwargs["form"])
                self.assertEqual(kwargs["headers"]["Authorization"],
                                 "Basic " + base64.b64encode((self.client_id + ":fixture-secret").encode()).decode())
                return 200, {"access_token": "fixture-token"}, {}
            self.assertEqual(url, smoke.BFF + "/bff/session")
            return 200, {"authenticated": False}, {}

        opener, bearer, _ = self.fixture(True, requests)
        self.assertIs(opener, self.opener)
        self.assertEqual(bearer, {"Authorization": "Bearer fixture-token"})

    def test_state_mismatch_prevents_token_exchange(self):
        request = Mock()
        with self.assertRaises(AssertionError):
            self.fixture(True, request, callback_state="wrong-state")
        request.assert_not_called()

    def test_unlisted_client_must_be_rejected_before_any_token_exchange(self):
        def requests(opener, url, body=None, **kwargs):
            self.assertTrue(url.startswith(smoke.BFF + "/bff/"))
            if url.endswith("/session"):
                return 200, {"authenticated": False, "csrfHeader": "X-CSRF-TOKEN", "csrfToken": "fixture-csrf"}, {}
            self.assertEqual(kwargs["expected"], (403,))
            if body:
                self.assertEqual(kwargs["headers"], {"X-CSRF-TOKEN": "fixture-csrf"})
                self.assertEqual(body, {"consentChallenge": "consent-fixture", "accept": True})
            return 403, {}, {}

        self.assertIsNone(self.fixture(False, requests))


class BffAuthenticationTests(unittest.TestCase):
    def test_primary_login_still_validates_consent_and_authenticates_bff_session(self):
        opener = object()
        anonymous = object()
        auth = smoke.HYDRA + "/oauth2/auth?client_id=ecommerce-bff&code_challenge_method=S256&state=test&nonce=test"
        consent_url = smoke.BFF + "/bff/consent?consent_challenge=fixture"
        session_url = smoke.BFF + "/bff/session"
        consent_decision = {"consentChallenge": "fixture", "accept": True}
        anonymous_session = {"authenticated": False, "csrfHeader": "X-CSRF-TOKEN", "csrfToken": "fixture"}
        authenticated_session = {"authenticated": True, "subject": "subject"}
        responses = [
            (302, {}, {"Location": auth}),
            (200, anonymous_session, {"Access-Control-Allow-Origin": smoke.EXTERNAL_UI}),
            (401, {}, {}),
            (200, {"clientId": "ecommerce-bff", "scopes": list(smoke.BUYER_SCOPES)}, {}),
            (403, {}, {}),
            (200, {"redirectUrl": smoke.HYDRA + "/oauth2/auth"}, {}),
            (200, authenticated_session, {}),
        ]
        with patch.object(smoke, "request", side_effect=responses) as request, \
             patch.object(smoke, "browser", return_value=anonymous), \
             patch.object(smoke, "login_to_consent", return_value="fixture") as login, \
             patch.object(smoke, "follow_to_external") as follow:
            result = smoke.authenticate(opener, "fixture@example.invalid", "password", "subject")

        self.assertEqual(result, authenticated_session)
        login.assert_called_once_with(opener, auth, "fixture@example.invalid", "password", "subject")
        self.assertEqual(request.call_args_list[1].args, (opener, session_url))
        self.assertEqual(request.call_args_list[2].args, (anonymous, consent_url))
        self.assertEqual(request.call_args_list[2].kwargs["expected"], (401,))
        self.assertEqual(request.call_args_list[4].args, (opener, smoke.BFF + "/bff/consent", consent_decision))
        self.assertEqual(request.call_args_list[4].kwargs["expected"], (403,))
        self.assertEqual(request.call_args_list[5].kwargs["headers"], {"X-CSRF-TOKEN": "fixture"})
        follow.assert_called_once_with(opener, smoke.HYDRA + "/oauth2/auth")
        self.assertEqual(request.call_args_list[6].args, (opener, session_url))


if __name__ == "__main__":
    unittest.main()
