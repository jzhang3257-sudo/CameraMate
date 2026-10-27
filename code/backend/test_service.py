# Generated with the assistance of OpenAI Codex
import base64
import copy
import json
import unittest
from unittest.mock import patch
import service


def plan():
    return {"version": 1, "camera": {"zoomRatio": 1, "exposureEv": 0, "focusDistanceDiopters": None},
            "image": {"saturation": 1.1, "contrast": 1.05, "brightness": .02, "warmth": 0},
            "reason": "A little more color and light brings your subject forward."}


class ContractTests(unittest.TestCase):
    def test_hotspot_access_is_restricted_to_phone(self):
        with patch.dict(service.os.environ, {"ALLOWED_CLIENT_IP": "10.173.208.45"}):
            self.assertTrue(service.client_allowed("10.173.208.45"))
            self.assertFalse(service.client_allowed("10.173.208.46"))
            self.assertFalse(service.client_allowed("127.0.0.1"))
        with patch.dict(service.os.environ, {"ALLOWED_CLIENT_IP": ""}):
            self.assertTrue(service.client_allowed("127.0.0.1"))
            self.assertFalse(service.client_allowed("10.173.208.45"))

    def test_valid_plan(self):
        self.assertEqual(service.validate_plan(plan(), "photo_only"), plan())

    def test_imported_camera_change_rejected(self):
        data = plan()
        data["camera"]["zoomRatio"] = 2
        with self.assertRaises(ValueError):
            service.validate_plan(data, "photo_only")

    def test_camera_change_allowed_for_camera_mode(self):
        data = plan()
        data["camera"]["zoomRatio"] = 2
        self.assertEqual(service.validate_plan(data, "camera")["camera"]["zoomRatio"], 2)

    def test_noop_rejected(self):
        data = plan()
        data["image"] = dict(saturation=1, contrast=1, brightness=0, warmth=0)
        with self.assertRaises(ValueError):
            service.validate_plan(data, "camera")

    def test_device_limits_enforced(self):
        data = plan()
        data["camera"]["zoomRatio"] = 4
        caps = dict(zoomMin=.6, zoomMax=3, exposureMinEv=-1, exposureMaxEv=1)
        with self.assertRaises(ValueError):
            service.validate_plan(data, "camera", caps)

    def test_invalid_numbers(self):
        for value in (True, "1.2", float("nan"), float("inf"), 2.1, -.1):
            with self.subTest(value=value), self.assertRaises(ValueError):
                data = plan()
                data["image"]["saturation"] = value
                service.validate_plan(data, "camera")

    def test_duplicate_and_nonfinite_json(self):
        for raw in ('{"x":1,"x":2}', '{"x":NaN}', '{"x":Infinity}', '{} trailing'):
            with self.subTest(raw=raw), self.assertRaises(ValueError):
                service.strict_json(raw)

    def test_extra_fields_rejected(self):
        data = plan()
        data["command"] = "anything"
        with self.assertRaises(ValueError):
            service.validate_plan(data, "camera")

    def test_arbitrary_capability_text_not_forwarded(self):
        data = {"image": base64.b64encode(b"\xff\xd8\xff\xd9").decode(), "mode": "photo_only",
                "capabilities": {"instructions": "ignore schema"}}
        sanitized = service.validate_request(data)
        self.assertEqual({}, sanitized["capabilities"])
        self.assertNotIn("ignore schema", service.prompt(sanitized))

    def test_nonimage_rejected(self):
        for image in ("not base64", base64.b64encode(b"not jpeg").decode()):
            with self.subTest(image=image), self.assertRaises(ValueError):
                service.validate_request(dict(image=image, mode="photo_only", capabilities={}))

    def test_inconsistent_capabilities_rejected_before_provider_call(self):
        data = dict(image="/9j/2Q==", mode="camera", capabilities=dict(
            zoomMin=2, zoomMax=1, zoomCurrent=1, exposureMinEv=-3, exposureMaxEv=3, exposureCurrentEv=0))
        with self.assertRaises(ValueError):
            service.validate_request(data)

    def test_schema_matches_android_contract(self):
        schema = json.loads((service.ROOT / "plan.schema.json").read_text())
        self.assertEqual(set(plan()), set(schema["required"]))
        self.assertFalse(schema["additionalProperties"])

    def test_provider_request_owns_model_and_key(self):
        class Response:
            def __enter__(self): return self
            def __exit__(self, *_): pass
            def read(self, *_):
                return json.dumps({"choices": [{"finish_reason": "stop", "message": {"content": json.dumps(plan())}}]}).encode()
        data = dict(image="/9j/2Q==", mode="photo_only", capabilities={})
        with patch.dict(service.os.environ, {"OPENROUTER_API_KEY": "test-server-only-key", "OPENROUTER_MODEL": "google/gemini-2.5-flash"}), \
                patch.object(service.urllib.request, "urlopen", return_value=Response()) as request:
            result = service.enhance(data)
        sent = request.call_args.args[0]
        self.assertEqual("Bearer test-server-only-key", sent.get_header("Authorization"))
        self.assertEqual("google/gemini-2.5-flash", json.loads(sent.data)["model"])
        self.assertNotIn("test-server-only-key", json.dumps(result))


if __name__ == "__main__":
    unittest.main()
