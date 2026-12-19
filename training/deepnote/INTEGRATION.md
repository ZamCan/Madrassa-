# EduNoor Neuro — integration and Deepnote execution

**Status (2026-12-19):** The coordinated research notebook was repaired and executed locally (35 passing tests, two complete three-track runs; see [Stage 3](../NEURO_STAGE_3.md)). Deepnote MCP returned HTTP 403 (workspace plan lacks API v2); no hosted run or project sync is verified. No real recitation data, released model, public app, or Android integration is claimed.

## Boundaries and network flow

| Component | Responsibility | Permitted exchange |
| --- | --- | --- |
| GitHub / main | Versioned research scripts, manifests schemas, test contracts, notebooks and release decision records | Code and sanitized aggregate evidence; no credentials, human recordings or private manifest rows |
| Deepnote | Private experiment compute and reproducible notebook orchestration | Read the pinned research code and private rights-cleared datasets; retain candidate checkpoints and metrics privately |
| Recitation token engine | Clip recognition baseline | Versioned opaque token IDs, probabilities and candidate metrics |
| Recitation sequence engine | CTC sequence recognition | Ordered token IDs, training/validation/test metrics; no automatic religious judgement |
| Tajweed event engine | Separate supervised event classification | Reviewed event taxonomy and candidate confidence evidence, independently trained weights |
| Alignment / confidence gates | Explicitly versioned comparison of observed vs reference tokens and selective predictions | Fail closed on missing or insufficiently reviewed evidence; reject ambiguous legal readings pending qualified review |
| Android EduNoor | Existing offline-first Java/SQLite product | Approved, signed/checksum-verified model package only after conversion, device tests and qualified review; no dependence on Deepnote for local operation |
| Authorized content service | Runtime Quran content retrieval under respective agreements | Separate citations, provenance and cache; no Quran Foundation content in training or evaluation |

Flow: GitHub pinned source -> private ingestion and speaker-disjoint validation -> three independent model tracks -> frozen evaluation and independent calibration -> private candidate artifacts -> review-gated release registry -> offline Android runtime. Feedback returns only as authorized reviewed labels and aggregate error metrics, never implicit training data. External sites may link to a verified release status summary but do not receive recordings, credentials, learner records or unrestricted model endpoints. No external Site was identified in the accessible Site inventory; no external site was edited or connected.

The branch does not take older Android UI, Gradle/ONNX dependency changes or earlier Android assets from the historical neuro-foundation branch. Those changes require separate build and physical device verification against current main. The Python research tree is isolated. The only Android change in this integration is a narrow resource-string apostrophe correction for the pre-existing compilation failure; backend and database are unchanged.

## Deepnote connection checklist

1. Workspace owner/admin enables MCP access under Deepnote Settings & members -> AI -> MCP connector, then authorizes the intended workspace in ChatGPT; check caller edit access. Never paste tokens into chat or Git.
2. Locate an existing EduNoor Deepnote project; otherwise create one private research project with separate notebooks or run the provided notebook template. Do not attach production databases or secret-bearing integrations unnecessarily.
3. Synchronize the pinned training source scripts and requirements exactly. The notebook checks Git blob hashes before execution. Install the pinned baseline dependency in the notebook's isolated environment; no model downloads or external API calls are required for the synthetic test. Real data must be separately audited.
4. Import `training/deepnote/Neuro_Training.ipynb` as a notebook. Make sure its current working directory is the cloned repository root or set `repo_root` to the correct private project directory. Run the tests and smoke experiments inside the isolated project. The template uses a new unique run folder beneath ignored `training/runs/` and only artificial tones; it does not train on religious speech. Keep the candidate files private. Record Deepnote run IDs and aggregate metrics after successful execution.
5. For real data, follow ACOUSTIC_BASELINE.md and NEURO_STAGE_2.md. Do not import Quran Foundation material. Collect reviewed source rights and consent, original-recording groups, speaker-disjoint splits, qualified Tajweed annotations and permitted-use evidence. Freeze test/calibration sets before training; never publish real checkpoints without independent review.
6. Compare Deepnote results to local results; record code SHA, environment, manifest hash, run ID, held-out results, and limitations. Keep Android release disabled pending calibrated real data, ONNX export and parity tests, APK builds, device checks and scholarly review. Report failures honestly.

This notebook template is a locally executed, reproducible handoff, not a live Deepnote sync. The implemented local runner (training/neuro_flow.py) validates one four-way split manifest across all tracks, verifies three independent candidate hashes, and writes a release-ineligible aggregate envelope only after every track completes. The online transport/release layer remains gated. Do not mark the cloud gate passed until a real hosted run completes with recorded outputs.

### VoiceBox follow-up (2026-12-19)

The existing offline Android reminder, educational audio and verified cinematic
playback paths are coordinated separately from Neuro inference.
See [VoiceBox stage 1](../../docs/VOICEBOX_STAGE_1.md). The notebook now runs a
third synthetic replica and exercises the private real-data preflight tests.
The preflight checks the independently frozen manifest digest and split
population without training or publishing. Do not pass a real manifest to
the synthetic notebook. No Deepnote workspace connection has been verified:
the connector still reports API v2 is unavailable and browser sign-in requires
additional Google verification. Existing Android playbacks must not depend on
Deepnote or a website.
