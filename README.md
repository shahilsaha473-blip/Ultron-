# Ultron AI

An Android chat app for NVIDIA's OpenAI-compatible chat-completions API.

## Features

- Chat with a configurable NVIDIA model.
- Keep the current conversation on the device between launches.
- Store the NVIDIA API key encrypted with AES-GCM using Android Keystore.
- Start a fresh conversation at any time.

On first launch, tap **API key**, enter your NVIDIA API key, and select a model ID available to your NVIDIA API account. The default model is `meta/llama-3.1-8b-instruct`; change it with **API key → Model** if that model is unavailable to your account.

The key is not included in the APK or repository. It is encrypted locally on the device, then sent to NVIDIA over HTTPS for each request. Chat messages are stored in the app's private local preferences.

## Build

Run `gradle assembleDebug`. The installable debug APK is created at `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions also builds this APK on pushes and manual workflow runs.
