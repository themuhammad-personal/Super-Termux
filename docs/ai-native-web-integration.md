# Native Chat AI connection design

Status: design baseline for `feature/native-web-ai-connection`.

## Goal

Add a native-chat connection path without changing the existing API provider, agent runner,
tool execution, conversation history, or terminal integration.

## Current architecture

- `ZtAiAgentPanelHelper` owns the right-sidebar native chat UI and send lifecycle.
- `ZtAgentAiConfigHelper` stores the active API provider configuration.
- `ZtAgentAiChatClient` sends OpenAI-compatible HTTP requests and parses streaming/tool responses.
- `ZtAgentAiAgentRunner` orchestrates tool calls against the existing terminal/filesystem tools.

The current client requires an API URL, API key, and model. A consumer website login is not
an API credential and cannot be substituted into its Bearer-authenticated request.

## Non-negotiable compatibility

1. Keep the current API provider configuration and provider cache intact.
2. Keep the current `ZtAgentAiChatClient` and `ZtAgentAiAgentRunner` path as the default API path.
3. Do not change or migrate existing conversation history.
4. Do not grant a web page access to the Android bridge, terminal, filesystem, API keys, or app-private data.
5. Do not extract browser cookies, reuse private website endpoints, scrape private DOM state, or automate consumer web UIs to harvest answers.

## Native-chat connection contract

A provider may appear as a Native Chat connection only when it exposes a documented and
permitted programmatic interface for the user's account, such as an official API or supported
OAuth flow. The adapter must implement:

- explicit user-authorized sign-in/connection;
- documented token storage and revocation;
- a message transport with cancellation and clear error reporting;
- streaming where officially supported;
- capability reporting (tools, attachments, context limits);
- no assumption that a consumer web subscription includes API access.

The app must never treat a ChatGPT/DeepSeek website cookie or web login as an API key.

## Browser-only fallback

Where a provider offers only a consumer website login, it can be offered as a separate
browser destination/session experience. It is not a Native Chat transport and must not be
shown as connected to the native chat composer. Use a dedicated WebView profile/container,
do not expose a JavaScript-to-native bridge to third-party AI pages, and provide clear logout
and site-data clearing controls. Prefer system browser/custom tabs for authentication when
the provider requires it.

## Implementation sequence

1. Introduce a connection-mode model independent of the existing API provider identifier.
2. Add a transport interface matching the native chat lifecycle; retain the current HTTP client
   as the existing API implementation.
3. Add only provider adapters backed by documented official APIs/OAuth.
4. Add a separate browser-only entry for providers without supported native-chat auth.
5. Add regression tests for API mode, tool calling, cancellation, history persistence, and
   mode switching.

## Acceptance criteria

- Existing API provider settings and conversations continue to work unchanged.
- Switching connection modes never silently changes or overwrites API keys.
- A provider cannot be marked Native Chat connected without a valid supported auth flow.
- WebView content has no privileged Android JavaScript interface.
- Unsupported providers display a clear explanation instead of pretending website login
  enables native message transport.

## Key product limitation

A user signing in to chatgpt.com or chat.deepseek.com in a WebView does not grant the Android
app permission or a documented interface to send native-chat messages and receive responses.
The website session is isolated from the provider's API. Native-chat support therefore depends
on an official API/OAuth integration, not merely on browser login.
