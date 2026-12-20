# Go Shopping 1.0.0 · 去购物

![Go Shopping · 去购物](docs/branding/cover-1920x1080.png)

[Release artwork and upload guide](docs/branding/README.md)

Go Shopping provides a server-authoritative player economy. Press **K** in a world or run `/goshopping menu` for the Marketplace Storefront. Rebind the key in Controls under Go Shopping. Browse system offers, sell to the server, run shops, trade with other players, post funded requests, check in, claim deliveries, send payments and review notifications or history. Operators with permission level 2 also see the Admin Center.

This release includes [shared catalog categories](docs/CONTENT_MANAGEMENT.md), a responsive check-in calendar and durable duplicate protection. Upgrade both ends together. Earlier development builds shared the 1.0.0 filename. Replace them and refresh cached dependencies. See the [release notes](RELEASE_NOTES.md) and [installation and player guide](docs/QUICK_START.md).

## Install

Use Minecraft Java Edition 1.21.1, NeoForge 21.1.268 and Java 21. Install both `goshopping-neoforge-1.0.0.jar` and `fenestraui-neoforge-1.3.1.jar` in the mods directory of each client and dedicated server. Fenestra UI (窗格 UI) is a separate required mod in range `[1.3.1,2.0.0)`. Only install the main jars. Back up the world before updates.

Join once to create an account. An operator can run `/goshopping admin give Alex 100`. Alex can use `/goshopping balance`, `/goshopping pay Steve 10` and `/goshopping claim` after Steve has joined. Start with [commands](docs/COMMANDS.md) and [settings](docs/SETTINGS.md). Defaults are zero starting funds, Coin / Coins / 金币, UTC and no claim expiry. All changes use the server's overworld data.

## Build

Go Shopping resolves `com.fenestra:fenestraui-neoforge:1.3.1` exclusively from `../maven-repo`. For a fresh workspace, run `./gradlew publish` in FenestraUI first. Run `./gradlew test build` (Windows `.\gradlew.bat test build`) and `./gradlew runGameTestServer`. Artifacts appear in `build/libs`. `./gradlew publish` writes `com.goshopping:goshopping-neoforge:1.0.0` with sources and API Javadoc to the workspace repository. The workspace wrapper uses Gradle 9.9.2, ModDevGradle 2.0.149 and official Mojang names.

## Guides

- [Storefront and keyboard controls](docs/UI.md), [Admin Center](docs/ADMIN_CENTER.md), [play protocol v2](docs/NETWORK.md), [QA checklist](docs/QA_CHECKLIST.md)

- [Economy rules](docs/ECONOMY_RULES.md), [world format and recovery](docs/DATA_SCHEMA.md)
- [Addon API](docs/API.md), [settlement API](docs/SETTLEMENT_API.md)
- [Architecture](docs/ARCHITECTURE.md), [decisions](docs/DECISIONS.md), [verification](docs/TESTING.md), [changes](CHANGELOG.md)

Run `/goshopping admin overview` to check supply and `/goshopping admin catalog list` to inspect the initial offers and daily cycle. See [content management](docs/CONTENT_MANAGEMENT.md) and [moderation](docs/MODERATION.md). Back up before upgrading to schema 3. An older jar cannot open the upgraded world economy. Stage 07 retains schema 3 and both public APIs.

All Rights Reserved.
