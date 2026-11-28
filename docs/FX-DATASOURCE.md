# 外汇行情数据源实测与选型（第 6 轮）

实测时间：2026-11-28（Asia/Shanghai），curl 直连 + 本机代理复核。
环境：`HttpFactory` 共用 OkHttp；Yahoo 需要**桌面浏览器 UA**，否则直接 429。

## 1. 结论：A 档（有分钟级）

- **主源**：Yahoo Finance Chart v8 `https://query1.finance.yahoo.com/v8/finance/chart/{pair}=X`
  - 分钟级：`interval=1m|5m&range=1d`（分时）
  - 日线：`interval=1d&range=2y`（日K，周/月K 本地聚合）
- **备份源（汇率折算）**：Frankfurter（ECB）→ fawazahmed0 → open.er-api，逐级降级。
- **交叉校验**：Yahoo 与 ECB 口径价差 > 0.5% 时，以 ECB（Frankfurter）为准并记 provider 命中来源。
- A 档意味着第 9 轮外汇详情页**显示分时**；B 档降级路径保留（分时接口持续失败时隐藏分时 tab）。

## 2. 实测记录（原始响应节选，均已真实请求）

| # | 源 | 请求 | 状态 | 关键字段 |
|---|----|------|------|----------|
| 1 | Yahoo chart 日线 | `USDJPY=X?interval=1d&range=1y` | 200 / 28716 B / 263 根 | `meta.currency=JPY`、`meta.regularMarketPrice=159.515`、`meta.chartPreviousClose=156.239`；`timestamp[]`、`indicators.quote[0].close[]` |
| 2 | Yahoo chart 5m | `USDJPY=X?interval=5m&range=1d` | 200 / 25095 B / 288 根 | 同上结构，最后一根 `close=null`（未收盘，跳过） |
| 3 | Yahoo chart 1m | `USDJPY=X?interval=1m&range=1d` | 200 / 120474 B / 1439 根 | 分时主数据源 |
| 4 | Yahoo chart 默认 | `EURUSD=X` | 200 / 123737 B | 无参数默认 1d/1mo |
| 5 | Yahoo chart 5m | `USDHKD=X?interval=5m&range=1d` | 200 / 25756 B | HKD 小数位 5 |
| 6 | Yahoo chart 日线 | `USDCNY=X?interval=1d&range=5d` | 200 / 6 根 | 人民币对 5 位小数 |
| 7 | Yahoo v7 quote（批量） | `v7/finance/quote?symbols=USDJPY=X,EURUSD=X` | **401** | `Unauthorized`：批量接口不再开放 → 只能单标的顺序请求 |
| 8 | Frankfurter latest | `https://api.frankfurter.dev/v1/latest?base=USD` | 200 / 435 B | `{"amount":1.0,"base":"USD","date":"2026-11-27","rates":{"AUD":1.4996,"CNY":6.6544,...}}` |
| 9 | Frankfurter 区间 | `v1/2026-01-01..2026-06-30?base=USD&symbols=JPY,EUR` | 200 / 5355 B | `rates` 按日期键的对象，逐日 ECB 参考价 |
| 10 | Frankfurter 一年 | `v1/2025-11-27..2026-11-27?base=USD&symbols=JPY,CNY,...` | 200 / 27788 B | 用于 52 周高低 |
| 11 | fawazahmed0 | `https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/usd.min.json` | 200 / 6154 B | `{"date":"2026-11-27","usd":{"cny":6.65,"jpy":159.2,...}}` 全量币种表 |
| 12 | fawazahmed0 按日 | `.../@fawazahmed0/currency-api@2026-11-20/v1/currencies/usd.min.json` | 200 / 6141 B | 历史按日期取 |
| 13 | open.er-api | `https://open.er-api.com/v6/latest/USD` | 200 / 2960 B | `result=success`，`rates.CNY` |
| 14 | freeforexapi | `freeforexapi.com/api/live?pairs=USDJPY,EURUSD` | **000** | 连接失败（DNS/TSL 均不可达） |
| 15 | stooq 快照 | `stooq.com/q/l/?s=usdjpy&f=sd2t2ohlcv&h&e=csv` | **404** | 页面不存在 |
| 16 | stooq 日线 | `stooq.com/q/d/l/?s=usdjpy&i=d` | 200 但是 JS 校验页 | 返回 HTML 而非 CSV，无法解析 |
| 17 | exchangerate.host | `api.exchangerate.host/live?access_key=...` | 需 key | 放弃（不引入账号依赖） |

### 2.1 关键坑（已实测，写进实现约束）

1. **UA 必须是桌面浏览器**：移动 UA 连续 3 次全 429（响应体仅 19 字节 `Too Many Requests`）；桌面 Chrome UA + 3s 间隔全部 200。→ `HttpFactory` 的 UA 从移动端 UA 改成桌面 Chrome UA（股票侧腾讯接口不受影响）。
2. **不支持批量**：`v7/finance/quote?symbols=` 401，7 个货币对只能**顺序请求**，沿用现有 3 秒节流 + 5s/15s/60s 退避。
3. **最后一根 bar 可能未收盘**：`close=null`，解析时跳过该点，不渲染 0。
4. **口径差异**：USDJPY Yahoo 159.515 vs ECB 159.54（0.016%）；USDCNY Yahoo 6.6541 vs ECB 6.6544（0.005%）——同一时点差异在 0.5% 阈值内，可以 Yahoo 为主、ECB 做交叉校验。

## 3. 7 个货币对规格（固定表，不做动态搜索）

| pair | 显示名 | 报价小数位 | 1 pip | 默认点差(pips) | Yahoo 符号 |
|------|--------|-----------|-------|----------------|-----------|
| EURUSD | 欧元/美元 | 5 | 0.0001 | 1.2 | EURUSD=X |
| GBPUSD | 英镑/美元 | 5 | 0.0001 | 1.5 | GBPUSD=X |
| AUDUSD | 澳元/美元 | 5 | 0.0001 | 1.5 | AUDUSD=X |
| USDJPY | 美元/日元 | 3 | 0.01 | 1.2 | USDJPY=X |
| USDCHF | 美元/瑞郎 | 5 | 0.0001 | 1.5 | USDCHF=X |
| USDHKD | 美元/港币 | 5 | 0.0001 | 2.0 | USDHKD=X |
| USDCNY | 美元/人民币 | 5 | 0.0001 | 2.0 | USDCNY=X |

- 各 pair 的 Yahoo 符号全部实测 200（上表第 1–6 条 + 补充请求）。
- 未做交叉盘（如 EURJPY）与加密货币：按 G-6 红线，固定 7 对。

## 4. 报价口径定义

- Yahoo `regularMarketPrice` 视为**中间价 mid**。
- `ask = mid + spread/2`，`bid = mid − spread/2`，spread 来自 `FxInstrument.spreadPips × pipSize`（设置页可调，默认用上表）。
- 报价币种取 `meta.currency`：如 `USDJPY=X` 的 currency=JPY，则报价币种 JPY，折算回账户币种（CNY）需 JPY/CNY 汇率。
- 时间戳：`meta.regularMarketTime`（epoch 秒）→ 毫秒；缺失则用 `timestamp[]` 最后一根。

## 5. 汇率折算来源（报价币种 → 账户币种 CNY）

1. Frankfurter（ECB 工作日约 16:00 CET 更新）：`base=USD&symbols=CNY,JPY,EUR,GBP,CHF,AUD,HKD`，交叉折算 `x/CNY = (CNY per USD) / (x per USD)`。
2. 失败降级 fawazahmed0（全量表，`usd.cny / usd.x`）。
3. 再失败降级 open.er-api。
4. 全失败：读 Room 缓存（`fx_quotes`）返回 `Stale`，无缓存返回 `Failure`；UI 按 G-3 渲染 `—`。
5. 缓存 TTL：报价 30s（A 档盘中），折算汇率 60s；写入均带 `fetchedAt`。

## 6. 轮询与时段

- 时段：周日 17:00 → 周五 17:00（America/New_York），期间连续 24h。
- 轮询：盘中 30s；休市停止轮询，仅手动刷新。
- 判定休市用 `FxRules.sessionAt`，与股票侧 `MarketRules` 同接口；外汇规则只放 `core/rules/FxRules.kt`。

## 7. 已放弃/不采用

- 批量报价 v7（401）、stooq（404/JS 校验）、freeforexapi（不可达）、exchangerate.host（需 key）。
- 不引入任何需要注册账号的行情源；不引入新三方依赖（G-1）。

## 8. 后续轮次落点

- 第 8 轮：`FxQuoteProvider` 按本文件实现 Yahoo 分时/日线 + 三个折算源，Room 新增 `fx_quotes`/`fx_klines` 并写 Migration。
- 第 9 轮：外汇页与详情页直接消费上述字段（bid/ask/mid、52 周高低、点差）。
