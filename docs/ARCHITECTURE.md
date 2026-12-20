# Architecture

The common entry point registers server lifecycle, login/logout, post-tick and Brigadier handlers on NeoForge's game bus and Protocol on the mod bus. It binds one session to the running MinecraftServer at ServerStartingEvent and drops it at ServerStoppingEvent. Session lookup checks identity and thread. A previously retained API fails once the server stops. The required dependency is declared in the mod metadata and resolved exclusively from the workspace repository.

## Stage 07 boundary

Protocol holds the common wire types and an unbound client receiver. Only the physical-client ShoppingClient mod binds that receiver. It looks up the current screen on delivery. Storefront, Sheet, PlayerPages and AdminPages are reachable from the physical client entry only. They compose the public Fenestra PanelScreen, Desktop, Controls, Field, ItemPicker and Node APIs. Presentation contains the headless controller and exact quote helpers. Gateway belongs to Gameplay and owns per-login tickets, projections and the authenticated service dispatch. [Network](NETWORK.md) describes the contract. External integrations should call the documented [public API](API.md) and [settlement API](SETTLEMENT_API.md) on the server thread and observe TransactionEvent and GameplayEvent after commit.

## State and commands

WorldData binds one SavedData to overworld storage. State holds immutable record values in server-private maps and queues. Engine rebuilds the case-insensitive name index, reserved totals, active counts, sorted expiry queue and closed queue on startup. Login creates the initial ledger group. Online ticks supply playtime and logout refreshes the directory. The server clock supplies timestamps independently of tick progress.

EconomyCommands maps command sources to an Admin with an identity and a live vanilla permission check. Engine validates again for privileged operations. SettingsService validates complete candidate settings, checks existing balances, holds and claims, and stages the revision and audit. Consumers always consult the current settings. Economy.Currency is a detached display snapshot for client synchronization.

## Transaction path

1. Enforce the live server thread and reject reentry. Check the actor, request and bounded arguments. Hash a canonical representation with sorted object keys and ordered lists.
2. Replay a matching retained result or reject conflicting reuse. Apply the appropriate request budget.
3. Build an Engine.Plan over affected records. Reads see previous legs of the same plan. Validate all debits, reserved amounts, external sinks, final caps, counters and the net posting sum. Prepare the immutable receipt and any item image.
4. Recheck the inventory snapshot and install predecoded slot changes. Install account and hold records, settings, ledger, audit and receipt in one server call. Mark dirty. Publish one immutable money event. No listener runs during validation or slot installation.

Internal modules can compose Plan.post, mint, burn, audit and a prepared Items.Change through Engine.run. Keep any preflight and commit on the same thread. A new escrow category must join the posting invariant, schema, reconciliation and recovery tests before use. External integrations receive only Economy.

## Scope of atomicity

A failed validation has no economic effects. Server memory changes are sequential. NeoForge writes the economy on world saves and Minecraft saves player inventories separately. An abrupt process or disk failure between those writes can leave snapshots from different ticks. Back up and restore world and player data together. A command receipt does not imply a synchronous disk flush. No cross-file crash transaction is claimed.

## Stage 06 service boundary

GoShopping.game(server) resolves the internal live Gameplay service. Catalog provides privileged editing and per-player views. Market handles owner management, sales, requests and due work. CheckIn provides state, calendar and claims. Operations handles reports, moderation and cached diagnostics. Gameplay also owns notification paging and read acknowledgements. These package-private services are the integration point for Stage 07. Derive UUID and Admin from the authenticated connection and run queries and mutations on the server thread. Return only authorized projections. Never serialize State, storage, internal sessions or private case records for public clients.

GameData holds records inside State. Engine.Plan stages validated map changes, typed events and up to two inventory images. PlayerStorage checks both source and destination images and decodes all changed slots before the first write. Offline delivery uses the inbox. The plan checks postings and caps before installation, updates indexes, ledger, audit and receipt, marks dirty and then dispatches notifications. Failed validation discards the plan. Operation receipts retain identifiers and applied amounts. For new objects the transaction metadata id is the generated ID. Entity revision is the committing sequence. Catalog has its own shared revision. Replays return the original receipt.

Due work uses a sorted deadline index and per-seller pending index. Rebuild these from persisted records at startup. No full market scan occurs on each tick. Searches scan bounded tables on demand. Buyback ownership and delivery checks run on the returned page only. The overview refreshes at a new sequence or UTC second. Queue inspection and file administration stay privileged. Read queries can reject with Rules.Failure carrying an Economy.Code. Gateway limits query frequency and emits invalidations. Storefront translates failures, keeps a single pending request and replaces page fragments without recreating its window. A bounded back stack holds the last 16 routes and scroll offsets.
