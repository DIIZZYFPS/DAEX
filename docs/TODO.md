# DAEX Agent Overhaul Roadmap

## IMPORTANT: Do First
- [ ] **Fresh installs can't load Gemma 4 E2B (LiteRT-LM too old for the new model file)** — found 2026-12-16
  - Cause: `ModelBank.kt` downloads from Hugging Face `resolve/main`, and on 2026-12-14 commit `ee5aff3c` replaced `gemma-4-E2B-it.litertlm` with an externalized-weights build (2,588,147,712 → 2,481,831,936 bytes). LiteRT-LM 0.13.1 only accepts that on GPU, so CPU fails with `INVALID_ARGUMENT: Weights section offset is only supported for GPU backend`. Old installs keep the pre-Dec-14 file and still work.
  - Upstream: CPU support landed in LiteRT-LM v0.14.0 (`0daf028f`). The builder marks external-weight files as needing runtime ≥ 0.19.0, since older runtimes can crash on GPU loading them (`1d378fca`, b/570763900), so a GPU fallback on 0.13.1 is not a fix.
  - [x] Bump `litertlm-android` 0.13.1 → 0.20.1 (2026-12-16). No API changes were needed in `DaexService.kt`. 0.20 ships Java 25 class files built with Kotlin 2.4, so it came with: Kotlin 2.0.21 → 2.5.0 (and the compose plugin), KSP → 2.3.16, `jvmToolchain(25)` (foojay downloads it; bytecode still targets 21), `kotlinOptions` → `compilerOptions`, Robolectric 4.14.1 → 4.18.1 (its ASM couldn't read Java 25 classes), and detekt pinned to `jvmTarget = "21"`. The `-Xskip-metadata-version-check` flag is gone. CPU verified on device (loads, replies at ~33 tok/s); GPU not yet verified.
  - [ ] Pin model download URLs to a Hugging Face revision instead of `main`, and update `size` in `ModelBank.kt` to match.
    - [x] Kokoro voice files pinned to revision `92805c48` (2026-12-16): `csukuangfj/kokoro-en-v0_19` had its `main` emptied on 2026-09-08, so voice downloads 404'd. Sizes unchanged.
    - [ ] Gemma entries still use `main`.
    - [x] Snapdragon NPU builds (2026-12-16): Google pulled `_qualcomm_sm8750` / `_sm8850` from the repo's `main` on 2026-10-19, so the SM8750 entry 404'd. Both are pinned to `c9190371`, and an SM8850 (8 Elite Gen 5) entry was added. **SM8850 verified on an S26 Ultra: loads on the NPU and replies at ~44 tok/s (CPU ~33).** What it took:
      - The repo's LFS `libLiteRtDispatch_Qualcomm.so` was built for an older LiteRT and fails to dlopen on LiteRT 2.4 (`LiteRtQualcommOptionsGet` missing). Replaced with Maven `com.google.ai.edge.litert:litert-npu-runtime-qualcomm:2.4.1`, which must track the LiteRT version that litertlm-android pulls in.
      - Bundled `com.qualcomm.qti:qnn-runtime:2.53.0`, V79 + V81 libs only (about +17 MB). 2.50 (the models' compile version) is rejected: LiteRT needs QNN System API ≥ 1.16.
      - LiteRT points `ADSP_LIBRARY_PATH` at the app's `files/dispatch/` dir, so `prepareDispatchLibrary()` also symlinks the `libQnn*.so` there.
      - [ ] SM8750 (8 Elite / S25) is untested.
      - [ ] Check the QNN runtime license ("Qualcomm AI Hub Model License") allows bundling in a Play release.
      - [ ] The MediaTek / Google Tensor dispatch libs in `jniLibs/` are LFS files from the same older LiteRT and likely have the same dlopen problem; Maven has `litert-npu-runtime-mediatek` / `-google-tensor` 2.4.1. Local builds also need git-lfs for them.
  - [ ] UX: the backend menu in `ExecutionScreen.kt` only opens when the model is READY, so after a failed load there's no way to switch backend. Allow it in the ERROR state.
- [x] **Audio & VAD Simplification**
  - [x] Remove experimental barge-in code, `smoothedTtsRms` envelope follower, and dynamic echo thresholds from `AudioRecorder.kt` and `DaexInferenceViewModel.kt`.
  - [x] Revert VAD to use static `speechThreshold` and `silenceThreshold` to fix model deafness and improve baseline listening sensitivity.
- [x] **Architecture Restructuring & ViewModel Modularization**
  - [x] Reorganize app file structure to establish clean MVVM/Clean Architecture boundaries (`data/`, `domain/`, `framework/`, `ui/` packages).
  - [x] Relocate `DaexInferenceViewModel.kt` out of the `services/` directory into `ui/viewmodels/` (as its 5 successor ViewModels below - the god object itself was decomposed rather than moved intact).
  - [x] Decouple `DaexInferenceViewModel` into focused view models: [ChatViewModel](file:///c:/Users/dgods/Documents/stuff/DAEX/DaexAndroid/app/src/main/java/com/daex/android/ui/viewmodels/ChatViewModel.kt), [AudioSessionViewModel](file:///c:/Users/dgods/Documents/stuff/DAEX/DaexAndroid/app/src/main/java/com/daex/android/ui/viewmodels/AudioSessionViewModel.kt), [SettingsViewModel](file:///c:/Users/dgods/Documents/stuff/DAEX/DaexAndroid/app/src/main/java/com/daex/android/ui/viewmodels/SettingsViewModel.kt), [TtsViewModel](file:///c:/Users/dgods/Documents/stuff/DAEX/DaexAndroid/app/src/main/java/com/daex/android/ui/viewmodels/TtsViewModel.kt), and [OnboardingViewModel](file:///c:/Users/dgods/Documents/stuff/DAEX/DaexAndroid/app/src/main/java/com/daex/android/ui/viewmodels/OnboardingViewModel.kt).

## Phase 1: Agent Overhaul (Skills & Dynamic Compaction)

Revamp the tool execution pipeline to support interactive workflows, dynamic skill loading, and token-constrained context compaction.
- [ ] **Asynchronous UI Action Channel**
  - [x] Implement Kotlin `Channel<AgentAction>` to stream live tool execution progress (e.g. "Pruning...", "Executing...") to the chat interface.
  - [x] Implement interactive permission dialogs in the UI for sensitive tool calls (e.g. launching applications) that suspend model generation until approved/denied.
  - [ ] Add support for dynamic API key requests during execution instead of storing secrets globally.
- [x] **Token-Based Context Compaction & Pressure Tracking**
  - [x] Calculate real-time token pressure based on model context length (e.g., triggering compaction when history consumes >50% of the active context window).
  - [x] Implement a cheap local pre-pass to prune redundant queries, deduplicate identical tool outputs, and strip heavy multimodal payloads.
  - [x] Implement Head/Tail Protection: pin system instructions + initial exchange (Head) and keep the most recent messages/tokens (Tail) intact.
  - [x] Setup middle-turn summarization: compress intermediate turns using a fast local or remote summarizer model into a single `[CONTEXT COMPACTION]:` block with structured handoff formats and dynamic token targeting.
  - [x] Add local deterministic fallback compiler to generate text-based history summaries if the LLM summarization pass fails.
- [ ] **Modular Skills & Generic MCP Router**
  - [x] Implement `load_skill` and `list_skills` tools to dynamically list and inject domain-specific instructions from Markdown files on demand, optimizing the system prompt.
  - [ ] Implement a generic `runMcpTool(toolName, input)` router to connect the local LiteRT client to external Model Context Protocol (MCP) servers.
  - [ ] Ensure automatic redaction of sensitive credentials and tokens before prompt submission.


