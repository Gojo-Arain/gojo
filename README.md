# Gojo

Minimal Android chat app (Kotlin + Jetpack Compose) for the Arena AI Gateway.

## Status: all features written, NOT yet compiled or tested

Nothing here has been built or run yet. Treat every feature as unverified until you have run it.

| Feature | Code written | Tested |
|---|---|---|
| Chat UI, drawer history, light/dark theme | yes | no |
| API key screen, Keystore (AES-GCM) storage | yes | no |
| Connection test (calls `GET /models`) | yes | no |
| Dynamic model list + searchable picker | yes | no |
| Streaming chat (SSE) + Stop button | yes | no |
| Context (full history sent each turn) | yes | no |
| History saved to disk and restored | yes | no |
| Markdown + code blocks with Copy | yes | no |
| Error messages (key, network/VPN, model, rate limit, balance, interrupted) | yes | no |

Known limits: Markdown tables are shown as plain text; links are underlined but not tappable;
error mapping for balance/model errors is based on HTTP codes and keywords, not on confirmed Arena
error payloads; switching chats during generation stops the generation.

## Arena API used (official docs: https://platform.arena.ai/docs/api)

- Base URL `https://api.arena.ai/v1`, header `Authorization: Bearer <key>`
- `GET /models`, `POST /chat/completions` (OpenAI format, `stream: true`)
- Confirmed: an unauthenticated `GET /v1/models` returns HTTP 401 with
  `{"error":{"code":"missing_or_invalid_bearer_token",...}}`.

## Build

1. Install Android Studio. File > Open > the `Gojo` folder. Let Gradle sync.
2. If sync complains there is no Gradle wrapper, create
   `gradle/wrapper/gradle-wrapper.properties` containing:

   ```
   distributionBase=GRADLE_USER_HOME
   distributionPath=wrapper/dists
   distributionUrl=https\://services.gradle.org/distributions/gradle-8.9-bin.zip
   zipStoreBase=GRADLE_USER_HOME
   zipStorePath=wrapper/dists
   ```
3. Phone: Settings > About phone > tap Build number 7 times, then enable USB debugging
   (Developer options). Plug in, accept the prompt, press Run.
   Or: Build > Build APK(s), then copy `app/build/outputs/apk/debug/app-debug.apk` to the phone and open it.

## Security

The key is typed into the app (Menu > API settings), encrypted with an Android Keystore AES key and
stored only as ciphertext. It is not in source, not logged, and `allowBackup` is off.
