# PocketLLM

On-device chat app for Android. Everything runs locally through [llama.cpp]; the only
network traffic is the model download you explicitly start.

The point of this app is not "another chat UI". It is that the app measures the phone
before it recommends a model, then proves its own guess with a benchmark.

```
io.github.karvanidx.pocketllm
```

## Status

`v0.1.0`, debug-quality. It builds, installs and chats. Model downloads resume. Nothing
is signed with a real release key yet.

## How models are chosen

`ModelRecommender` answers one question: which of the catalog models will feel good on
*this* device?

1. **Probe the hardware** (`DeviceProfiler`): total and available RAM, cores the scheduler
   actually grants this process (not the advertised core count), ABI, SDK level, EGL vendor.
2. **Budget RAM** at 45% of total. Android's low-memory killer does not wait for the tank
   to be empty.
3. **Estimate memory** as `weights * 1.05 + KV cache + 400 MB`, where the KV cache is
   `2 * layers * kv_heads * head_dim * 2 bytes * context`. Context length is the term that
   surprises people: it can double a model's footprint.
4. **Estimate speed** with a bandwidth model, because single-user token generation on a
   phone is memory-bandwidth bound, not FLOP bound. The calibration point is a real
   measurement: Qwen2.5-1.5B Q4_K_M (1.04 GB of weights) on 2 usable cores ran at
   5.1 tokens/s, which implies 5.4 GB/s of effective bandwidth. Bandwidth is then scaled
   by `(cores / 2) ^ 0.75`, since cores share the bus.
5. **Verdict**: `recommended` (fits and >= 4 tokens/s), `usable` (fits, 1.5-4 tokens/s),
   `too heavy` (does not fit or slower than that).

Every estimate is a prediction, so the Settings tab runs llama.cpp's own benchmark on the
loaded model. Treat the catalog labels as a starting point and the benchmark as the truth.

Reference numbers on a Redmi 13 (MT6769, 2 usable cores of 8):

| model | weights | est. tok/s | verdict |
|---|---|---|---|
| Qwen2.5 0.5B Q4_K_M | 468 MB | 11.8 | recommended |
| Llama 3.2 1B Q4_K_M | 770 MB | 7.2 | recommended |
| Qwen2.5 1.5B Q4_K_M | 1065 MB | 5.2 | recommended |
| Qwen2.5 3B Q4_K_M | 2007 MB | 2.8 | usable |
| Llama 3.2 3B Q4_K_M | 1925 MB | 2.9 | usable |
| Qwen3 4B Q4_K_M | 2381 MB | 2.3 | usable |

## Layout

```
app/     Compose UI, model catalog, recommender, downloader, settings
engine/  llama.cpp over JNI, forked from llama.cpp/examples/llama.android
         package com.arm.aichat is kept so the JNI symbol names stay stable
third_party/llama.cpp   fetched by the build, never committed
```

The engine module adds three tunables the upstream sample hardcodes: context size, thread
count and sampling temperature, applied through `setParams()` before a model loads.

## Building

The APK is built by GitHub Actions, because an aarch64 Android SDK/NDK does not exist for
Termux. Local builds need: JDK 17, Android SDK with `compileSdk 36`, NDK `29.0.13113456`,
CMake `3.31.6`, and a llama.cpp checkout.

```sh
# one-time
git clone https://github.com/ggml-org/llama.cpp third_party/llama.cpp
git -C third_party/llama.cpp checkout 76559a2ae2a098a09386e04b0a36d6bce6d0f2d7

# build
gradle assembleDebug
# optional
gradle assembleDebug -Pvulkan     # experimental GPU offload
gradle assembleDebug -Px86        # also build x86_64 for the emulator
```

### Getting the APK from CI

1. Push the repo to GitHub (the package name assumes the account `karvanidx`).
2. Actions -> `build-apk` -> the run triggered by your push.
3. About ten minutes later, download the `pocketllm-apk` artifact from the run.
4. `workflow_dispatch` lets you rebuild without pushing a commit.

On the phone, staging it is one command:

```sh
./scripts/stage-apk.sh
# -> /sdcard/Download/pocketllm/apks/pocketllm-<version>-<buildType>-arm64-v8a.apk
```

CI pins llama.cpp by commit rather than by branch, so an upstream change cannot silently
break the build.

## Crash logs

An uncaught exception writes a plain-text dump to shared storage, so a stack trace can be
read without adb:

```
/sdcard/Download/pocketllm/crash/crash-<yyyyMMdd>-<HHmmss>.txt
```

The dump records the exception, the thread, a device snapshot and the generation settings
that were active. A private copy goes to the app's own `files/crash` directory in case the
public write is refused. Android 10+ inserts it through MediaStore, which is why the app
needs no storage permission on modern versions; Android 8-9 falls back to a direct write
behind the legacy permission, capped at `maxSdkVersion="28"`.

## APK size

Native code is built without debug info and the release variant is minified, so a release
APK is roughly 35 MB. That size is mostly llama.cpp: `ggml` is compiled once per CPU
architecture (`armv8.0` through `armv9.2`) so each phone dispatches to its best kernel at
runtime instead of running a lowest-common-denominator build.

Note that AGP does not strip native libraries contributed by a library module, which is why
`engine/src/main/cpp/CMakeLists.txt` passes `-g0` for release builds. Without it the same
APK is about 230 MB of DWARF sections.

## Known limits

- No GPU offload by default. The Vulkan backend is compiled in only with `-Pvulkan`, and
  `ggml-vulkan` on Mali class GPUs is unreliable. CPU is the honest baseline.
- One model loaded at a time; switching unloads first.
- Downloads are resumable but not checksummed beyond the GGUF magic header.
- The release build type is signed with the debug key so artifacts are installable. Replace
  `signingConfig` before distributing anywhere.

## Licenses

- App code: yours to choose.
- [llama.cpp] is MIT; the `engine` module is derived from its `examples/llama.android`.
- Models keep their own licenses, shown per model in the Models tab. Llama 3.2 weights use
  the Llama 3.2 Community License, Qwen weights are Apache-2.0.

[llama.cpp]: https://github.com/ggml-org/llama.cpp
