# AI Web Chat in the right sidebar

The AI sidebar now has two modes:

- **Agent** keeps the existing provider/API-backed Termux agent and its tools.
- **Web Chat** embeds the official ChatGPT, DeepSeek, Gemini, or Claude website in an Android WebView. Users sign in with their own website account.

## Important behavior

Web Chat is a normal browser surface. It is not an API provider and does not feed website responses into the Termux agent. Website subscriptions, free-tier limits, regional availability, and login policies remain controlled by each provider.

The embedded browser intentionally has no JavaScript-to-native bridge. It does not inspect page DOM, read prompts, extract cookies/tokens, or automate website conversations. Unsupported HTTPS destinations are opened in the system browser; non-HTTPS navigation is blocked. SSL certificate errors are cancelled. Mixed content, file access, and content access are disabled.

Cookies and web storage are managed by Android WebView and persist across provider switches. The **Clear** action removes the WebView cookie jar and browser cache/history for this app. This may sign the user out of all AI websites in the embedded browser.

## Provider integration boundary

If a website blocks embedded sign-in or requires an external browser, use the system browser or the provider's supported API. Do not scrape website interfaces or reuse website session cookies as API credentials. To make the Termux Agent execute tools, use an official API/provider integration that supports tool/function calling; browser login alone cannot grant that capability.

## Follow-up hardening

- Run the Android Gradle build and test sign-in flows on supported Android versions.
- Confirm provider OAuth redirect domains against current provider behavior; add only necessary HTTPS hosts to the allowlist.
- Consider a dedicated per-provider WebView data directory/profile if separate cookie jars are required.
- Review the repository's signing-key history and rotate any release key/password that was ever committed publicly.
