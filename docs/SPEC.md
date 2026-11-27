模拟股票 App · 给 DSH 的分轮提示词

目标：A股+美股双市场、可切换多数据源的虚拟资金模拟交易 Android 应用；浅色 iOS 金融风、手机平板自适应。

用法（先读这段）

一轮一个提示词块，按第 0 → 5 轮顺序发给 DSH，不要合并。每轮做完先验收再进下一轮。

模型档位按之前的结论：中高档编码模型 + 推理中高，不要开最高档（会把上一轮的模块顺手重写）。

每轮我都写死了「约束」段落。不要删——那是防止 DSH 扩大改动范围的主要手段。

提示词里所有接口行为都是我实机验证过的（见文末附录），DSH 若怀疑，让它自己 curl 复测，不许凭记忆编接口。

涉及费率、印花税率的具体数值我标了 ⚠️需核对，做成可配置项，不要写死在业务分支里。

第 0 轮 · 工程骨架 + 全局约定

你要新建一个 Android 项目，包名 com.stocksim.app，仓库目录 stock-sim。本轮只做骨架和公共契约，不实现任何业务逻辑，不写 UI 界面。允许出现 TODO 占位。【硬性技术栈】- Kotlin 2.0.x + Jetpack Compose + Material 3，单 Activity- minSdk 26 / targetSdk 35 / compileSdk 35 / JVM 17- 依赖只允许：Compose BOM、lifecycle、navigation、activity-compose、  Room、DataStore Preferences、OkHttp、kotlinx-serialization-json、kotlinx-coroutines、  junit + coroutines-test + room-testing- 禁止引入任何第三方图表库、任何 DI 框架（手搭 AppContainer，参考我其它仓库的风格）- 不写 Gradle wrapper 之外的构建脚本；带 .gitignore（排除 keystore.properties、*.keystore、build/）【模块与包结构】按下面建空文件与接口签名，先不填实现：  core/model      Symbol, Market, Quote, Candle, Order, Fill, Position, AccountSnapshot, Money  core/rules      MarketRules（接口）, AshareRules, UsRules, HkRules  core/engine     PaperTradingEngine, CashLedger, PortfolioCalculator, EquityCurveBuilder  data/provider   QuoteProvider（接口）, TencentQuoteProvider, FallbackQuoteProvider, ProviderResult  data/remote     HttpFactory, GbkBody（扩展）, TencentEndpoints  data/local      AppDatabase, QuoteCacheDao, OrderDao, FillDao, PositionDao, SnapshotDao, SettingsStore  data/repo       QuoteRepository, TradingRepository, SettingsRepository  ui/theme        Color, Type, Shape, Theme（浅色为主，预留深色）  ui/app          Navigation 骨架, WindowSizeClassAdaptive 脚手架  ui/screens      quote / detail / trade / assets / settings 五个空 Composable【公共契约，必须先定死，后续轮次不许改签名】- Money：内部用 Long 存最小货币单位（分/美分），禁止用 Double 表示金额。提供 add/minus/times(Int)/divide 与 fromDecimal(String, currency)。所有金额运算走 Money。- Symbol(market: Market, code: String)，Market 枚举 = ASHARE, US, HK。  Symbol.providerCode(tier) 负责拼各端点要求的代码形态，例如：  实时用 "sh600519" / "usAAPL" / "hk00700"；K线用 "sh600519" / "usAAPL.OQ" / "hk00700"。  美股 K 线必须带交易所后缀（.OQ / .N），后缀从本地映射表取，取不到时尝试 .OQ 再试 .N，失败降级为不可用。- QuoteProvider 接口：  suspend fun quotes(symbols: List<Symbol>): ProviderResult<List<Quote>>  suspend fun kline(symbol: Symbol, period: KlinePeriod, count: Int): ProviderResult<List<Candle>>  suspend fun intraday(symbol: Symbol): ProviderResult<List<MinutePoint>>      // MinutePoint(time: String, price: Double, cumVolume: Long, cumAmount: Double)  suspend fun search(keyword: String): ProviderResult<List<Symbol>>  suspend fun fxRate(target: Currency): ProviderResult<BigDecimal>  val id: String- ProviderResult<T> = Success(data, providerId, fetchedAt) | Stale(data, ageMillis, reason) | Empty(reason) | Failure(reason)  关键：**"没有数据"和"取数失败"必须是不同类型**。UI 层遇到 Failure 一律渲染 "—"，  绝对不允许渲染成 0。这条是这个项目的第一设计红线。【全局约定】- 网络层统一 OkHttp，单例，连接池复用；所有请求设 connectTimeout=8s / readTimeout=10s。- 除 qt.gtimg.cn 的实时接口外，其余接口必须带浏览器 User-Agent；请求头集中在 HttpFactory，不散落各处。- 磁盘缓存：行情与 K 线进 Room，带 fetchedAt；读缓存命中即返回 Stale，后台再刷新。- 所有时间以交易所本地时区为准（Asia/Shanghai / America/New_York / Asia/Hong_Kong），  交易日判断、收盘快照、T+1 可卖判定全部走交易所时区，禁止依赖设备默认时区。【约束】本轮只创建文件、接口、空实现和构建脚本。不要写任何真实网络请求逻辑，不要画任何界面。完成后输出：目录树、全部接口的完整 Kotlin 签名清单、以及一句"本轮未实现的部分"列表。

验收：./gradlew :app:assembleDebug 通过（骨架无实现也应能编译）；包结构齐全；ProviderResult 有 Failure 分支。

第 1 轮 · 数据层（腾讯系接口，已实测）

上一轮骨架已就位。本轮只实现 data/remote、data/provider、data/repo 三层，把腾讯系行情接口打通。禁止改 core/model 和 core/rules 的接口签名，禁止动 ui/。【以下接口全部是我实测通过的，直接用，不要自己发明接口；若某条不通，先 curl 复测再报告，不许静默换源】1) 多市场实时行情（批量）   GET https://qt.gtimg.cn/q=sh600519,sz000001,usAAPL,hk00700,sh000001   返回 text/html; charset=GBK，形如 v_sh600519="1~贵州茅台~600519~1472.36~1469.00~1469.99~39808~..."   - 必须按 GBK 解码响应体，否则股票名乱码。这是本层最容易踩的坑。   - 字段以 ~ 分隔，索引语义（实测）：     0 市场标记  1 名称  2 代码  3 最新价  4 昨收  5 今开     6 成交量(手)  7 外盘  8 内盘  9..28 五档买卖盘（价/量交替）     30 时间戳(A股形如 20261127161454)  31 涨跌额  32 涨跌幅%     33 最高  34 最低  35 价格/量/额拼接串  36 成交量  37 成交额(万)     38 换手率%  39 PE(TTM)  41 成交额  42 振幅%  43 流通市值(亿)  44 总市值(亿)  45 PB   - **美股和港股的索引布局与 A 股不同**：美股日期形如 "2026-11-25 16:00:02"，     并且多出一个显式币种字段 "USD"。禁止用同一套下标解三个市场。     为每个市场写独立 parser，字段下标集中放在一个 object 里并加注释说明。   - 停牌/无成交时部分字段为空串或 0，解析要容错，空价一律产出 Failure 而不是 0。2) K线（日/周/月，支持前复权）   GET https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=sh600519,day,,,320,qfq   GET 同上，period 可为 day/week/month；美股写 usAAPL.OQ，港股写 hk00700   返回 UTF-8 JSON：{"code":0,"msg":"","data":{"sh600519":{"qfqday":[["2026-06-03","开","收","高","低","量"],...]}}}   - A股/港股复权数据 key 是 qfqday/qfqweek/qfqmonth；**美股实测直接是 day/month**（不带 qfq 前缀）。     解析时要按优先级尝试多个 key 名，取到哪个用哪个，取不到报 Failure。3) 分时（当日分钟线）   GET https://web.ifzq.gtimg.cn/appstock/app/minute/query?code=sh600519   JSON 里 data.<code>.data.data 是 ["0930 1469.99 491 72176509.00", ...] 的字符串数组，按空格切。4) 搜索   GET https://smartbox.gtimg.cn/s3/?v=2&q=%E8%8C%85%E5%8F%B0&t=all   返回 v_hint="sh~600519~贵州茅台~gzmt~GP-A"，多条以 ^ 分隔，中文是 \uXXXX 转义，需反转义。   过滤掉 t=all 返回的场内基金/债券等不需要的类型，只保留股票与指数。5) 汇率（总资产折算用）   GET https://qt.gtimg.cn/q=whUSDCNY   GBK，索引 3 是最新价（实测 6.6541）。备份源：https://open.er-api.com/v6/latest/USD（UTF-8 JSON，无需 Key）。【本轮必须实现的机制】- QuoteRepository 做三件事：批量合并（一次请求拿多个自选，不要 N 次请求）、请求节流（同批代码 3 秒内不重复发）、  失败退避（连续失败按 5s/15s/60s 阶梯退避，成功后复位）。- 轮询节奏按交易所时区的交易时段决定：盘中 5s、集合竞价后 15s、收盘后停止实时轮询（只留手动刷新）。  收盘后继续轮询属于 bug。- Room 缓存：quotes 表 + klines 表，写入 fetchedAt；启动时先出缓存再拉网络，UI 能立刻渲染。- FallbackQuoteProvider 实现成"只读缓存的降级源"：网络全挂时返回 Stale（带 ageMillis），  不要再去实现新的第三方接口。【约束】只允许新增/修改 data/ 下的文件，core/model 与 core/rules 的签名不得改动。不要写任何 UI。不要新增第三方依赖。输出 unified diff，并在最后列出"仍需真实设备验证的点"。本轮完成的判定标准：写一个临时 main/JVM 测试，跑通上面 5 个接口的解析（GBK 解码后股票名为正确中文、K线至少拿到 100 根、分时至少 100 个点、搜索能命中贵州茅台、汇率非 0）。把测试代码留在仓库里，命名 data/src/test/.../TencentParsingTest.kt，这就是本项目第一批测试。

验收：TencentParsingTest 跑通且名称不乱码；adb logcat 看批量请求一次拿多标的；断网时面板显示 — 而不是 0。

第 2 轮 · 模拟交易引擎（钱的部分，纯函数 + 可测）

本轮实现 core/rules 与 core/engine，全部写成不依赖 Android framework 的纯 Kotlin，以便 JVM 单元测试。禁止动 data/ 和 ui/。【MarketRules：按市场分派，A股与美股规则不同，必须抽象不能硬编码在 UI】- lotSize：A股 100 股整数倍；美股 1 股（支持碎股）；港股按每手股数（数据源拿不到就默认 100 并在设置里可改）- settlement：A股 T+1（当日买入不可卖，可卖数量 = 持仓 - 冻结）；美股 T+0- priceLimit：A股主板 ±10%、创业板/科创板 ±20%、ST ±5%（按代码前缀判定：300/301 → 20%，688/689 → 20%，其余主板 10%，  名称含 ST → 5%）；涨跌停价 = 昨收 ×(1±限幅) 并按 0.01 四舍五入；触及涨停时禁止买入下单（给明确原因），反之亦然  美股/港股无限幅，但停牌（最新价为 0 或时间戳过期）禁止下单- tradingHours：各市场交易时段与时区，含 A股 9:15-9:25 集合竞价、11:30-13:00 午休；美股夏令/冬令 9:30-16:00 ET；港股 9:30-16:00 HKT + 收盘竞价- fees：佣金率（默认万 2.5，最低 5 元/笔 ⚠️需核对）、印花税（仅卖出，默认 0.05% ⚠️需核对）、  过户费（默认 0.001% ⚠️需核对）、美股默认零佣金。全部从 SettingsRepository 读取，禁止写死常量。【PaperTradingEngine】- placeOrder(symbol, side, quantity, orderType, limitPrice?, quoteAt): OrderResult  orderType = MARKET | LIMIT。成交价：市价单用传入的 quoteAt.latestPrice，  限价单只在触发时成交（本轮实现"限价单挂单 + 每次行情刷新时判定触发"的状态机，不做部分成交，整单成交或撤单）。- 下单前置校验（顺序固定，任一不过就拒绝并返回可展示原因）：  交易时段 → 停牌 → 涨跌幅限制 → 数量与整手 → 买入资金是否充足 → 卖出可卖数量是否充足- 成交后原子写入：CashLedger 流水 + Fill + Position 变更 + Order 状态。  用 Room @Transaction 保证一致；任何中途失败必须整体回滚。- Position：加权平均成本法（A股）；美股同样加权平均。卖出时 realizedPnl 按  (成交价 - 成本) × 数量 - 费用 计算，成本不变，直到清仓后重置。  清仓再买入要开新仓位段，保证历史成交可回溯。- PortfolioCalculator：给定 positions + quotes + fx，产出  市值、成本、浮动盈亏、浮动盈亏率、已实现盈亏、可用现金（**双币种分开**：CNY 钱包 / USD 钱包）。  总资产 = CNY 现金 + CNY 市值 + (USD 现金 + USD 市值) × 汇率；  汇率取不到时，只分别展示两种币种小计，并把"合计"渲染为 "—"。禁止用 1:1 冒充。- EquityCurveBuilder：每日收盘快照（按各市场时区的收盘时刻落库），  给出日收益、区间累计收益率、最大回撤、简单年化（≥30 个自然日才显示年化，否则显示"样本不足"）。【其他】- 初始虚拟本金默认 CNY 100,000 + USD 10,000，可在设置改；"重置账户"要二次确认并保留历史导出。- 分红/送转/除权不真实处理，但要留一个 CorporateActionHandler 接口，本轮只写 TODO 注释说明打算怎么做。- 全链路禁止 Double 参与金额运算；行情价格是 Double，但一进入金额计算就先转 Money。【约束】本轮只允许新增/修改 core/rules、core/engine 与对应测试文件。不得改动 ProviderResult 语义。必须同时交付测试：PaperTradingEngineTest / MarketRulesTest / PortfolioCalculatorTest / EquityCurveTest，每个至少覆盖以下用例：A股买入一手后现金不足被拒、当日买入次日才可卖、涨停买入被拒、限价单跨多次行情刷新才触发、部分卖出后成本不变、清仓再买开新段、卖出后已实现盈亏正确、汇率缺失时合计为 — 而不是错值、费用为 0 与最低佣金两种分支。测试必须真跑（./gradlew :app:testDebugUnitTest 全绿），不许只写不跑。

验收：测试全绿；EquityCurveTest 里最大回撤用例能手算验证；金额全程走 Money。

第 3 轮 · UI 与视觉（浅色、克制、iOS 金融风）

本轮实现五个界面的可用版本与主题系统。禁止改 data/ 与 core/ 的逻辑，只允许新增 ui/ 文件和把它们接到导航上。【视觉基调：白底大留白、克制配色、圆润卡片，参考 Apple Stocks / Cash App 的干净路线】- 色板（写进 ui/theme/Color.kt，全部 token 化，界面禁止字面量颜色）：  Background #FFFFFF  Surface #F7F8FA  SurfaceRaised #FFFFFF  Outline #EDEFF3（1dp hairline，不要重阴影）  TextPrimary #0B1220  TextSecondary #6B7280  TextTertiary #A3AAB8  Accent #0A84FF（仅用于主操作按钮、选中态、链接）  Up / Down：**做成三种模式并在设置里切换**——红涨绿跌（#E5484D / #16A34A）、  绿涨红跌（#16A34A / #E5484D）、**按市场自动**（A股/港股用红涨绿跌，美股用绿涨红跌）。默认=按市场自动。  这一条是专业感的关键，不许简化成全局一套色。  涨跌色只用于价格和涨跌幅，不用于卡片底色；背景色块最多 8% 透明度。- 圆角：卡片 20dp，按钮 14dp，输入框 12dp，芯片 999dp。阴影：elevation 0–1dp，主要靠 1dp 描边和留白分层。- 间距刻度：4 / 8 / 12 / 16 / 24 / 32，页边距手机 20dp、平板 32dp。- 字体层级：总资产 40sp SemiBold；价格 22sp Medium；正文 15sp；标签 12sp（字距 +0.3sp）。  **所有数字必须开 tnum 等宽数字**（TextStyle(fontFeatureSettings = "tnum")），  跳动的行情数字不能左右抖动。这一条是"高级感"的隐形门槛。- 动价闪烁：价格变化时给 400ms 的背景高亮脉冲（透明度 10%），不要用夸张动画。- 空态/错误态统一组件：EmptyState / ErrorState，错误态文案必须区分"暂无数据"与"行情获取失败（重试）"，  金额未知一律渲染 "—"，并保留上次成功时间（"更新于 16:00 · 离线数据"）。- 禁用：渐变、霓虹、发光、emoji 图标、拟物；图标一律 material-icons-extended 线性图标。【界面】1. 行情（首页）：顶部横向指数条（上证/深成/创业板 + 道指/纳指/标普，可横滑），   下面自选列表：名称+代码、最新价、涨跌幅芯片、迷你走势图（Sparkline，取最近 30 个交易日收盘）。   下拉刷新，左滑删除自选，底部「+」进搜索。2. 个股详情：价格大数字 + 涨跌芯片 + 时间戳；分段切换「分时 / 日K / 周K / 月K」；   图表区高度 ≥ 屏高 35%；下面关键指标栅格（开/高/低/昨收/量/额/换手/PE/PB/市值）；   吸底操作条「买入 / 卖出」，点击进入下单面板（BottomSheet，手机）或右侧栏（平板）。   必须标注数据来源与延迟说明：「行情来自公开接口，可能有延迟，仅供模拟练习」。3. 交易：四个页签（持仓 / 当前委托 / 历史成交 / 已实现盈亏）。持仓行展示 数量、成本、现价、市值、浮盈、   可卖数量（A股 T+1 冻结的要能解释为什么不可卖）。限价委托可撤。4. 资产：总资产大数字 + 双币种小计（CNY/USD 分列）+ 收益率；资产曲线图（支持 1周/1月/3月/全部）；   最大回撤、胜率、交易次数、平均持有天数；持仓占比环形图；近 10 笔成交流水。5. 设置：数据源与刷新频率、市场与交易规则（整手、限幅开关）、费率配置、涨跌配色、重置账户（二次确认）。【图表本轮先占位，第 4 轮做精】：把 KLineChart / Sparkline / EquityLineChart / DonutChart先写成能正确渲染给定数据的自绘 Canvas 组件，禁止引入第三方图表库。【约束】不改 core/data 的公开签名。不新增依赖（material-icons-extended 除外）。每屏必须给出 zh-CN 文案，禁止中英混排。所有列表用 LazyColumn + key。交付时列出：你实际创建的文件清单、以及每个界面里"还没做但计划做"的点（不超过 5 条）。

验收：浅色主题无硬编码颜色；自选列表数字不抖动；A股标的红涨、美股标的绿涨（默认自动模式）；断网时显示 — 与”离线数据”。

第 4 轮 · 图表打磨 + 手机/平板自适应

本轮做两件事：把图表做到可用且好看；把布局改成手机/平板双形态。禁止改交易逻辑。【图表：全部 Compose Canvas 自绘，不用第三方库】- KLineChart：蜡烛 + 可选 MA5/MA10/MA20/MA60（可开关、可配色）+ 底部成交量副图 + 十字光标  （长按拖动跟随，顶部浮层显示 OHLC/涨幅/量，浮层不能挡住蜡烛本体）。  横滑查看历史、双指缩放（改可见 K 线数，范围 30–300），到左边界时自动向前追加 320 根历史。  坐标轴只画 3–4 条 hairline 网格，价格轴右侧、时间轴底部，字号 11sp、TextTertiary 色。- Sparkline：30 点收盘折线 + 末端实心点，无坐标轴，涨用 Up 色、跌用 Down 色、线宽 1.5dp。- EquityLineChart：资产曲线，渐变填充不超过 12% 透明度；支持"对比同期指数"开关（拉指数日K归一化到 100）。- DonutChart：持仓占比，最多 6 项 + "其他"，中心显示合计，点击扇区高亮并在下方显示明细。- 性能：图表重绘只在数据变化或手势时发生；用 remember/derivedStateOf 缓存路径 Path，  禁止在 DrawScope 里做集合运算和 Money 计算（先算好再画）。60 帧不掉是硬指标。【自适应：用 Material3 WindowSizeClass，不要自己读 screenWidth 写 if】- 紧凑（<600dp，手机竖屏）：底部 NavigationBar 五项；详情与下单用 BottomSheet 全屏页。- 中等（600–840dp）：仍底部导航，但详情进入右侧占 60% 的分栏（NavigationSuiteScaffold 或 NavigationRail）。- 宽（≥840dp，平板/横屏）：**NavigationRail + 双栏主从布局**（左自选列表 / 右个股详情），  下单面板常驻右栏 360–420dp；资产页在平板上排成两列（左曲线，右持仓环形+流水）。  同一屏允许并列显示"自选列表 + 详情"，这是平板体验的核心，不能只是把手机界面放大。- 平板字号与触摸目标整体上跳（最小 48dp），页边距 32dp，卡片最大宽度 720dp 居中，不要横向无限拉伸。- 分栏状态持久化：旋转/分屏切换后当前选中标的不丢（rememberSaveable + ViewModel）。- 折叠屏/分屏：断点变化时不要重建 ViewModel，不要重新触发全量拉数据。【约束】只改 ui/ 下文件与导航骨架；不动 core/engine 与 data/repo 的行为。交付 diff + 一张断点→布局对照表（写在 README 的 Adaptive Layout 小节）。

验收：平板上自选与详情同屏；手机与平板都能完成”搜索→加自选→看K线→下单→看持仓”全流程；图表拖动缩放不卡顿。

第 5 轮 · 测试、CI、收尾打磨

本轮只做质量与交付，不加新功能。1. CI：新增 .github/workflows/android.yml —— push/PR 到 main 时执行   :app:testDebugUnitTest 与 :app:assembleDebug，测试报告与 APK 都 upload-artifact；   ubuntu-latest、JDK 17、setup-gradle 缓存。release 签名走 tools/gen-keystore.sh 本地生成，   仓库内不含任何私钥，缺签名时 release 构建明确失败而不是产出未签名包。2. 测试补齐（这是费用插件那种坑的解药，必须做）：   - GBK 解码、美股字段下标、停牌空值、K线 key 名多候选 各写解析测试（用录制好的字符串样本，不打真实网络）   - Money 精度测试：大量小额累加不出现 1 分误差   - 时区测试：Asia/Shanghai 与 America/New_York 下收盘快照落在正确的交易日   - ProviderResult.Failure → UI 渲染 "—" 的测试（compose test 或抽出纯函数断言）   - 一条端到端：给一段模拟行情序列，跑完 下单→成交→次日可卖→卖出→已实现盈亏→资产曲线点位3. 数据卫生：App 不采集任何个人信息、不加任何统计 SDK；本地数据全部私有目录；   导出账户 CSV 走 SAF（Storage Access Framework），不写公共目录。4. README：功能截图位、安装、构建、Adaptive Layout 断点表、数据来源与延迟声明、   风险与免责声明（模拟盘，不构成投资建议，行情可能延迟）。LICENSE 用 MIT（这个仓库必须有 LICENSE）。5. 版本：0.1.0 / versionCode 1，CHANGELOG.md 记录本轮改动。【约束】本轮允许修改测试、CI、README、版本号；业务代码只允许为可测性做无行为变化的重构（例如把 DrawScope 里的计算提出来成纯函数），不许改任何用户可见行为。最后输出一份"已知限制"清单，至少包含：行情延迟、无分红除权处理、港股每手股数、免费接口的稳定性风险。

附录 A · 接口实测记录（2026-11-27 20:30，从 Linux 沙机直连）

端点

结果

说明

qt.gtimg.cn/q=sh600519,sz000001,usAAPL,hk00700,sh000001

✅ 200

批量混市场可用，GBK；A股/美股/港股字段布局不同

web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=sh600519,day,,,120,qfq

✅ 200

UTF-8 JSON，A股 key 为 qfqday

web.ifzq.gtimg.cn/...?param=usAAPL.OQ,day,,,120,qfq

✅ 200

美股 key 为 day（无 qfq 前缀），需带 .OQ

web.ifzq.gtimg.cn/...?param=usNVDA.OQ,month,,,36,qfq

✅ 200

月K可用

web.ifzq.gtimg.cn/appstock/app/minute/query?code=sh600519

✅ 200

分时字符串数组，空格分隔

smartbox.gtimg.cn/s3/?v=2&q=茅台&t=all

✅ 200

返回 sh~600519~贵州茅台~gzmt~GP-A，\uXXXX 转义

qt.gtimg.cn/q=whUSDCNY

✅ 200

汇率 6.6541，GBK

proxy.finance.qq.com/cgi/cgi-bin/rank/hs/getBoardRankList?board_code=aStock&sort_type=price&direct=down

✅ 200

sort_type=percent 报参数错误，枚举值不稳定，不要依赖榜单接口

hq.sinajs.cn/list=sh600519

❌ 403

带不带 Referer 都是 Forbidden

api.money.126.net/data/feed/...（网易）

❌ 000

连接失败

push2.eastmoney.com/api/qt/stock/get

❌ 000

无响应

query1/query2.finance.yahoo.com/v8/finance/chart/AAPL

❌ 403

数据中心 IP 被拦；住宅网络可能可用，但不作为依赖

stooq.com/q/l/

❌ 404 / JS 校验

不可用

stock.xueqiu.com/v5/stock/quote.json

❌ 400

需 cookie

open.er-api.com/v6/latest/USD

✅ 200

备用汇率源，无需 Key

结论：主源唯一化到腾讯系，其余一律做成可选降级，别把架构搭在没验证过的接口上。

附录 B · 给 DSH 的三条通用纪律（每轮都可粘贴）

- 一次只改一类东西。改动前说明你打算动哪些文件；不确定就不动，写 TODO。- 任何"取不到数据"的路径，最终必须让用户看见"失败"，而不是看见 0。  这是本项目的红线，遇到任何与之冲突的写法，优先满足这条。- 输出 diff，不要重贴整文件。改完必须跑 :app:assembleDebug 和 :app:testDebugUnitTest，  把结果原样报告；跑不过就自己修到过，或明确告诉我卡在哪。