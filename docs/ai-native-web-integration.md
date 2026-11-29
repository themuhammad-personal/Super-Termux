# Native Chat AI connection

Status: first official OAuth adapter implemented on `feature/native-web-ai-connection`.

## Goal and existing architecture

Add supported native-chat connections without changing the existing API-key providers, right-sidebar chat UI, agent runner, tool execution, conversation history, or terminal integration.

- `ZtAiAgentPanelHelper` owns the right-sidebar native chat UI and send lifecycle.
- `ZtAgentAiConfigHelper` stores the active provider configuration and provider cache.
- `ZtAgentAiChatClient` sends OpenAI-compatible HTTP requests and parses streaming/tool responses.
- `ZtAgentAiAgentRunner` orchestrates the existing terminal/filesystem tools.

The existing OpenAI, DeepSeek, Google AI Studio, and Custom provider modes remain API-key based. Their saved values and request path remain compatible.

## Implemented: Google Cloud Vertex AI OAuth

A separate provider entry, **Google Cloud Gemini (OAuth)**, uses the documented Vertex AI OpenAI-compatible Chat Completions endpoint with a Google OAuth access token.

- OAuth is requested through Google Play services `AuthorizationClient` with the `cloud-platform` scope.
- The request only accepts the HTTPS global Vertex endpoint:
  `https://aiplatform.googleapis.com/v1/projects/{PROJECT_ID}/locations/global/endpoints/openapi/chat/completions`.
- The default URL contains `PROJECT_ID`; replace it with the Google Cloud project ID before connecting.
- The model default is `google/gemini-3.8-flash`.
- The Android Keystore creates an AES-GCM key. The short-lived access token is encrypted before it is written to app-private preferences; it is not placed in `ZTUserBean`, provider cache JSON, the cached active configuration object, or logs. The chat client decrypts it from the secure store immediately before each request.
- OAuth requests are only sent to the validated `aiplatform.googleapis.com` host. Redirect following is disabled for this provider so a bearer token is not forwarded to a redirect destination.
- The settings screen offers explicit connect and disconnect actions. Disconnect requests scope revocation and clears the local encrypted token.
- Existing Agent function tools are retained. Their nested schema `type` values are normalized to the uppercase OpenAPI types required by Vertex AI; API-key providers continue receiving the original schema unchanged.
- Access tokens are short-lived. No refresh token or server authorization code is persisted. When the access token expires, the user must reconnect from AI settings.

### Required Google Cloud setup

This feature does not make Vertex AI free. The user needs:

1. A Google Cloud project with the Vertex AI API enabled and billing configured.
2. A Google account that has permission to use Vertex AI in that project (for example, the appropriate Vertex AI user role).
3. A Google OAuth consent/branding configuration and an Android OAuth client registered for the app's package name (`com.termux`) and the SHA-1 signing certificate fingerprint used to sign the installed APK.
4. Google Play services on the Android device.

A fork or locally re-signed build will need its own Android OAuth client registration for its package/signing certificate. Without the matching OAuth client setup, the Google authorization request may fail. Vertex AI usage is billed according to the project's applicable pricing and quota.

### Compatibility and fallback

- Google AI Studio remains available as the existing API-key provider; it is not replaced by Vertex OAuth.
- OpenAI and DeepSeek remain available using their official API-key endpoints. Their consumer website login sessions are not used as API credentials.
- Devices without Google Play services can continue using the API-key providers.
- The current OAuth implementation uses the global Vertex endpoint only. Regional endpoints are not accepted until region-aware host validation is added.

## Security and compatibility requirements

1. Keep the current API provider configuration and provider cache intact.
2. Keep the current `ZtAgentAiChatClient` and `ZtAgentAiAgentRunner` path as the native chat implementation.
3. Do not change or migrate existing conversation history.
4. Do not grant web pages access to the Android bridge, terminal, filesystem, API keys, OAuth tokens, or app-private data.
5. Do not extract browser cookies, reuse private website endpoints, scrape private DOM state, or automate consumer web UIs to harvest answers.
6. Never treat a ChatGPT/DeepSeek website cookie or consumer web login as an API key.
7. Keep bearer tokens out of ordinary JSON settings and logs; only send a token to the validated provider endpoint.

## Browser-only fallback

Where a provider offers only a consumer website login, it can be offered as a separate browser destination/session experience. It is not a Native Chat transport and must not be shown as connected to the native chat composer. Use a dedicated WebView profile/container, do not expose a JavaScript-to-native bridge to third-party AI pages, and provide clear logout and site-data clearing controls. Prefer system browser/custom tabs for authentication when the provider requires it.

## Follow-up work

1. Add a provider-specific refresh/reconnect flow when a short-lived access token expires during an active chat session.
2. Add instrumented tests for Google AuthorizationClient success, denial, revocation, and expiry.
3. Add regression tests for existing API-key providers, streaming, tool calling, cancellation, history persistence, and provider switching.
4. Consider other OAuth-capable providers only when their documented APIs and Android authorization requirements are available.

## Key product limitation

Signing in to chatgpt.com or chat.deepseek.com in a WebView does not grant the Android app permission or a documented interface to send native-chat messages and receive responses. Native-chat support must use an official API or supported OAuth flow, not browser-cookie reuse.
