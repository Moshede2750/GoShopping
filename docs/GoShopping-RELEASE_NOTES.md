# Go Shopping 1.0.0

Install the main jar together with Fenestra UI 1.3.1 on Minecraft Java 1.21.1, NeoForge 21.1.268 and Java 21. The accepted dependency range is `[1.3.1,2.0.0)`. See [quick start](docs/QUICK_START.md) for both languages.

This release includes System Shop, Buyback, Player Market, funded requests, My Shops and Daily Check-in. K opens the bilingual storefront. Payments, history, notifications, reports, safe inbox delivery, live content administration, moderation and a public settlement API use one world economy.

The storefront keeps three-column cards, bottom-aligned actions, stable description space, pinned pagers, a full-height calendar and bilingual category icons. The server rejects reused committed IDs after receipts expire, earlier quota windows, withdrawals under moderation locks and incomplete current-schema data. The client accepts full admin directory pages.

## Upgrade and limits

Replace all development 1.0.0 jars, refresh Maven caches and match the release SHA-256. Protocol v2 and gameplay format 2 require matching builds. Back up the complete world and addon state. The outer schema remains 3. Public Stage 05 and 06 API sources are unchanged.

The world records up to 4,194,304 committed caller IDs. See [capacity and legacy recovery](docs/DATA_SCHEMA.md). Older discarded operations are unknowable. Ordinary saves do not provide crash-atomic commits across player files and world data. An addon namespace assumes trusted installed code. Eligibility checks use server account history and playtime. Text matching covers common lookalikes and may match accented words.

The [verification record](docs/STAGE_07_VERIFICATION.md) covers automated tests, an independent API consumer, dedicated GameTest and real integrated-client captures. Follow the [manual checklist](docs/QA_CHECKLIST.md) for native IME, physical multiplayer, optional shaders, assistive technology and device-specific behavior.
