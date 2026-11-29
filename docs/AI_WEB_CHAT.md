# AI sidebar: Agent + Web Chat

The right-hand AI sidebar has a segmented switch at the top:

| **Agent** | **Web Chat** |
| --- | --- |
| The existing API based agent (providers, Terminal / Filesystem / Skill tools, history). Unchanged. | The *official* ChatGPT, DeepSeek, Gemini and Claude websites inside an Android `WebView`. |

The two modes are fully separate. Web Chat never calls the agent, never exposes the terminal or
filesystem tools to a website, and the agent never reads anything from the browser. Switching modes
only toggles visibility; agent chat history, provider settings and running requests are untouched.
(Selecting text in the terminal and sending it to the AI always switches back to **Agent**.)

## Using Web Chat

1. Open the sidebar → **Web Chat** → pick a website chip.
2. Sign in with your own account on the website. The free plan of that service applies; no API key.
3. The login is kept (WebView cookie jar on disk), so it survives app restarts.

Toolbar: back / forward, reload ⇄ stop, current host with lock, *open in secure browser tab*,
and a menu (copy link, add website, remove website, clear web login data). A thin progress bar
shows page loading and a retry screen is shown for network / TLS failures. The Android back key goes
back inside the website first and closes the sidebar when there is no history left.
File upload (`<input type="file">`) uses the system picker; downloads from approved HTTPS hosts go
to the system DownloadManager (Downloads folder, or the app's own Downloads folder if storage
permission is missing).

### Adding another AI website

*Menu → Add AI website* (name + HTTPS URL). Up to 8 sites are stored; long-press a custom chip to
remove it. Developers can ship a new built-in site by adding one `ZtAiWebProvider` to
`ZtAiWebProviderRegistry.BUILT_IN`.

### Signing in

* Email / password / magic code works inside the panel.
* **"Sign in with Google" is refused by Google inside any embedded WebView**
  (`disallowed_useragent`, a Google OAuth policy). The app does not work around this (no user-agent
  spoofing). For ChatGPT / DeepSeek / Claude use their email sign-in. When such a Google OAuth page is
  requested, the app offers to open it in a **Custom Tab** instead; note a Custom Tab uses the
  browser's own cookie jar, so it cannot sign the in-app panel in. Gemini uses the regular Google
  account sign-in which is loaded in the panel itself.
* If the in-app view cannot load a page, the toolbar's *secure browser tab* button opens the
  current page in a Custom Tab as a fallback.

## Security model

* Only `https://` (default port, no user-info) is loaded. Each provider has an allow-list of hosts
  (`ZtAiWebUrlPolicy`); a few identity hosts (Google / Apple / Microsoft sign-in, Cloudflare check)
  are allowed while logging in. Any other link opens in a Custom Tab; `http:`, `file:`, `intent:`,
  `javascript:` etc. are blocked.
* No `addJavascriptInterface()`, no script injection, no DOM scraping, no reading of cookies,
  sessions, prompts or answers. Cookies are only *flushed* to disk.
* `onReceivedSslError` always cancels (no SSL bypass). Mixed content, file/content access,
  geolocation, camera/microphone permission requests and popups are disabled. Safe Browsing is on.
* Downloads never receive the WebView's cookies; `blob:` / `data:` downloads are not supported.
* "Clear web login data" (menu) removes cookies, site storage and cache on demand. It signs out of
  every AI website, because WebView storage is app-wide.

## Lifecycle / memory

`ZtAiWebChatController` creates the `WebView` lazily on first use, pauses it with the Activity,
flushes cookies on pause/hide, releases it on severe memory pressure (history is restored when the
user returns), recovers from a crashed renderer without crashing the app, and destroys it in
`TermuxActivity.onDestroy`.

## Code map

`app/src/main/java/com/termux/zerocore/ai/web/`

| File | Role |
| --- | --- |
| `ZtAiWebChatController` | UI + WebView controller |
| `ZtAiWebProvider`, `ZtAiWebProviderRegistry` | site catalogue (built-in + custom), persisted state |
| `ZtAiWebUrlPolicy` | HTTPS / host allow-list decisions |
| `ZtAiWebSecureTab` | Custom Tabs helper |
| `ZtAiWebFileChooser`, `ZtAiWebDownloadHelper` | uploads and downloads |
| `ZtAiWebAddSiteDialog` | "Add AI website" dialog |

Integration points: `ZtAiAgentPanelHelper` (mode switch, lifecycle forwarding),
`view_ai_agent_panel.xml` (switcher + container) and `TermuxActivity` (back, pause/resume,
trim-memory, destroy).
