# Changelog

本项目遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

## [0.3.2] - 2026-12-05

### 新增
- **深色模式手动开关**：设置页「外观」分组新增 跟随系统 / 浅色 / 深色 三档，选择持久化到 DataStore；主题切换即时生效，涨跌配色同样跟随设置（此前主题只在启动时按系统判断一次）。

### 变更
- 版本号 0.3.2（versionCode 6）。

## [0.3.1] - 2026-12-05

### 修复
- **外汇行情拉不到数据**：本机网络到 `query1/query2.finance.yahoo.com` 全部超时，外汇页整页空白。数据源改为腾讯外汇（`qt.gtimg.cn` 的 `whEURUSD` 等代码，一次批量请求 + `fqkline` 日/周/月线），实测 7 个货币对全部可用；因腾讯不提供分钟级分时，外汇详情只保留日 / 周 / 月 K 线（B 档），不再显示分时。
- **挂单永远不成交**：`evaluatePendingOrders` 之前没有任何调用方，且只按“当前是否开市 + 当前最新价”判断。新增 `PendingOrderSettler`：开市后回看委托之后的分钟行情与日线，市价预约单按开盘后第一笔价格成交、限价单按第一次触及限价成交；未触及继续挂单顺延到之后的交易日。新增后台挂单巡检（与行情轮询同节奏），成交后照常写委托 / 成交 / 持仓 / 资金流水。
- **深色模式不可用**：颜色令牌改为可切换的 `AppPalette`（浅色 / 深色两套），`StockSimTheme` 内置深色配色（背景 #121212、卡片 #1C1C1E、主文字 #F2F2F7），行情卡片、详情、下单面板、资产与设置页全部跟随系统深色模式。

### 变更
- 版本号 0.3.1（versionCode 5）。
- 新增单测 `PendingOrderSettlerTest`（市价预约按开盘价、限价买卖触及、委托前行情忽略、空数据不成交）。
- README 更新外汇数据源与挂单成交口径说明；本地不再打包，APK 由 GitHub Actions 云构建发布到 Release。

## [0.3.0] - 2026-11-29

### 新增
- **外汇保证金交易**：7 个货币对（EURUSD / GBPUSD / AUDUSD / USDJPY / USDCHF / USDHKD / USDCNY），支持 1–100 倍杠杆、点差、保证金冻结、浮动盈亏、保证金水平（<100% 追保预警、<50% 自动强平）、T+0 平仓；强平在行情刷新时按浮亏从大到小逐笔执行，写资金流水（FX_OPEN / FX_CLOSE）并在 Room 事务内原子完成。
- **外汇行情**：Yahoo Finance chart v8（1m / 5m 分时、1d 日线）+ Frankfurter（ECB）→ fawazahmed0 → open.er-api 汇率降级；`fx_quotes` / `fx_klines` 本地缓存，开市期间 30 秒轮询，休市停止。
- **买入线 / 止损线 / 止盈线条件单**：详情页可设置三条价格线（可留空、可只提醒不成交），后台按行情轮询触发，触发后走与手动下单相同的引擎路径成交；条件单页可查看与取消。
- **资产页整合**：资产构成（证券市值 / 外汇保证金占用 / 外汇浮动与已实现盈亏 / 现金）、币种明细（8 币种折叠展开、缺汇率时折合显示 “—”）、外汇盈亏并入统计。
- **设置页外汇分组**：账户币种、默认杠杆、追保与强平阈值、每手佣金、点差表、报价源说明。
- **导航 6 项**：行情 / 外汇 / 详情 / 交易 / 资产 / 设置；紧凑档只显示选中项文字，平板宽档走 NavigationRail。
- **独立 Python 纸面交易脚本**（`tools/auto_trader/`）：拉同一批公开行情，按配置文件里的买入线 / 止损 / 止盈价格本地纸面交易，输出 trades.csv / equity.csv / report.md，32 项单测。

### 变更
- Room 升级到 v5，全部走显式 Migration（2→3 加 fx_quotes/fx_klines，3→4 加 conditional_orders，4→5 加 fx_positions），删除 `fallbackToDestructiveMigration`；`exportSchema = true`，schema JSON 提交在 `app/schemas/`，CI 增加 schema 非空校验。
- 多币种账户：钱包扩为 8 币种（CNY/USD/EUR/JPY/GBP/HKD/CHF/AUD），JPY 的 minorUnitScale 为 0（1000 JPY 的 minorUnits = 1000），金额计算全程 Long/BigDecimal，无 Double。
- 行情与汇率的失败态严格区分：Failure → “—”，Empty → “暂无数据”，Stale → 数值 + “更新于 HH:mm · 离线数据”。

### 已知限制（0.3.0 未做，按提示词范围红线）
- 外汇不做止损止盈单（SL/TP）、不做隔夜利息（swap，仅保留 `FxSwapCalculator` 接口 TODO）、不做交叉盘、不做对冲锁仓。
- 强平只在行情刷新时检查，日更汇率源下保证金水平不是逐笔更新。
- 条件单触发依赖前台轮询节奏（开市 5–30 秒），不做交易所级实时撮合。

## [0.2.1] - 2026-11-28

### 变更
- GitHub Actions 云构建改为通过仓库 Secrets 解码 keystore，产出 **release 签名** APK 并发布到 Releases（资产名 `stock-sim-<版本>.apk`）；未配置 Secrets 时自动退回 debug 包。
- `app/build.gradle.kts` 签名配置支持环境变量 `KEYSTORE_PATH` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`，本地仍走 `keystore.properties`。

## [0.2.0] - 2026-11-28

### 新增
- 现金管理：设置页可对人民币 / 美元 / 澳元手工入金、出金，写资金流水（CASH_ADJUST），余额不足会被拒绝。
- 多币种钱包：除人民币 / 美元外新增澳元（AUD）、日元（JPY）、英镑（GBP）钱包，资产合计按实时汇率折算，缺汇率时合计显示 “—”。
- 外汇交易（T+0）：资产页新增“外汇”卡片，支持美元、澳元、日元、英镑兑人民币即时兑换，记录在 `fx_trades` 与资金流水。
- 实时汇率源：Frankfurter（ECB）→ fawazahmed0/currency-api → open.er-api → 腾讯 whUSDCNY 逐级降级，60 秒缓存。
- 预约单：非交易时段下单不再直接拒单，改为挂单并在开盘后自动执行（限价单按限价、市价单按最新价）。

### 修复
- 平板（≥ 840dp）双栏下点“行情”会收起详情回到单栏，点“详情”再展开主从双栏；之前只有右侧内容变化、导航无反馈。

## [0.1.0] - 2026-11-27

首个可用版本：虚拟资金模拟交易。

### 新增
- 行情：自选列表、指数条、搜索、分时与日/周/月 K 线（自绘 Canvas），30 日走势缩略图。
- 交易：市价/限价买入卖出、订单与成交记录、限价单撤销、T+1 可卖冻结、涨跌停与停牌校验。
- 资产：总资产与双币种小计、收益曲线（1 周/1 月/3 月/全部）、最大回撤/胜率/交易次数、持仓占比环形图、最近流水。
- 设置：刷新频率、涨跌配色（红涨/绿涨/按市场）、A 股费率、重置账户（二次确认）。
- 数据：腾讯行情为主源，Room 缓存 + 离线 Stale 回退；失败一律渲染 "—"，不渲染 0。
- 自适应：手机底部导航、平板分栏、宽屏 NavigationRail 主从布局。

### 已知限制
见 README「已知限制」一节。
