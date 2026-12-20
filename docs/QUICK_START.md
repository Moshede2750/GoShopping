# Install and play · 安装与使用

## Before joining

1. Use Java 21 with Minecraft Java 1.21.1 and NeoForge 21.1.268. Stop the server and back up the entire world, including player data, and any addon state.
2. Put one copy each of `fenestraui-neoforge-1.3.1.jar` and `goshopping-neoforge-1.0.0.jar` in the client and server mods folders. Remove older development copies. Match release hashes on both ends. Sources and Javadoc are for developers.
3. Start, join once, press K or use `/goshopping menu`. Rebind K in Controls. A level-2 operator can grant a test balance with `/goshopping admin give Alex 100` after Alex joins. Check `/goshopping balance` and `/goshopping admin reconcile`.
4. Open Admin Center and Economy Settings. Set currency, limits, fees and timezone before opening the market. Starting funds apply to new accounts. Review [settings](SETTINGS.md), [commands](COMMANDS.md), [catalog files](CONTENT_MANAGEMENT.md) and the [operator guide](ADMIN_CENTER.md). The saved world is authoritative. Export, validate and import changes explicitly.
5. After an upgrade compare balances, holds, active orders, unlisted stock, claims and the audit log with the backup. Restore all matching files together if rollback is necessary.

## First trades

Choose a category, search and compare the price per offer unit with its item count. Buyback matches the exact components of owned items. Confirm quantities and the final fee-inclusive quote. Player Market purchases credit the seller after tax. Buy Requests reserve coins until delivery, cancellation or expiry. My Shops holds the deposited items even while unlisted. Unlisting pauses sales while the expiry timer continues. A locked lot needs operator review.

Check the server day and eligibility on Daily Check-in. Claim once. Free inventory space and open Claim Inbox for overflow. Send targets online players. Use the payment command for known offline accounts. History shows balance changes. Notifications include deliveries and moderation. Report a visible shop or lot from its details. Follow [keyboard controls](UI.md) to switch themes, inspect a clipped description or cancel a sheet.

## 中文速查

客户端与服务端都使用 Java 21、Minecraft 1.21.1 和 NeoForge 21.1.268。停服备份整个世界、玩家资料和扩展数据。双方的 mods 目录各放上面两个正式主包。旧测试包即使文件名相同也要替换。进服后按 K 或输入 `/goshopping menu`。可在控制设置中改键。默认余额为零，权限等级 2 的管理员可给已加入的玩家发放测试资金。

- 在系统商店核对每份数量、限购剩余和总价。回购时物品组件也要匹配。玩家市场确认前查看含手续费总额。
- 发布求购会冻结全款，部分成交只扣已交付部分，取消或到期退回剩余金额。店铺下架保留托管物品，到期时间继续计算。被锁定时联系管理员处理。
- 每日签到按服务器时区重置。背包满时腾出空间，再到领取箱领取。转账界面只列在线玩家。交易记录显示余额变化。发现违规内容可在店铺或商品详情中举报。
- 在管理中心设置货币、限额、费率和时区，管理分类、商品、签到奖励与审核。修改初始余额只影响新账户。以世界存档为准，离线编辑导出文件后需手动导入。出现版本冲突时先刷新并核对原值。

## Troubleshooting

- **Menu unavailable**. Close other screens, check the key binding, NeoForge log, duplicate jars and matching protocol v2 builds. Level 2 is required for the Admin Center.
- **Payment or delivery uncertain**. Check history, current balance, notices and claims before retrying. Restore missing registry providers and free claim space for pending returns.
- **Unexpected reset time**. Compare the server timezone with local display time. Clock rollback does not reopen an earlier limited window.
- **Blurry or missing visual effects**. Check scale, resource packs and the Fenestra [compatibility guide](../../FenestraUI/docs/COMPATIBILITY.md). Try effects off and repeat without optional rendering mods.
- **Economy disabled or discrepancy nonzero**. Stop writes, preserve the logs and original files and follow [recovery](DATA_SCHEMA.md). Never delete the world data to clear an error.
