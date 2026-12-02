# Project guidelines

## Scope

- Work in `ekd01rust-android`. Do not modify the display firmware, reference firmware or other projects unless explicitly requested.
- Keep documentation, code comments and commit messages in English. User-facing text supports English and Russian.
- Do not modify README files unless the user explicitly requests it.
- Use Kotlin and Gradle. Support Android 10 (API 29) and newer.

## Implementation

- Use readable classes, interfaces, named constants and protocol fields. Prefer objects with clear responsibilities; avoid unnecessary abstractions.
- Use Jetpack Compose, Material 3, ViewModels, coroutines, Flow and unidirectional data flow.
- Keep wire models and codecs in `protocol`, BLE sessions and persistence in `device`, and screens, navigation and ViewModels in `app`.
- Keep the protocol module independent of Android APIs. Keep BLE callbacks, storage access and protocol parsing out of composables.
- Collect UI state with lifecycle awareness. Perform BLE and storage work without blocking the main thread.
- Preserve working protocol values, field layouts and operation order when improving readability.
- Use the matching display firmware implementation as the reference for the application BLE protocol. Do not confuse it with the motor protocol or the original proprietary Bluetooth protocol.
- Investigate differences before changing working behavior. Start with evidence from the reported subsystem; do not invent unrelated firmware or hardware faults.

## Connections and security

- Keep a separate session, serialized GATT operation queue, pending requests, telemetry and settings state for every display profile.
- Switching profiles must not redirect pending operations or mix data between displays. Preserve simultaneous connections where Android permits them.
- Preserve background connections using Android's connected-device lifecycle and service mechanisms.
- Use Android bonding with authenticated LE Secure Connections and the passkey shown on the display. Do not enable Legacy Pairing or an automatic security downgrade.
- Reconnect bonded clients without asking for the passkey again. Handle revoked or stale bonds explicitly.
- Let Android manage its bonding keys. Never log passkeys, encryption keys or other pairing secrets.
- A display allows one active client and remembers up to ten bonds. Preserve the display's pairing-window, revocation and oldest-bond replacement behavior.

## UI and persistence

- Keep the UI responsive during Bluetooth, storage, motor configuration and firmware updates.
- Allow leaving settings even when a read or save fails. Show the failure without trapping the user in the screen.
- Preserve profiles and application preferences across process death and device restart. Do not present unconfirmed display settings as successfully saved.
- Show unavailable or stale telemetry as unavailable, rather than as a valid zero.
- Show controller errors on the main screen only while errors are present; do not reserve empty space for them.
- Use readable text and standard Android components. Keep all user-facing strings in localized resources.
- Match the display's available functions and settings structure, with protocol-specific screens shown only for the active motor backend.

## Firmware updates

- Keep display updates separate from future motor update targets. Do not reset, erase or update the auxiliary MCU.
- Validate firmware metadata, target hardware, transfer integrity and update state against the display's actual protocol.
- Keep cancellation, disconnect and failure states explicit. Never report success based only on sending the last chunk.

## Validation

- Run checks appropriate to the change. Do not repeat expensive builds or checks without a reason.
- Prefer local JVM tests for codecs, state transitions and session behavior that can be checked without hardware.
- Do not launch an Android emulator or CPU emulator unless explicitly requested.
- Distinguish compilation, unit tests and real-device validation. Never claim Bluetooth or hardware behavior is verified based only on compilation or mocks.
- Keep build parallelism and memory use modest. Keep logs bounded and useful.

## Build and tools

- Build under WSL directly in `/mnt/c/dev/ekd01/ekd01rust-android`; do not copy sources to the WSL filesystem.
- Use the checked-in Gradle wrapper: `./gradlew :app:assembleDebug`.
- Run relevant tests with `./gradlew :protocol:test`, `./gradlew :device:testDebugUnitTest` or `./gradlew :app:testDebugUnitTest`.
- Use the available `android sdk ...` CLI to install Android SDK components after checking its supported commands.
- Keep everything needed to build in the repository or declared, pinned dependencies. Keep SDK paths and machine-specific settings in ignored local configuration.

## Git

- Commit and push only when requested.
- Do not commit build artifacts, APKs, caches, signing keys, local SDK paths or unrelated changes.
- Keep `doc/` and `docs/` local; do not commit their contents or force-add them.
- Do not rewrite remote history unless explicitly requested.
