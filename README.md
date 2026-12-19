# Go Shopping · 去购物

**A server-authoritative marketplace economy for Minecraft Java 1.21.1 on NeoForge.**  
System Shop, Buyback, player-run shops, funded Buy Requests, Daily Check-in, Claim Inbox, payments, reports, and a full operator Admin Center — behind one bilingual, desktop-class storefront.

> 服务器权威的玩家市场与经济模组，适用于 Minecraft Java 1.21.1 / NeoForge。界面由同仓库发布的 [Fenestra UI · 窗格 UI](#fenestra-ui--窗格-ui) 提供。

This is the public release hub for the two mods. It contains the release notes, the official screenshot gallery, and the release downloads. **Live site:** [moshede2750.github.io/GoShopping](https://moshede2750.github.io/GoShopping/)

![Go Shopping home · light theme](screenshots/en_us/goshopping/01-home.png)

## What's inside

| Area | What you can do |
| --- | --- |
| **System Shop & Buyback** | Buy server offers with stock, per-player limits, bundles and exact item components; sell matching items back. |
| **Player Market & My Shops** | Open a shop, list the items you own, set prices and stock, and manage unlisted lots and pending returns. |
| **Buy Requests** | Reserve your coins upfront, let other players fill the order in parts, and get the unspent balance back on cancel or expiry. |
| **Daily Check-in** | Claim server-configured rewards, see your streak, eligibility and next reset, and browse a full calendar. |
| **Claim Inbox & Notifications** | Collect deliveries safely when inventory space is available and stay informed about payments, sales, reports and returns. |
| **Payments & History** | Send coins to online players in the interface or to existing accounts by command; review every balance change. |
| **Admin Center** | Operators can manage offers, rewards, categories and their icons, stock, economy settings, reports and moderation, trusted players, blocked terms, audit logs, imports and exports. |

The storefront has English and Simplified Chinese interfaces and Light, Dark, Glass and High Contrast themes. All UI is drawn with Fenestra UI.

## Install

Use **Minecraft Java 1.21.1**, **NeoForge 21.1.268** and **Java 21**.

1. Back up the complete world, player data and addon state before upgrading.
2. Install both main JARs in the `mods` folder of every client **and** server:
   - `goshopping-neoforge-1.0.0.jar`
   - `fenestraui-neoforge-1.3.1.jar`
3. Start the game, join the world and press **K**, or run `/goshopping menu`.
4. Operators with vanilla permission level **2 or higher** can open the Admin Center.

Go Shopping requires Fenestra UI on both sides, version `[1.3.1,2.0.0)`. Use matching client and server builds. Replace earlier development copies, including earlier jars labelled 1.0.0. For more detail see the [install notes](release/INSTALL.txt) and [release notes](docs/GoShopping-RELEASE_NOTES.md).

## Download

| File | Use |
| --- | --- |
| [goshopping-neoforge-1.0.0.jar](release/mods/goshopping-neoforge-1.0.0.jar) | Go Shopping 1.0.0 main JAR |
| [fenestraui-neoforge-1.3.1.jar](release/mods/fenestraui-neoforge-1.3.1.jar) | Fenestra UI 1.3.1 main JAR (required) |
| [GoShopping-1.0.0-FenestraUI-1.3.1.zip](release/GoShopping-1.0.0-FenestraUI-1.3.1.zip) | Both JARs together for first-time installation |
| [INSTALL.txt](release/INSTALL.txt) | Short English and Chinese install steps |
| [SHA256SUMS.txt](release/SHA256SUMS.txt) | SHA-256 checksums for both main JARs |
| [Go Shopping release notes](docs/GoShopping-RELEASE_NOTES.md) | Features, upgrade notes and limits |
| [Fenestra UI release notes](docs/FenestraUI-RELEASE_NOTES.md) | Library changes and compatibility notes |

SHA-256:

```text
06ADD3C6C562943BF0F72AFA0175D4C205214F5560B022BA2B1F1A94D15DC76C  goshopping-neoforge-1.0.0.jar
7CA0F084F9FB5780265BBBE835906B96524E2AC6D78E894680BE6CE64F5C2D8C  fenestraui-neoforge-1.3.1.jar
```

## Screenshots

All official screenshots are real in-game captures at **2560 × 1440**, GUI scale 3. The full set — 12 Go Shopping and 9 Fenestra UI images per language — is in [screenshots](screenshots/). Captions, alt text and recommended gallery order are in [screenshots/captions.md](screenshots/captions.md); open the [live screenshot gallery](https://moshede2750.github.io/GoShopping/gallery.html), or download `gallery.html` from the repository for offline browsing. Demo names and balances are fictional.

| Go Shopping | Fenestra UI |
| --- | --- |
| ![System Shop with aligned cards](screenshots/en_us/goshopping/02-system-shop.png) | ![Fenestra UI gallery in Light](screenshots/en_us/fenestraui/01-gallery-light.png) |
| ![Daily Check-in with calendar](screenshots/en_us/goshopping/06-check-in.png) | ![Fenestra UI charts](screenshots/en_us/fenestraui/05-charts.png) |

Chinese screenshots live under [screenshots/zh_cn](screenshots/zh_cn/).

## Fenestra UI · 窗格 UI

**Fenestra UI 1.3.1** is the standalone, reusable interface library used by Go Shopping. It includes a retained layout engine, input and focus handling, virtualized lists, forms and tables, sheets and dialogs, charts, a map/canvas, a node board, narrative views and an item picker.

- Four themes: **Light**, **Dark**, **Glass** (with backdrop blur where supported and a tint fallback) and opaque **High Contrast**.
- Bundled Inter, JetBrains Mono, Noto Sans SC and Noto Serif SC fonts, distributed under the SIL Open Font License 1.1.
- Public, documented APIs for other mods; no economy concepts are built into the library.
- Try the gallery in a world with `/fenestraui gallery`, or run `/fenestraui stress 10000` for the virtual table demo.

[Fenestra UI release notes](docs/FenestraUI-RELEASE_NOTES.md) cover changes and compatibility. Install the Fenestra UI JAR on the client, and on servers that host mods requiring it.

## Administration and backups

An operator with permission level 2 or above can open the **Admin Center**. Start in **Economy Settings** to configure the currency, fees, limits, reset time zone and other rules. Content definitions, categories with item icons, reports, audit history and settings are managed there. The world save holds the live settings/content. Use the explicit export → validate → import workflow for file-based edits.

Back up the whole world, player files and addon data together before upgrading. Save writes are not one cross-file atomic transaction, so restore all matching data together when rolling back. Existing development builds and saves need the final matching set. See the release notes for upgrade and schema details.

## Credits and license

Developed by **Moshede2750**. Go Shopping and Fenestra UI are **All Rights Reserved**.

Fenestra UI includes third-party fonts under the SIL Open Font License 1.1 with their notices bundled in the JAR. Go Shopping includes no custom shaders or renderer code. Some screenshots contain item icons and names from Minecraft for illustration; Minecraft is a trademark of Mojang AB. This project is not affiliated with Mojang or Microsoft.
