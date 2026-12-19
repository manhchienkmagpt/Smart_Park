"""Offline checks of the five-button launcher. No browser, emulator or database required."""
import json
import ssl
import unittest
from unittest.mock import Mock, patch

import main
import park
from ca_input import LIMIT, read_ca, sample_ca
from android_ui import check_ca_results
from swagger import Swagger


class LauncherTests(unittest.TestCase):
    def setUp(self):
        self.live = Mock()
        self.run = main.Run(range(5), False)
        self.run.stop.wait = Mock()
        self.addCleanup(park.presentation.set, None)

    def test_all_runs_only_five_scenarios(self):
        self.assertEqual(main.TITLES, ["Argon2id", "JWT", "TLS", "RBAC", "QR"])
        with patch("park.start"), patch.object(self.run, "scenario") as scenario:
            self.assertEqual(self.run.run(self.live), "pass")
        self.assertEqual([call.args[0] for call in scenario.call_args_list], list(range(5)))

    def test_stop_before_start_does_not_touch_docker(self):
        self.run.stop.set()
        with patch("park.start") as start:
            self.assertEqual(self.run.run(self.live), "stop")
            start.assert_not_called()

    def test_failure_is_retained_without_exception_payload(self):
        with patch("park.start"), patch.object(self.run, "scenario",
                side_effect=[ValueError("secret data"), None, None, None, None]):
            self.assertEqual(self.run.run(self.live), "fail")
        self.assertEqual(self.run.results["QR"], "pass")
        self.assertNotIn("secret data", str(self.live.event.call_args_list))

    def test_swagger_masks_tokens_and_preserves_role_and_status(self):
        view = Swagger(None)
        data = dict(email="visitor@park.local", role="VISITOR", accepted=False, code="REPLAY",
                    access_token="access123", refresh_token="refresh123", password="password123",
                    qr_token="ticket123")
        text = view.masked(data)
        for key in ("access_token", "refresh_token", "password", "qr_token"):
            self.assertNotIn(data[key], text)
        self.assertEqual(json.loads(text)["code"], "REPLAY")
        self.assertEqual(json.loads(text)["role"], "VISITOR")
        self.assertEqual(view.masked(data), text)

    def test_only_public_registration_samples_are_visible(self):
        view = Swagger(None)
        for sample in (park.ARGON2_DEMO_PASSWORD, "12345678"):
            body = {"password": sample}
            self.assertEqual(json.loads(view.masked(body, "/auth/register")), body)
            self.assertNotIn(sample, view.masked(body, "/auth/login"))
            self.assertNotIn(sample, view.masked(body))
            self.assertNotIn(sample, view.masked({"access_token": sample}, "/auth/register"))
        self.assertNotIn("private", view.masked({"password": "private"}, "/auth/register"))

    def test_unexpected_http_status_is_a_failure(self):
        park.presentation.set(self.live)
        self.live.execute.return_value = (200, {})
        with self.assertRaises(park.Failure):
            park.api("/admin/stats", expected=403)

    def test_android_ca_requires_one_matching_root_and_both_results(self):
        digest = "AB" * 32
        accepted = "18443 → HTTP 200"
        refused = "18444 → Từ chối · Trust anchor for certification path not found"
        labels = {"CA tin cậy: 1", digest, accepted, refused}
        check_ca_results(labels, digest)
        for old, new in [
            ("CA tin cậy: 1", "CA tin cậy: 2"),
            (digest, "CD" * 32),
            (accepted, "18443 → HTTP 500"),
            (refused, "18444 → HTTP 200"),
            (refused, "18444 → SocketTimeoutException"),
            (refused, "18444 → Lỗi bắt tay TLS khác"),
        ]:
            with self.subTest(new=new), self.assertRaises(park.Failure):
                check_ca_results((labels - {old}) | {new}, digest)

    def test_tls_fails_when_android_ca_check_fails(self):
        run = main.Run([2], True)
        run.stop.wait = Mock()
        with patch("park.start"), patch("park.tls"), patch("main.device") as device:
            device.verify_ca.side_effect = park.Failure("CA khác")
            self.assertEqual(run.run(self.live), "fail")
            device.verify_ca.assert_called_once_with(run)
            self.assertEqual(run.results["TLS"], "fail")

    def test_tls_without_emulator_reports_limited_scope(self):
        self.run.live = self.live
        with patch("park.tls"), patch("main.control_server") as control, patch("main.device") as device:
            self.run.scenario(2)
            control.assert_called_once_with(self.run.show)
            device.verify_ca.assert_not_called()
            self.assertIn("Bỏ qua OkHttp", self.live.event.call_args.args[-1])


class CandidateTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.pem = sample_ca().encode("ascii")

    def test_ca_pem_and_der_are_equivalent_and_isolated(self):
        der = ssl.PEM_cert_to_DER_cert(self.pem.decode("ascii"))
        ca = read_ca(self.pem)
        self.assertEqual(ca.digest, read_ca(der).digest)
        self.assertEqual(ca.context.get_ca_certs(binary_form=True), [der])
        self.assertTrue(ca.context.check_hostname)
        self.assertEqual(ca.context.verify_mode, ssl.CERT_REQUIRED)

    def test_rejects_private_key_bundle_garbage_and_oversize(self):
        for data in (b"", b"bad", b"0invalid", b"x" * (LIMIT + 1), self.pem * 2,
                     self.pem + b"\n-----BEGIN PRIVATE KEY-----\nsecret"):
            with self.assertRaises(park.Failure) as caught:
                read_ca(data)
            self.assertNotIn("secret", str(caught.exception))

    def test_candidate_uses_its_own_context_and_distinguishes_network_failures(self):
        ca = read_ca(self.pem)
        with patch("park.health", return_value=(200, {}, b'{"status":"ok"}')) as health:
            ca.connect()
            health.assert_called_once_with(ca.context, show_headers=False)
            self.assertIn("HTTP 200", ca.api)
        error = ssl.SSLCertVerificationError()
        error.verify_code = 19
        with patch("park.health", side_effect=error):
            ca.connect()
            self.assertIn("Từ chối TLS", ca.api)
        with patch("park.health", side_effect=TimeoutError()), self.assertRaises(park.Failure):
            read_ca(self.pem).connect()


if __name__ == "__main__":
    unittest.main()
