# 模拟股票（stock-sim）

一个只用公开行情接口、本地虚拟资金的 A 股 / 美股模拟交易 App。Kotlin + Jetpack Compose + Material 3，单 Activity，手机与平板自适应。

> 仅用于学习与模拟练习，不构成投资建议。行情来自公开免费接口，可能延迟或中断。

## 功能

- **行情**：指数条（上证、深证、创业板、道指、纳指、标普）+ 自选列表，最新价、涨跌幅、30 日走势缩略图；下拉刷新、左滑删除、搜索添加。
- **详情**：分时 / 日K / 周K / 月K 自绘图表（蜡烛 + MA5/10/20/60 + 成交量副图 + 十字光标 + 双指缩放），开高低昨收、量额、换手、PE、PB、市值等指标；买入 / 卖出面板。
- **交易**：市价 / 限价下单，A 股 T+1、整手校验、涨跌停限制、佣金 / 印花税 / 过户费计算；持仓、当前委托（可撤）、历史成交、已实现盈亏四个页签。收盘或非交易时段下的单会变成**预约单**，开盘后自动按限价（限价单）或最新价（市价单）执行。
- **资产**：总资产（人民币 + 美元、澳元、日元、英镑按实时汇率折算合计）、净值曲线（1 周 / 1 月 / 3 月 / 全部）、区间收益、最大回撤、胜率、交易次数、平均持有天数、持仓占比环形图、最近 10 笔成交。
- **外汇（T+0）**：美元、澳元、日元、英镑兑人民币的实时汇率，用钱包里的现金直接兑换（无杠杆、无手续费），记录在“外汇”卡片与资金流水里。
- **设置**：数据源与刷新频率、交易规则（每手股数、涨跌幅开关）、费率、涨跌配色（红涨绿跌 / 绿涨红跌 / 按市场自动）、**现金管理（模拟入金 / 出金，支持人民币 / 美元 / 澳元 / 日元 / 英镑）**、重置账户、CSV 导出。

## 截图

> 截图位：安装 `dist/app-debug.apk`（或自行打包）后依次截取「行情 / 详情 / 交易 / 资产 / 设置」五屏，放在 `docs/screenshots/` 下并替换此段。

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
| 紧凑 `< 600dp` | 底部 `NavigationBar`（五项） | 单页切换，下单用 `ModalBottomSheet` | 单列，内容宽度撑满（页边距 20dp） |
| 中等 `600–840dp` | 底部导航 | 详情页 40 / 60 分栏（左信息、右图表 / 下单） | 单列，卡片最大 720dp 居中 |
| 宽 `≥ 840dp` | 左侧 `NavigationRail` | 点“行情”= 单栏自选列表；点“详情”= 主从双栏（左列表 + 右详情，下单右栏 360–420dp） | 资产页两列；内容最大 1200dp |

- 平板触摸目标不小于 48dp，页边距 32dp，卡片居中限宽 720dp。
- 布局状态用 `rememberSaveable` + ViewModel 保存，横竖屏切换不丢当前标的与页签。

## 目录结构

```
app/src/main/java/com/stocksim/app/
├── core/model      # Money（Long 分为单位）、Symbol、Quote、Candle、Order/Fill/Position、设置
├── core/rules      # 市场规则：A股 / 美股 / 港股（每手、T+1、涨跌停、交易时段、费用）
├── core/engine     # 撮合引擎、资金账本、组合计算、净值曲线（纯 Kotlin，可 JVM 单测）
├── data/provider   # QuoteProvider 实现：腾讯行情 + 缓存兜底（ProviderResult 四态）
├── data/remote     # OkHttp 单例、GBK 解码、腾讯接口地址与字段下标
├── data/local      # Room 数据库、DataStore 设置
├── data/repo       # 行情 / 交易 / 设置仓库
├── di              # 手写 AppContainer（无 DI 框架）
└── ui              # 主题、五个页面、四个自绘图表、ViewModel
```

> 说明：按提示词的分层（core / data / ui）落在单个 `:app` 模块内，目录即分层；单元测试都在 `app/src/test/java/com/stocksim/app/...` 下，CI 的 `:app:testDebugUnitTest` 会执行全部测试。

## 测试

```bash
./gradlew :app:testDebugUnitTest
```

覆盖：腾讯 GBK 解码与三个市场字段下标、停牌空值、K 线多 key 回退、分时、搜索、汇率与汇率兜底；Money 大量小额累加不产生一分钱误差；A 股 / 美股跨时区收盘快照交易日；交易引擎（整手、T+1、涨跌停、费率、资金不足、限价触发、部分卖出与清仓）；组合与净值计算（缺汇率 / 缺行情时合计为 “—”）；图表数学（MA、缩放、归一化、扇区）；价格格式化（失败显示 “—”，不显示 0）。

## 已知限制

- 行情来自免费公开接口，可能有几十秒延迟，也可能临时不可用；收盘后不再自动轮询实时行情，需要手动刷新。
- 没有分红、送股、除权除息处理（`CorporateActionHandler` 仅预留接口）。
- 港股只提供行情，不支持模拟交易（港股每手股数未接入真实数据，避免撮合口径错误）。
- 外汇交易是模拟撮合：按公开中间价即时兑换，不模拟点差、滑点与银行手续费；汇率源更新频率取决于上游（ECB 工作日 / 每日一次），不是逐笔行情。
- “现金管理”只改现金余额并记流水，不改持仓成本价；入金相当于给自己发钱，出金不能把余额调成负数。
- 美股节假日按常见规则（含 observed 平移）近似判断，极端调休可能不准。
- 不做部分成交：限价单要么整单成交，要么保持挂单 / 撤单。
- 免费接口稳定性不受控制，接口变更会导致行情获取失败（界面会明确显示失败而不是 0）。

## 许可证

MIT，见 [LICENSE](LICENSE)。
