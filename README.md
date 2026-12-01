# Yogi Browser

A small, fast, private Android browser with no ads. It has big, easy-to-read buttons and text, so elders can use it comfortably.
It is built on Android's own web engine (System WebView) with Kotlin. All views are built in code, with no XML layouts, and R8 shrinks the release build.

**Download:** the latest APK is on the [Releases](https://github.com/yogeshhtr/YogiBrowser/releases) page (`YogiBrowser.apk`).
Every build is signed with the same key, so a new version installs over the old one and keeps your bookmarks and settings.

## Features (111)

**Privacy and blocking**
1. Ad blocking with **EasyList**: network rules (`||domain^`, `*`, `^`, `|`, `@@` exceptions, `$third-party`)
2. Tracker blocking with **EasyPrivacy**
3. **Steven Black** unified hosts list (ads and malware)
4. Optional lists for cookie notices and annoyances (Fanboy)
5. Hides the empty boxes ads leave behind (cosmetic `##` rules injected as CSS before the page draws)
6. Shields on or off for each site (tap the 🛡 badge, or long-press it)
7. A badge with the blocked count, per-host details, and running totals on the new-tab page
8. Your own block list and allow list
9. **Built-in private DNS**: DNS-over-HTTPS to AdGuard DNS, Mullvad (ad block), Quad9, Cloudflare 1.1.1.2 or 1.1.1.3
10. **DNS shield**: every host a page contacts is checked with that resolver. Anything it refuses (0.0.0.0 or NXDOMAIN) is blocked, and a blocked main page shows a clear "Open anyway" page
11. One-tap Android Private DNS setup for the whole phone. It copies the hostname and opens Android settings
12. HTTPS-only mode. It asks before falling back to an insecure site
13. Removes tracking parameters from links (`utm_*`, `fbclid`, `gclid`, `msclkid`, YouTube `si`, …)
14. Fingerprinting protection basics: per-page canvas noise, battery API hidden, rounded hardware numbers
15. Blocks third-party cookies
16. Global Privacy Control and Do Not Track
17. Pop-up blocker: new windows are allowed only after a tap
18. Incognito tabs with **their own cookie and storage profile**, which is deleted when the last incognito tab closes. This needs a current Android System WebView; older ones get an honest warning
19. Clear data when closing the app
20. A Clear data panel for history, cookies, cache or everything
21. Asks before a site uses the camera, microphone, location or DRM

**YouTube and media**

22. YouTube without ads: ad data is removed from the player response, ad slots are hidden, and leftover ads are skipped
23. **SponsorBlock**: skips sponsors, self-promotion, reminders and more (you pick the categories)
24. Background play, with Play, Pause and Stop in the notification
25. Picture-in-picture: press Home while a video plays, or use Menu → Pop-out video
26. Video speed control from 0.5× to 3×, with an optional YouTube default
27. Full-screen video turns sideways
28. No autoplay

**Extensions**

29. User scripts in Tampermonkey/Greasemonkey style (`// ==UserScript==`, `@match`, `@include`, `@exclude`, `@run-at`, `GM_*` basics). Install them from a link, from a file, or by opening any `.user.js` link
30. User styles in Stylus/UserCSS style. `@-moz-document domain()/url-prefix()` is supported
31. Dark mode for every site
32. Reader view, with warm paper colours if you like
33. Translate page
34. Pinch-zoom everywhere, even on sites that block it

**Browsing**

35. Tabs with groups
36. Resting tabs: only a few tabs stay in memory, and the rest keep their back history and wake up when opened
37. Reopen closed tabs
38. Bookmarks with folders and search
39. Hand-picked starter bookmarks in five folders: **Learning, Entertainment, News, Sports, Gadgets** (about 38 sites)
40. History with search, grouped by day
41. Speed-dial new-tab page with big tiles
42. Address-bar suggestions from your own bookmarks and history (nothing is sent anywhere)
43. 8 search engines: DuckDuckGo (default), Startpage, Mojeek, Qwant, Ecosia, Google, Bing, Wikipedia
44. Voice search
45. **Built-in QR scanner:** live camera with a light button, or read a QR code from a photo or screenshot. It understands links (with a scam check and Link X-ray), Wi-Fi codes (shows and copies the password), phone numbers, email, SMS and map locations. It keeps a list of recent scans and uses the open-source ZXing decoder (Apache 2.0)
46. Find in page
47. Desktop site, per site
48. Text size for all sites or for one site
49. Large-text menus (Normal, Large, Extra large)
50. Night mode
51. Download manager with progress, open and delete
52. Save as PDF and print
53. Save pages for offline reading
54. Share and copy clean links
55. Add any site to the Home screen
56. Long-press menu for links and images
57. Bottom bar with Back, Forward, Home, **＋ New tab** (long-press for incognito), Tabs and Menu. Gestures: swipe the bottom bar to switch tabs, long-press Back for back history, long-press the tab count for a new tab, long-press reload to skip the cache
58. JavaScript on or off per site
59. Data saver on mobile data: no pictures or web fonts
60. Backup and restore of settings, bookmarks and scripts in one JSON file
61. Can be the default browser. It also opens shared links and the "Search" option on selected text
62. Fast start: baseline profile, R8 shrinking, one WebView created at launch, filter lists loaded in the background

**New in version 2 (30 more)**

63. **Smart full-screen rotation.** Tall videos (shorts, vertical dramas) stay upright and wide videos turn sideways. You can also choose "Always sideways" or "Don't rotate".
64. **Discover news:** World, Nepal, नेपाली, South Asia, Americas and Europe, from BBC, Al Jazeera, Guardian, NPR, DW, France 24, Kathmandu Post, Onlinekhabar, Himalayan Times, Nepali Times, Republica, Setopati, Ratopati, The Hindu, Dawn and more
65. **Discover topics:** Sports (all, cricket, football), Tech & Gadgets, Phones, Science & Learning, Health, Business and Entertainment
66. **Big-story ranking:** stories reported by several outlets rise to the top with a "Big story · N sources" badge and links to each version
67. Add your own news feeds (any RSS or Atom link)
68. **Link X-ray:** long-press a link to see every redirect and the final site before you open it, with warnings
69. **Scam guard:** warns when a page that asks for passwords, PINs or card numbers uses a look-alike address, pretends to be a bank or brand (including eSewa, Khalti, Nepali banks), or isn't secure
70. A warning before downloading app files (APK)
71. Read aloud (text-to-speech) in the page's language, with speed control. It keeps reading when the screen is off
72. Auto-scroll for hands-free reading, with adjustable speed
73. Volume keys turn pages
74. Easy tap: bigger, better spaced links and buttons on every site
75. Easy read: calm spacing and a clear font on every site
76. Calm mode: no animations or moving effects
77. Grayscale mode
78. Copy unlock: select and copy text on sites that block it
79. No sticky bars: headers and banners stop following you down the page
80. Mute a site
81. Screen time per site (today and the last 7 days), with gentle daily limits
82. Private page notes that show again when you come back to that page
83. Watch a page for changes, or for a word or price such as "In stock" (checked each time you open the app)
84. Tab sessions: save the open tabs as a named set and reopen them later
85. Auto-close tabs you haven't used for 3, 7, 14 or 30 days
86. No duplicate tabs: opening a page that's already open switches to its tab
87. "Open copied link" in the address bar
88. Family mode: Cloudflare family DNS and SafeSearch on Google, Bing, DuckDuckGo and Yahoo
89. A privacy grade (what the page would track without Yogi) and the page's load time
90. Screenshot to your photos, with sharing
91. Copy the page's text
92. Warm screen filter: always on, or from 9 pm to 6 am

**Version 3: smart, private and faster (19 more)**

Smart features run entirely on the phone, with no cloud AI, no account, and nothing uploaded. One switch turns them all off.

93. **Quick summary:** the key points of an article picked on the phone with TextRank, plus reading time and how hard it is to read
94. **Ask this page:** type a question, and Yogi finds the passages that answer it (BM25 ranking, as classic search engines use). Tap one to jump to it
95. **Skim highlights:** marks the key paragraphs in yellow, right on the page
96. **Search what I've read:** find any page you visited by words that were *on* it (SQLite full-text index, kept only on this phone, never for incognito, erased with history)
97. **Tidy tabs:** groups loose tabs by site and topic (News, Video, Shopping, Learning, Money, Travel…)
98. **Voice control:** "open YouTube", "search weather Kathmandu", "read this", "summarize", "bigger text", "scroll down", "go back", "news", "night mode"
99. **Article helper:** offers Summary and Reader on long articles
100. **Offer to translate** pages written in another language
101. **Today's brief:** the top stories across several sources on the new-tab page (fetched on Wi-Fi, shown instantly from cache)
102. **Ask my AI app:** if you choose, sends the page to your own assistant app (Gemini, ChatGPT, Claude…). Nothing happens automatically
103. One master switch for all smart features
104. **Skip tracking redirects (debouncing):** links through google.com/url, l.facebook.com, l.instagram.com, out.reddit.com and similar go straight to the real site
105. 30 more tracking parameters removed from links (`gad_source`, `_gl`, `pk_*`, `mtm_*`, HubSpot, Branch, `li_fat_id`, …)
106. **Hide my phone model:** the same reduced user agent Chrome uses (`Linux; Android 10; K`)
107. **WebGL and Web Audio fingerprint protection:** a generic GPU name and tiny per-visit audio noise
108. **Speed:** hidden tabs get a low renderer priority (Android 8+)
109. **Speed:** smoother scrolling by pre-drawing the visible tab (`offscreenPreRaster`)
110. **Speed:** Safe Browsing starts in the background at launch, so the first page doesn't wait for it
111. **Speed:** the DNS shield pre-checks your most-visited sites at start, so the first visit doesn't wait for a lookup

## Research notes (December 2026)

What we checked, and what went into the app:

* **Performance.** Android's WebView guides recommend renderer priority policies per WebView and starting Safe Browsing early. Both are used. The newer `startUpWebView` async start-up API needs a newer AndroidX WebKit than this build uses, so it's listed as a future step.
  Other measures already in the app: resting background tabs with saved history, `pauseTimers` in the background, an index-based blocker, and a baseline profile.
* **Privacy.** Brave's public write-ups describe *farbling* (random noise on canvas and Web Audio reads) and *debouncing* (skipping bounce-tracking redirects). Yogi now does both, in a simpler form, along with tracking-parameter stripping and a reduced user agent.
  Left out on purpose: blocking WebRTC (it breaks video calls, and Chromium already hides local IPs with mDNS) and per-site cookie wiping (WebView can't delete cookies one site at a time reliably).
* **AI features.** The 2025–26 direction across Chrome (Gemini), Edge, Samsung (Perplexity) and others is: summarize the page, ask about the page, compare or organize tabs, voice control, and "agentic" browsing.
  Security researchers warn that agents with access across sites weaken the web's same-origin protections. Firefox lets users switch all AI off with one toggle.
  Yogi therefore does the useful parts **on the phone** with classic, explainable methods, sends nothing to any AI service, has no browsing agent, and has one off switch.

Sources: [Manage WebView objects](https://developer.android.com/guide/webapps/managing-webview) · [Optimize WebView startup](https://developer.android.com/develop/ui/views/layout/webapps/optimize-webview-startup) · [Brave: Fingerprinting defenses 2.0](https://brave.com/privacy-updates/4-fingerprinting-defenses-2.0/) · [Brave fingerprinting protections wiki](https://github.com/brave/brave-browser/wiki/Fingerprinting-Protections) · [Brave privacy updates: debouncing](https://brave.com/privacy-updates/15-grab-bag-3/) · [Gemini in Chrome on Android](https://blog.google/products-and-platforms/products/chrome/bringing-chrome-ai-to-android/) · [Best AI browsers 2026 (TechRepublic)](https://www.techrepublic.com/article/news-best-ai-browsers-2026/) · [AI browser security (AIMultiple)](https://aimultiple.com/ai-browser-security)

## How the blocking works

* Domain rules from the hosts file and from `||domain^` filters are stored as **sorted 64-bit hashes**, about 1–2 MB for 150,000 domains. Each request does one binary search per parent domain.
* Other EasyList network rules are **indexed by a word** in each rule, so a request is only tested against the few rules that share a word with its URL.
  Rules with options the browser can't check (`domain=`, `redirect`, `csp`, …) are skipped, so the blocker stays safe and doesn't break sites.
* Element-hiding rules become CSS, injected before any page script runs (`addDocumentStartJavaScript`). Site-specific rules are added when the page appears.
* Lists download over the private-DNS client every week (Wi-Fi only by default) and are compiled once into small files, which makes startup instant.
  Until the first download, a small built-in starter list is used.

## Honest limits

* **Chrome or Firefox extensions can't run.** Android WebView has no extension system, so Yogi Browser runs user scripts and user styles instead, plus the built-in extensions above.
* **WebView does its own DNS lookups** with the phone's DNS, so the browser can't send page traffic through DoH itself.
  Yogi Browser's own requests (filter lists, SponsorBlock, script installs) use DoH, and the DNS shield blocks whatever the chosen resolver refuses.
  To encrypt every lookup on the phone, use the **Private DNS** button, which uses Android's DNS-over-TLS.
* Discover depends on each publisher keeping its RSS feed online. A source that is down is skipped and counted ("5 of 6 sources loaded").
* Watched pages are checked when you open the app, not in the background, which keeps the app light and saves battery.
* YouTube changes often, so an ad may occasionally start before the skipper removes it.
* **No video downloading**, because YouTube's terms forbid it.
* Fingerprinting protection covers the basics (canvas, battery, hardware numbers). It is not a full anti-fingerprinting browser.

## Data sources and licences

| Source | Use | Licence / terms |
|---|---|---|
| [EasyList, EasyPrivacy](https://easylist.to/) | Downloaded filter lists (not changed or bundled) | GPLv3 or CC BY-SA 3.0 |
| [Fanboy lists](https://www.fanboy.co.nz/) | Optional lists | GPLv3 or CC BY-SA 3.0 |
| [Steven Black hosts](https://github.com/StevenBlack/hosts) | Downloaded hosts list | MIT |
| [SponsorBlock](https://sponsor.ajay.app/) | Skip segments (only a 4-character SHA-256 prefix of the video ID is sent) | Data CC BY-NC-SA 4.0. Attributed in the app |
| AdGuard DNS, Mullvad DNS, Quad9, Cloudflare | Public DoH resolvers | Each provider's own terms |
| Discover feeds (BBC, Al Jazeera, Guardian, NPR, DW, Kathmandu Post, Onlinekhabar, ESPN, The Verge, NASA, WHO, …) | Public RSS feeds: headline, short summary and link only. Articles open on the publisher's own site | Each publisher's feed terms (personal reading) |
| OkHttp, AndroidX, ZXing core | Libraries | Apache 2.0 |

The built-in starter list (`app/src/main/assets/seed.txt`) was written for this app. Requests from the app's own client use the generic user agent `YogiBrowser/1.0 (Android)`, and nothing personal is sent.

## Build

The project has no Gradle wrapper in git. GitHub Actions generates one, runs `./gradlew assembleRelease`, and publishes `YogiBrowser.apk` as release `v<run number>`.
On a build error, the run page shows the compiler errors as annotations.

* Kotlin 1.9.20, AGP 8.2, minSdk 21, compile/target SDK 34
* Package `com.yogi.browser`
* Signed with `yogibrowser.p12`, so updates install over older versions
