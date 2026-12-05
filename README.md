# 模拟股票（stock-sim）

一个只用公开行情接口、本地虚拟资金的 A 股 / 美股模拟交易 App。Kotlin + Jetpack Compose + Material 3，单 Activity，手机与平板自适应。

> 仅用于学习与模拟练习，不构成投资建议。行情来自公开免费接口，可能延迟或中断。

## 功能

- **行情**：指数条（上证、深证、创业板、道指、纳指、标普）+ 自选列表，最新价、涨跌幅、30 日走势缩略图；下拉刷新、左滑删除、搜索添加。
- **详情**：分时 / 日K / 周K / 月K 自绘图表（蜡烛 + MA5/10/20/60 + 成交量副图 + 十字光标 + 双指缩放，无成交量的品种自动隐藏副图），开高低昨收、量额、换手、PE、PB、市值等指标；买入 / 卖出面板。
- **条件单（买入线 / 止损线 / 止盈线）**：详情页可设置三条价格线（可留空、可只提醒不成交），后台按行情轮询触发，触发后走与手动下单相同的引擎路径；条件单页可查看、取消。
- **交易**：市价 / 限价下单，A 股 T+1、整手校验、涨跌停限制、佣金 / 印花税 / 过户费计算；持仓、当前委托（可撤）、历史成交、已实现盈亏四个页签。收盘或非交易时段下的单会变成**预约单**，开盘后自动按限价（限价单）或最新价（市价单）执行。
- **外汇保证金**：7 个货币对（EURUSD / GBPUSD / AUDUSD / USDJPY / USDCHF / USDHKD / USDCNY），1–100 倍杠杆、固定点差、保证金冻结、浮动盈亏、保证金水平（<100% 追保预警、<50% 自动强平）、T+0 平仓；强平在行情刷新时按浮亏从大到小执行，写资金流水并在 Room 事务内原子完成。
- **资产**：总资产（人民币 + 7 个外币按实时汇率折算，缺汇率显示 “—”）、净值曲线（1 周 / 1 月 / 3 月 / 全部）、区间收益、最大回撤、胜率、交易次数、平均持有天数、持仓占比环形图、资产构成（证券 / 外汇保证金占用 / 外汇浮动与已实现盈亏 / 现金）、币种明细（8 币种折叠）、最近 10 笔成交。
- **外汇兑换（T+0）**：美元、欧元、日元、英镑、澳元、港币、瑞士法郎兑人民币的实时汇率，用钱包现金直接兑换（无杠杆、无手续费），记录在资产页“外汇”卡片与资金流水。
- **深色模式**：颜色令牌浅色 / 深色两套，设置页可切换 跟随系统 / 浅色 / 深色 并持久化；行情卡片、详情、下单面板、资产与设置全部适配。
- **设置**：数据源与刷新频率、交易规则（每手股数、涨跌幅开关）、费率、涨跌配色（红涨绿跌 / 绿涨红跌 / 按市场自动）、外汇保证金分组（杠杆 / 追保与强平阈值 / 每手佣金 / 点差表）、**现金管理（模拟入金 / 出金，支持 8 币种）**、重置账户、CSV 导出。
- **Python 纸面交易脚本**：`tools/auto_trader/` 独立脚本，拉同一批公开行情，按配置文件里的买入线 / 止损 / 止盈价格本地纸面交易，输出 CSV 与 Markdown 报告。

## 界面

六个页面：行情（自选 + 指数条）、外汇（权益条 + 货币对网格 + 持仓）、详情（K 线 + 下单面板）、交易（证券 / 外汇保证金两段）、资产（总资产 + 构成 + 曲线 + 币种明细）、设置（数据源 / 规则 / 费率 / 外汇 / 现金管理）。

手机（<600dp）底部五项导航 + 详情吸底下单；平板（≥840dp）左侧 NavigationRail + 行情/详情主从双栏、外汇列表与详情同屏、资产两列。真实设备截图暂未随仓库提供，安装后可直接查看。

## 数据来源与延迟

| 用途 | 接口 | 说明 |
| --- | --- | --- |
| 实时行情 | `https://qt.gtimg.cn/q=` | 腾讯公开行情，GBK 编码，批量一次请求多标的 |
| K 线 | `https://web.ifzq.gtimg.cn/appstock/app/fqkline/get` | 前复权日 / 周 / 月线 |
| 分时 | `https://web.ifzq.gtimg.cn/appstock/app/minute/query` | 当日分钟线 |
| 搜索 | `https://smartbox.gtimg.cn/s3/` | 代码 / 名称联想 |
| 汇率（主） | `https://api.frankfurter.dev/v1/latest?base=USD&symbols=CNY,AUD,JPY,GBP` | 欧洲央行 ECB 参考汇率，工作日更新 |
| 汇率（备） | `https://unpkg.com/@fawazahmed0/currency-api@latest/v1/currencies/usd.min.json` | 每日更新，无速率限制 |
| 汇率（兜底） | `https://open.er-api.com/v6/latest/USD` / `https://qt.gtimg.cn/q=whUSDCNY` | 前三个都失败时依次回退；全失败则外汇兑换停用并提示，不做 1:1 折算 |
| 外汇实时报价 | `https://qt.gtimg.cn/q=whEURUSD,whGBPUSD,...` | B 档（无分钟级）：一次批量请求拿 7 个货币对最新价 / 昨收 / 开高低 / 涨跌；日、周、月 K 线走 `fqkline`（`data.<code>.day|week|month`）；开市 30 秒轮询、休市停止。早期使用的 Yahoo chart 实测本机网络全部超时，已弃用 |
| 外汇汇率交叉校验 | Frankfurter（ECB） | 与 Yahoo 中间价偏差 > 0.5% 时以 ECB 为准，详见 `docs/FX-DATASOURCE.md` |

- 行情来自公开接口，可能有延迟，仅供模拟练习。
- 界面按交易所时区（`Asia/Shanghai` / `America/New_York` / `Asia/Hong_Kong`）判断交易时段，不依赖设备时区。
- 取不到数据时界面显示 “—”（获取失败）或 “暂无数据”（确实为空），**不会把失败渲染成 0**；网络异常时若有缓存会展示缓存值并标注 “更新于 HH:mm · 离线数据”。
- 汇率同样遵循这条红线：汇率缺失时总资产合计显示 “—”，兑换按钮直接停用。

## 构建与安装

环境：JDK 17、Android SDK 35（compileSdk / targetSdk 35、minSdk 26）。

```bash
# 单元测试
./gradlew :app:testDebugUnitTest
# 打包 Debug APK（产物 app/build/outputs/apk/debug/app-debug.apk）
./gradlew :app:assembleDebug
```

Android Studio 直接打开根目录即可运行；CI（`.github/workflows/android.yml`）在 push / PR 到 `main` 时跑单测，并在配置了签名 Secrets 时打包 **签名 release APK**（未配置时退回 debug APK），上传测试报告与 APK 构建产物。

不想本地构建？每次 push 到 `main`，GitHub Actions 会云构建并把 APK 发布到 [Releases](https://github.com/Hrism37/stock-sim/releases)：下载 `stock-sim-<版本>.apk` 直接安装即可（仅供学习与模拟练习）。

Release 签名：仓库不包含任何私钥。本地执行 `tools/gen-keystore.sh` 生成 keystore 与 `keystore.properties`（均被 `.gitignore` 忽略），随后 `./gradlew :app:assembleRelease`；缺少签名配置时 release 任务会明确失败而不是产出未签名包。

云端签名（可选）：把 `tools/gen-keystore.sh` 生成的 `stock-sim-release.jks` 以 base64 存进仓库 Secrets（`KEYSTORE_BASE64`），再配置 `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`，CI 会把它解码到临时目录并用环境变量 `KEYSTORE_PATH` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD` 签名 release 包；没配这些 Secrets 时 CI 自动退回 debug 包。

## Adaptive Layout（断点 → 布局）

基于 Material 3 `WindowSizeClass`，断点变化不会重建 ViewModel，也不会整页重新拉数据。

| 宽度 | 导航 | 行情 / 详情 | 交易 / 资产 / 设置 |
| --- | --- | --- | --- |
| 紧凑 `< 600dp` | 底部 `NavigationBar`（六项，仅选中项显示文字） | 单页切换，下单用 `ModalBottomSheet` | 单列，内容宽度撑满（页边距 20dp） |
| 中等 `600–840dp` | 底部导航（六项） | 详情页 40 / 60 分栏（左信息、右图表 / 下单）；外汇页 45 / 55 分栏 | 单列，卡片最大 720dp 居中 |
| 宽 `≥ 840dp` | 左侧 `NavigationRail` | 点“行情”= 单栏自选列表；点“详情”= 主从双栏（左列表 + 右详情，下单右栏 360–420dp）；外汇页列表 + 详情同屏 | 资产页两列；内容最大 1200dp |

- 平板触摸目标不小于 48dp，页边距 32dp，卡片居中限宽 720dp。
- 布局状态用 `rememberSaveable` + ViewModel 保存，横竖屏切换不丢当前标的与页签。

## 目录结构

```
app/src/main/java/com/stocksim/app/
├── core/model      # Money（Long 分为单位）、Symbol、Quote、Candle、Order/Fill/Position、FxPrice/FxInstrument/FxPosition、Cash/WalletSet、设置
├── core/rules      # 市场规则：A股 / 美股 / 港股 / 外汇保证金（每手、T+1/T+0、涨跌停、交易时段、费用）
├── core/engine     # 撮合引擎、资金账本、组合计算、净值曲线、外汇保证金引擎、条件单评估（纯 Kotlin，可 JVM 单测）
├── data/provider   # QuoteProvider 实现：腾讯行情 + 腾讯外汇 + 缓存兜底（ProviderResult 四态）；fx/ 解析器
├── data/remote     # OkHttp 单例、GBK 解码、腾讯接口地址与字段下标
├── data/local      # Room 数据库（v5，显式 Migration + schema 导出）、DataStore 设置
├── data/repo       # 行情 / 交易 / 设置仓库
├── di              # 手写 AppContainer（无 DI 框架）
├── ui              # 主题、六个页面、四个自绘图表、ViewModel
└── tools/          # 签名脚本、Python 纸面交易脚本（auto_trader）
```

> 说明：按提示词的分层（core / data / ui）落在单个 `:app` 模块内，目录即分层；单元测试都在 `app/src/test/java/com/stocksim/app/...` 下，CI 的 `:app:testDebugUnitTest` 会执行全部测试。

## 测试

```bash
./gradlew :app:testDebugUnitTest
```

覆盖：腾讯 GBK 解码与三个市场字段下标、停牌空值、K 线多 key 回退、分时、搜索、汇率与汇率兜底；Money 大量小额累加不产生一分钱误差；A 股 / 美股跨时区收盘快照交易日；交易引擎（整手、T+1、涨跌停、费率、资金不足、限价触发、部分卖出与清仓）；组合与净值计算（缺汇率 / 缺行情时合计为 “—”）；图表数学（MA、缩放、归一化、扇区）；价格格式化（失败显示 “—”，不显示 0）；外汇保证金（pip 与小数位、ask/bid 点差、保证金手算、多空浮动盈亏、保证金水平、强平顺序、强平反解价）、多币种钱包（JPY minorUnits、8 币种小额累加无误差、跨币种运算抛异常）、外汇规则（周末休市与下次开盘、36 小时过期报价）、外汇行情解析（Yahoo chart / Frankfurter / fawazahmed0 / 区间汇率）、外汇持仓映射与条件单触发（买入线 / 止损 / 止盈、一轮最多一个、空仓只允许买入线）。

## 已知限制

- 行情来自免费公开接口，可能有几十秒延迟，也可能临时不可用；收盘后不再自动轮询实时行情，需要手动刷新。
- 没有分红、送股、除权除息处理（`CorporateActionHandler` 仅预留接口）。
- 港股只提供行情，不支持模拟交易（港股每手股数未接入真实数据，避免撮合口径错误）。
- 外汇交易是模拟撮合：按公开中间价即时兑换，不模拟点差、滑点与银行手续费；汇率源更新频率取决于上游（ECB 工作日 / 每日一次），不是逐笔行情。
- “现金管理”只改现金余额并记流水，不改持仓成本价；入金相当于给自己发钱，出金不能把余额调成负数。
- 美股节假日按常见规则（含 observed 平移）近似判断，极端调休可能不准。
- 不做部分成交：限价单要么整单成交，要么保持挂单 / 撤单。
- 挂单与预约单按历史行情判定：开市后回看委托之后的分钟行情与日线，市价预约单按开盘后第一笔价格成交，限价单按第一次触及限价成交；当天没触及就顺延到之后的交易日，不会用「现在的最新价」倒推成交。
- 免费接口稳定性不受控制，接口变更会导致行情获取失败（界面会明确显示失败而不是 0）。
- 外汇保证金：不做止损止盈单（SL/TP）、不做隔夜利息（swap，仅保留 `FxSwapCalculator` 接口 TODO）、不做交叉盘、不做对冲锁仓；点差为固定值，不模拟滑点与流动性。
- 外汇强平只在行情刷新时检查（开市 30 秒一轮，休市停止）；日更汇率源下保证金水平不是逐笔更新。
- 外汇报价来自腾讯 `qt.gtimg.cn` 的 `wh` 系列接口，只有实时快照与日 / 周 / 月 K 线，没有分钟分时；接口不可用时页面显示 “—” 与离线数据，不会显示 0。
- 条件单依赖前台轮询节奏（开市 5–30 秒），不是交易所级实时撮合；触发后按市价整单成交，不做部分成交。

## 外汇保证金验收审计（28 条）

逐条对照提示词第 10 轮的验收清单；「走样」写明差在哪，不写“基本实现”。

| # | 审计项 | 状态 |
| --- | --- | --- |
| 1 | Money 携带币种，跨币种相加会抛异常 | 走样：`Money` 仍是单一 `minorUnits`，币种由 `Cash(currency, amount)` / `WalletSet` 包装，跨币种 `plus/minus` 抛 `IllegalArgumentException`。不改 `Money` 的原因是不破坏股票侧全部调用点 |
| 2 | JPY 的 minorUnitScale = 0，1000 JPY 的 minorUnits 是 1000 | 已实现 |
| 3 | USDJPY 3 位小数、EURUSD 5 位小数，显示不丢尾零 | 已实现（`FxPrice.toDisplayString()` 定长补零） |
| 4 | pip 定义：含 JPY = 0.01，其余 = 0.0001 | 已实现（`FxInstrument.pipSize`） |
| 5 | 手数用 Long microLots，全程无 Double | 已实现（`microLots: Long`，1 手 = 1_000_000；`core/engine` 无金额语义 Double） |
| 6 | 开仓只冻结保证金，且只冻结账户币种 | 已实现（冻结从 CNY 钱包扣，名义价值只用于校验） |
| 7 | BUY 用 ask、SELL 用 bid，刚开仓即有点差浮亏 | 已实现 |
| 8 | marginLevel < 100 预警、< 50 强平，强平按亏损最大优先 | 已实现（权益条芯片预警；强平巡检 30 秒一轮） |
| 9 | 强平在 Room @Transaction 内原子完成，有 CashLedger 流水 | 已实现（`FX_CLOSE` 流水 + 钱包 + 删仓同事务） |
| 10 | stopOutPrice 反解值代回公式 ≈ 50% | 已实现（单测断言代回 = 50） |
| 11 | 外汇 T+0，与股票 T+1 逻辑隔离 | 已实现（`FxRules` 独立于 `AshareRules`） |
| 12 | 周末（America/New_York）拒单，文案含下次开盘时间且不硬编码 | 已实现（`FxRules.sessionHint` 用 `ZonedDateTime` 格式化下次开盘） |
| 13 | 缺汇率 → 合计渲染 — 并标注未折算币种数 | 已实现（合计 null → “—”；币种明细逐行“折合 —”） |
| 14 | ProviderResult.Failure → UI 渲染 —，绝不渲染 0 | 已实现 |
| 15 | 导航 6 项，紧凑档 onlyShowSelectedLabels，指示器 ≤56dp | 已实现 |
| 16 | 320dp 宽度下 6 项导航不截断不溢出 | 待真机验证：按 6 项等分 + 仅选中项显示文字实现，未在 320dp 真机跑过 |
| 17 | bid / ask 用中性色，涨跌色只用于涨跌额与浮动盈亏 | 已实现 |
| 18 | 所有数字开 tnum，行情跳动时不左右抖 | 已实现 |
| 19 | 外汇 K 线隐藏成交量副图，不留空白 | 已实现（本轮补：无成交量数据时 `KLineLayout.hasVolume=false`，副图与间距一起收起） |
| 20 | 外汇详情隐藏 PE / PB / 换手 / 市值 | 已实现（只留今开/最高/最低/昨收/点差/52 周高低） |
| 21 | 股票侧行为一字未变（T+1、涨跌停、费率、K 线、搜索） | 已实现（只新增 `Market.FX` 分支与外币折算） |
| 22 | 未引入任何新第三方依赖 | 已实现 |
| 23 | Room 有 Migration，无 fallbackToDestructiveMigration | 已实现（v2→3→4→5 显式迁移 + schema 导出） |
| 24 | 界面无字面量颜色，新增 token 只有 Warning 一个 | 走样：`FxQuotesScreen` 的 `WarningColor` 与图表 MA 颜色仍是 `Color(0x...)` 字面量，主题未统一成 token |
| 25 | README 无占位符残留，断点表已更新为 6 项 | 已实现 |
| 26 | testDebugUnitTest 全绿，CI 全绿 | 已实现（186 个 JVM 单测全绿；GitHub Actions 本次 push 全绿，含 schema 校验、单测、debug 与签名 release APK） |
| 27 | 未做 SL/TP、未做 swap、未做加密货币、未做交叉盘 | 已实现（`FxSwapCalculator` 仅接口 TODO） |
| 28 | DrawScope 内无集合运算与 Money 计算 | 已实现（Path / 坐标 / 包围盒全部 `remember` 预计算） |

## 许可证

MIT，见 [LICENSE](LICENSE)。
