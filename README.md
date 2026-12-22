# Ultron AI

An Android personal assistant powered by NVIDIA's OpenAI-compatible chat-completions API.

## Features

- Chat, voice input/output with selectable installed voices and clearer speech tuning, photo picking, location sharing, and timers.
- Save memories and contacts, configure app access, and add assistant tools.
- Keep settings and chat history on the device.
- Store the NVIDIA API key encrypted with AES-GCM using Android Keystore.

Tap **NVIDIA Key** in the app and enter your NVIDIA API key. The default model is `nvidia/nemotron-3.5-lightning-30b-a3b`. Existing settings pinned to the retired `nvidia/nemotron-3-super-120b-a12b` are automatically migrated.

The API key is not included in the APK or repository. It stays encrypted in Android's private app storage and is sent to NVIDIA over HTTPS for requests. NVIDIA account access and model availability are required. The app's supplied assistant interface also contains optional JavaScript tool plugins; only run plugin code you trust.

## Build

Run `gradle assembleDebug`. The installable debug APK is created at `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions also builds this APK on pushes and manual workflow runs.
