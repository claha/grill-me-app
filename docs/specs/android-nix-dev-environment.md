# Android Development Environment (Nix/Flake) — Draft Spec

> Migrated on 2026-12-24 from the Grill Me proof of concept in the `smart-home` repo, where this setup was proven. The dev shell and Gradle build are set up in this repo; the native whisper.cpp build is not ported yet.

## Problem Statement

Building an Android app with Compose and a native C++ speech engine on NixOS requires a matching set of tools that are painful to maintain globally: JDK 21, Gradle, Android SDK platform and build-tools, an Android NDK, CMake, Ninja, and `patch`. The SDK's prebuilt CMake crashes on NixOS, and the prebuilt aapt2 from Maven also does not run without an override.

A developer should be able to enter one reproducible environment and build the native APK without hunting for global tooling.

## Solution

Provide a self-contained Nix flake for the Android project that exposes a dev shell with:

- JDK 21, Gradle 9, Android SDK 37 platform and build-tools, NDK 27.2, platform-tools (`adb`), and nixpkgs CMake/Ninja/`patch`
- `JAVA_HOME`, `ANDROID_HOME`, and `ANDROID_SDK_ROOT` configured
- aapt2 and CMake wired up so Gradle's native build works on NixOS
- a project-local Gradle wrapper with a pinned Gradle distribution
- a documented one-command build (`./gradlew assembleDebug`) and install (`adb install -r …`)

The environment deliberately excludes Android Studio and the Android emulator; those can be added separately if wanted.

## User Stories

1. As a developer starting on the Android app, I want to enter one `nix develop` shell that already has JDK 21, Gradle, Android SDK, and NDK available, so that I do not install Android tooling globally.
2. As a developer on NixOS, I want Gradle's native CMake build to work without the SDK's prebuilt CMake crashing, so that the whisper.cpp JNI library builds reliably.
3. As a developer on NixOS, I want Gradle to use a working aapt2 binary, so that Android resources compile without FHS-loader errors.
4. As a developer, I want the Android SDK platform, build-tools, platform-tools, and NDK versions pinned by the flake, so that every checkout builds against the same toolchain.
5. As a developer, I want the flake to work for the supported Nix systems (x86_64 Linux and Apple Silicon macOS), so that collaborators on macOS can enter the same environment.
6. As a developer, I want the Gradle wrapper committed to the project with a pinned distribution, so that builds do not depend on whichever Gradle happens to be installed.
7. As a developer, I want `adb` available in the dev shell, so that I can install and inspect debug builds on a connected phone without another shell.
8. As a developer, I want `patch` available in the dev shell, so that CMake's fetch-and-patch step for whisper.cpp works during the native build.
9. As a developer, I want CMake and Ninja available from nixpkgs, so that native configuration and compilation do not depend on SDK-prebuilt binaries that fail on NixOS.
10. As a developer, I want entering the shell to generate the local Gradle configuration that points at the working CMake, so that I do not need a manual setup step after every clean checkout.
11. As a developer, I want that generated local configuration to be gitignored, so that machine-specific Nix store paths never get committed.
12. As a developer, I want the first native configure to fetch and patch a pinned whisper.cpp revision with a verified hash, so that the STT engine version is reproducible.
13. As a developer, I want to build a debug APK with one command from the dev shell, so that I can iterate quickly (`./gradlew assembleDebug`).
14. As a developer, I want the debug APK to contain the arm64 JNI speech library, so that the app is self-contained on a modern Android phone.
15. As a developer, I want clear shell greeting/build/install hints when I enter the environment, so that I do not have to rediscover the commands.
16. As a developer, I want the flake to be self-contained, so that a fresh clone and `nix develop` are all I need.
17. As a developer, I want the app's compileSdk, targetSdk, build-tools, minSdk, NDK version, Java language level, and ABI filter declared in the Android build configuration, so that the Gradle build and the Nix toolchain cannot drift silently.
18. As a developer, I want only the arm64 ABI built in the POC, so that native whisper.cpp compile time and APK size stay manageable while validating on real phones.
19. As a developer, I want the dev shell to avoid including Android Studio and the emulator, so that the environment stays lean and headless-friendly.
20. As a developer, I want builds to work without network access after dependencies and SDK components are cached where practical, so that repeat builds are not blocked by external services.
21. As a developer, I want a documented clean-build and APK verification path, so that I can tell environment problems apart from app problems.
22. As a developer, I want the flake inputs locked, so that toolchain updates are explicit and reviewable rather than accidental.
23. As a developer, I want examples of how to run ad hoc diagnostic tools (for example OpenSSL or Python if added later) inside the shell, so that one-off checks do not trigger ad hoc global installs.
24. As a future maintainer, I want the dev environment treated as its own spec and project asset, so that app features do not grow hidden assumptions about the host machine.

## Implementation Decisions

- Use a project-level Nix flake with two inputs:
  - nixpkgs (`nixos-unstable`) for JDK, Gradle, CMake, Ninja, patch, and shell tooling.
  - `tadfisher/android-nixpkgs` (stable) with its nixpkgs input following the main nixpkgs, for the Android SDK package set.
- Compose the Android SDK from android-nixpkgs packages:
  - command-line tools
  - platform-tools (`adb`)
  - Android platform 37
  - build-tools 37.0.0
  - NDK 27.2.12479018
  - Exclude the SDK CMake package; use nixpkgs CMake and Ninja instead.
- Dev shell packages: JDK 21, Gradle 9, Python 3, `patch`, nixpkgs CMake, Ninja, and the composed Android SDK.
- Set `JAVA_HOME`, `ANDROID_HOME`, and `ANDROID_SDK_ROOT` in the shell.
- Keep the aapt2 override in `GRADLE_OPTS` pointing at the SDK build-tools aapt2 binary.
- In the shell hook, write a local Gradle properties file with `cmake.dir` pointing to nixpkgs CMake so Gradle does not select the SDK's crashing prebuilt CMake. Do not pin a CMake version in the Android build configuration when `cmake.dir` is supplied.
- Gradle build configuration:
  - Android application plugin and Kotlin Compose plugin via the project build scripts.
  - compileSdk 37, targetSdk 37, buildToolsVersion 37.0.0.
  - minSdk 24 (Android 7.0+). The POC was only built with minSdk 31, so expect to add core library desugaring or avoid newer APIs.
  - ndkVersion 27.2.12479018.
  - Java 21 source/target compatibility and Kotlin JVM toolchain 21.
  - `abiFilters += "arm64-v8a"`.
  - CMake external native build with target `whisperspeech`, arguments for static libc++ and flexible page sizes.
  - CMake configuration path points at the project native build definition; no SDK CMake version override.
  - Compose enabled; OkHttp, Coroutines, Activity Compose, Lifecycle/ViewModel Compose, Core KTX, Material 3, Compose UI/Graphics dependencies. Compose BOM and dependency versions pinned in the build script.
- Native build definition:
  - Fetch whisper.cpp from a pinned upstream revision with a verified SHA-256.
  - Apply the vendored Hex patches for ggml no-debugger abort, state timings, thread-pool reuse, and language choice.
  - Build a shared JNI library named for the app's speech wrapper, linked against whisper, Android log, and Android libc++ static.
  - Compile with hidden visibility, dead-code sections, and optimized debug flags (`-O2` for Debug) so interactive decoding remains fast in debug builds.
- Gradle wrapper: commit wrapper scripts, wrapper jar, and distribution properties pinned to Gradle 9.8.2.
- Enter the environment with plain `nix develop`. The flake has no dependency on `smart-home`.
- No emulator or Android Studio package in the flake.
- Start as a single-module Android application; no multi-module/version-catalog structure is required yet.

## Testing Decisions

Good tests for the dev environment assert **external, observable behavior** of the environment and build artifact, not Nix internals or exact store paths.

Proposed test seams:

- **Flake evaluation seam (highest seam):** `nix flake check` / flake evaluation succeeds and exposes the dev shell and Android SDK outputs for supported systems. A small evaluation check prevents regressions in SDK attribute names and shell definition without building heavy artifacts.
- **Build seam:** from the dev shell, a clean `./gradlew assembleDebug` (or `assembleDebug` after removing build outputs and native cache) succeeds and produces a debug APK. Inspect the APK archive for `lib/arm64-v8a/libwhisperspeech.so` to verify the native pipeline actually built. This is the main integration test for the whole environment.
- **Shell contract seam:** inside the dev shell, verify `java -version` reports 21, `gradle` is Gradle 9, `adb` is present, `cmake`/`ninja`/`patch` resolve, and `ANDROID_HOME` contains the platform, build-tools, and NDK directories. Also verify the shell hook writes the CMake-direction property.
- **Manual device seam:** install the debug APK with `adb install -r` and smoke-test on an arm64 phone, ideally one near the Android 7.0 floor as well as a current one; microphone/STT hardware behavior is manual.

There are no automated Android UI/native tests yet; this spec only covers environment/build verification.

## Out of Scope

- Android Studio or Android emulator provisioning
- Windows hosts
- Automated CI workflows
- Release signing, Play Store packaging, and bundle publishing
- x86_64 or 32-bit Android ABIs
- Bundling speech model weights into the APK
- App feature specs and product behavior (covered by the separate grilling-app spec)
- Server-side/homelab NixOS service configuration

## Further Notes

- The current flake and build configuration were proven while creating the self-contained speech POC. The main non-obvious NixOS fixes are the aapt2 override and the nixpkgs CMake override; preserve both.
- `local.properties` is machine-generated and ignored; it must not become a committed source of truth.
- First native configure fetches whisper.cpp via CMake FetchContent, so initial build requires network access; later builds reuse the fetched source in the build directory.
- Open questions to revisit when grilling this spec:
  - Should flake-eval checks cover all declared systems?
  - What is the update policy for the pinned `flake.lock` (for example Renovate)?
  - Do we want emulator or instrumented-test support in a separate devShell?
  - Should CMake/nixpkgs CMake warning compatibility be cleaned up by pinning an appropriate CMake major?
