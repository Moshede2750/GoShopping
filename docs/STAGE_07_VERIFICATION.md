# Stage 07 verification refreshed for release

Rechecked on 2026-12-19 against Go Shopping 1.0.0, protocol 2, gameplay manifest 2 and Fenestra UI 1.3.1. This replaces the earlier development evidence. Its archived copy is in [baseline](../../Verification/08/baseline/STAGE_07_VERIFICATION.md). The [release report](../../Verification/08/RELEASE_REPORT.md) includes baseline counts, exact Gradle flags, defects, performance samples, hashes and limitations.

## Evidence

- [Chinese matrix and interaction log](../../Verification/08/clients/stage07-zh_cn/review/results.txt) and [English matrix and interaction log](../../Verification/08/clients/stage07-en_us/review/results.txt)
- [Original framebuffers beside B references](../../Verification/08/screens.html). The references remain static concepts. Where B lacks an exact screen the gallery names the related reference.
- [Chinese dark catalog at 2560 × 1440 scale 3](../../Verification/08/clients/stage07-zh_cn/review/2560x1440-g3-SYSTEM.png), [English light settings at 1600 × 967 scale 5](../../Verification/08/clients/stage07-en_us/review/matrix-1600x967-g5-SETTINGS.png), [Chinese calendar at 1600 × 920 scale 3](../../Verification/08/clients/stage07-zh_cn/review/matrix-1600x920-g3-DAILY.png)
- [Category picker](../../Verification/08/clients/stage07-zh_cn/review/categories/picker.png), [duplicate rejection](../../Verification/08/clients/stage07-zh_cn/review/categories/duplicate.png), [same-world restart](../../Verification/08/clients/stage07-zh_cn/review/categories/restart.png)
- [Verification log](../../Verification/08/verified.log) and [published-jar smoke](../../Verification/08/installed.log)

## Automated coverage

Each language completed 29 routes at 72 size and scale combinations. The runs covered Auto and all integer scales up to the higher of 5 or the client's reported cap. The fixture sets the game framebuffer and forces extra scales with Window.setGuiScale. The client's settings menu capped 1600 × 967 at 4. This run also exercised effective scale 5 there. Light, Dark, Glass and High Contrast rotated across the matrix. This was not a complete cross product of themes and scales.

| Framebuffer | Auto cap | Integer scales |
| --- | --- | --- |
| 640 × 360, 800 × 405 | 1 | 1–5 |
| 854 × 480 | 2 | 1–5 |
| 1024 × 768, 1280 × 720, 1600 × 920 | 3 | 1–5 |
| 1600 × 967, 1920 × 1080 | 4 | 1–5 |
| 2560 × 1440, 3440 × 1440 | 6 | 1–6 |
| 3840 × 2160 | 9 | 1–9 |

Both runs checked attached window identity, position, header and navigation geometry, independent rails, last-entry reveal, horizontal overflow, failed nodes, first-card visibility and the calendar bottom edge. The harness checked fixed description and action slots, scrollable descriptions and first/last-page pager positions. The Chinese first row had three 96 × 20 action buttons at y=233. Its settings controls remained at y=442 as the page changed from 18 to 17 rows. The English system shop kept the controls at y=422 for 12 rows, the scrolled page and two rows. The currency group showed nine settings without paging. These are logical coordinates in the interaction fixtures.

The scenarios exercised K, the menu command, keyboard traversal, group arrows, composition and cancellation followed by committed search, delayed help, expansion, refresh, confirmation and cancellation. Measured hover/focus help samples were 518–542 active milliseconds. The Chinese run also changed category labels, assigned icons, checked invalid edits and reloaded the same integrated world with 81 accounts. The last four resolutions used a synthetic bulk fixture including a 42-row blocked-terms page. Both languages saved 158 top-level images apiece, with 205 Chinese and 174 English images including subfolders.

The fresh clean build passed 96 Go Shopping and 117 Fenestra tests with no skips. Both dedicated GameTest launches passed 1/1, including the existing-world launch. Class logging confirmed common registration without the player or admin screens on the server. All four Stage 06 public source files matched. The independent installed client resolved the final Maven binaries and opened and closed the storefront 12 times.

## Repeat and interpret

Use [testing](TESTING.md) and the [exact release sequence](../../Verification/08/RELEASE_REPORT.md). Keep the two review folders outside build during clean. Pass their common parent to `qa/verify-stage07.ps1 -EvidenceRoot` after publication. The gallery captures and the release harness are excluded from the main jars.

Automated geometry and selected visual inspection do not establish legibility for every monitor, scale and translation. No manual certification is claimed for native IME, clipboard, narrator, remote clients, driver memory, shader packs or operating-system window transitions. Follow the [interactive checklist](QA_CHECKLIST.md).
