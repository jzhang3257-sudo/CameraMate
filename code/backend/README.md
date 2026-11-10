# CameraMate manufacturer service

**Optional backend:** the Android app can use this service when configured.
If configured and used by the app, this service forwards submitted images to OpenRouter.

When configured, the Android app can send a preview to `POST /v1/compose` for pre-capture controls. `POST /v1/enhance` returns version 1 with exactly three variants (natural, vivid, cinematic), each containing style, image adjustments and reason, without camera controls. Android confirms upload and renders the three previews locally.
This service owns the OpenRouter credential, model, prompt and output schema. It returns a
validated adjustment plan, never the provider envelope, credentials or billing information.
The model defaults to `google/gemini-2.5-flash`. The operator pays for inference.

## Local development

Python 3.10+ standard library only; no package installation required.

1. Provide `OPENROUTER_API_KEY` through the server environment or an ignored `backend/.env` file.
   `.env.example` documents the names. Never include the actual key in Git or an APK.
2. Run `python backend/service.py`. The listener is restricted to `127.0.0.1:8765`.
3. Connect a previously authorized Android device: `adb reverse tcp:8765 tcp:8765`.
4. Build the debug Android app with `-PcameraMateDebugServiceUrl=http://localhost:8765/` to use this backend. The default debug route calls OpenRouter directly; there is no API configuration screen.

On Windows, `backend/start-local.ps1 -Python <python.exe> -Adb <adb.exe>` performs steps 2–3.
`GET /health` reports readiness without secrets. Starting without a key returns unavailable,
never a simulated edit. Environment values override `.env` values.

## Contract and limits

`/v1/compose` requires camera mode and returns only `version`, `zoomRatio`, `exposureEv`,
`focusPoint` and `reason`, following `compose.schema.json`. The point is normalized across
the entire submitted preview, including any letterbox bars. The prompt asks the model to
choose a visible subject, absolute zoom and EV, and a practical improvement; the device
remaps the point after zoom and runs AF/AE there. No arbitrary lens-distance estimate is used.
The 0.3 app always uses `photo_only` with `/v1/enhance`; postprocessing cannot alter live controls.

The request contains `image` (base64 JPEG), `mode` (`camera` or `photo_only`) and
`capabilities`. JPEGs are prepared on-device with orientation applied and EXIF removed.
Requests are limited to 3 MB encoded / 2 MB decoded, upstream responses to 256 KB,
two concurrent inferences and 12 requests per minute for the local service.
The backend does not persist photos or log request payloads/provider error bodies.
Do not infer remote-provider retention guarantees from that behavior.

Strict parsing rejects duplicate fields and nonfinite numbers. Imported images cannot
change camera settings. Camera bounds must be internally consistent; outputs must fit
device capabilities and the shared schema. All-neutral edits are rejected rather than
reported as a successful enhancement. There is no automatic retry of billable requests.

## Deployment boundary

This is a runnable **local development backend**, not a publicly hosted production service.
No cloud account, domain, TLS certificate or deployment target was provided. Do not expose
the Python development server to the internet. Production needs an authenticated HTTPS
gateway with server-verified app/user identity, per-account quotas, abuse controls and
operator billing limits; a shared secret embedded in the APK is not sufficient.
Forward only authenticated requests to the loopback/private service.

Set `-PcameraMateServiceUrl=https://your-service.example/` when building release. Release
traffic is HTTPS-only; an empty URL disables cloud composition. The current debug manifest does not configure a localhost cleartext exception, so an HTTP USB-tunnel backend requires an appropriate debug network policy before it can be used.

## Tests

`python -m unittest discover -s backend -v` runs offline contract/provider-boundary tests.
Mocked provider responses are test fixtures only; the running service always calls OpenRouter.

References: [OpenRouter structured outputs](https://github.com/OpenRouterTeam/docs/blob/main/guides/features/structured-outputs.mdx),
[Gemini 2.5 Flash model](https://openrouter.ai/google/gemini-2.5-flash/activity).

### Enhancement contract

`app/src/main/resources/enhancement-rules.json` is the canonical rule document, read by Android and this backend. `enhancement_schema()` generates the provider schema; `plan.schema.json` is a checked snapshot covered by tests. Keep the app resource present when deploying the backend. Requests include image, mode=`photo_only`, capabilities=`{}` and a boolean `repair` (optional, defaults false). The Android state holder owns a single shared repair budget for invalid protocol or insufficient rendered results; the backend makes one provider call per request and returns 502 `invalid_enhancement` for invalid answers. Network/auth failures are not repairable. AI Compose is unchanged.
