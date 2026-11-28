# 自动模拟交易（auto_trader）

一个独立的 Python 纸面交易脚本：按配置里的**价格线**判断买卖，用最新行情模拟成交，
记录持仓、现金与净值。**不包含任何技术指标策略**，只做价格比较。

> 仅用于本地学习与模拟，不构成投资建议，也不会连接券商或下真实订单。

## 环境要求

- Python 3.10+（使用了 `X | None` 类型写法）
- 只用标准库：`urllib.request`、`json`、`csv`、`argparse`、`dataclasses`、`decimal`
- 需要联网访问行情与汇率接口

## 文件结构

```
tools/auto_trader/
├─ auto_trader.py        # CLI 入口
├─ market_data.py        # 行情抓取与解析（腾讯 / Yahoo / 汇率）
├─ paper_engine.py       # 纸面交易引擎（费用 / 持仓 / 现金 / 规则）
├─ config.example.json   # 示例配置
├─ README.md
└─ tests/
   ├─ test_paper_engine.py
   └─ test_market_data.py
```

## 快速开始

```bash
cd tools/auto_trader
cp config.example.json config.json   # 按需修改价格线
python3 auto_trader.py --config config.json
```

运行后在**当前工作目录**生成 `state.json`、`trades.csv`、`equity.csv`、`report.md`。
所以想固定输出位置，就在固定目录下执行脚本，例如：

```bash
cd /path/to/my-sim && python3 /path/to/tools/auto_trader/auto_trader.py --config config.json
```

## 命令行参数

| 参数 | 说明 |
| --- | --- |
| `--config PATH` | 配置文件路径，默认 `config.json` |
| `--loop SECONDS` | 循环运行，每轮重新抓行情；默认只跑一次 |
| `--dry-run` | 只打印将执行的动作和报告，不写 state/trades/equity/report |
| `--report-only` | 不交易，只根据 state.json 与最新行情生成 `report.md` |

`--loop` 不能与 `--report-only` 同时使用；`--dry-run` 不能与 `--report-only` 同时使用。
循环模式会重新读取配置，修改 `config.json` 后无需重启（下一轮生效）。

## 配置说明

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `initialCash` | `"100000"` | 初始资金（CNY），仅在新建 state.json 时生效 |
| `fxLeverage` | `30` | 外汇杠杆 |
| `fxSpreadPips` | `"1.5"` | 外汇点差（pips） |
| `fxCommissionPerLot` | `"0"` | 外汇每标准手佣金（CNY） |
| `fxLots` | `"1"` | 外汇默认手数，可被单标的 `lots` 覆盖 |
| `fxContractSize` | `100000` | 1 手对应的基础货币数量 |
| `ashareCommissionRate` | `"0.00025"` | A股佣金费率（万 2.5） |
| `ashareMinCommission` | `"5"` | A股单笔最低佣金（元） |
| `stampDutyRate` | `"0.0005"` | A股卖出印花税率 |
| `transferFeeRate` | `"0.00001"` | A股过户费率 |
| `usCommissionRate` / `usMinCommission` | `"0"` | 美股佣金费率 / 最低佣金（默认零佣金） |
| `instruments[].code` | — | 标的代码，见下 |
| `instruments[].buyLine` | 可选 | 买入线：空仓且最新价 ≤ 此价时买入 |
| `instruments[].stopLoss` | 可选 | 止损线：持仓且最新价 ≤ 此价时卖出 |
| `instruments[].takeProfit` | 可选 | 止盈线：持仓且最新价 ≥ 此价时卖出 |
| `instruments[].shares` | A股 100 / 美股 1 | 每次买入股数 |
| `instruments[].lots` | `fxLots` 或 1 | 每次买入外汇手数 |

金额类字段请写成**字符串**（如 `"1450.00"`），脚本内部全部用 `decimal.Decimal` 计算，
拒绝浮点数以免出现 `0.1 + 0.2` 这类误差。三条价格线至少配置一条。

## 标的代码格式

| 市场 | 格式 | 示例 | 数据源 |
| --- | --- | --- | --- |
| `ASHARE`（A股） | `sh`/`sz` + 6 位数字 | `sh600519`、`sz000001` | 腾讯 `qt.gtimg.cn`（GBK） |
| `US`（美股） | `us` + 代码 | `usAAPL`、`usTSLA` | 腾讯 `qt.gtimg.cn` |
| `FX`（外汇） | 6 位货币对 | `USDJPY`、`EURUSD` | Yahoo chart v8 |

## 交易规则

- **价格线语义（只做多）**
  - 空仓：最新价 ≤ `buyLine` → 市价买入；未配置 `buyLine` 则空仓不动。
  - 持仓：最新价 ≤ `stopLoss` → 市价卖出；最新价 ≥ `takeProfit` → 市价卖出。
  - 同一轮里止损与止盈同时满足时，`stopLoss` 优先（风控优先）。
  - `buyLine` 只在空仓时有效，`stopLoss`/`takeProfit` 只在持仓时有效。
  - 每个标的每轮只判断一次、最多成交一笔；已有持仓时不会再买入（不加仓）。
- **A股**：T+1，当日买入次日才能卖；买入数量为 100 股整数倍；买入佣金
  `max(成交额×0.00025, 5)` + 过户费 `成交额×0.00001`；卖出另加印花税
  `成交额×0.0005`。
- **美股**：1 股起买，默认零佣金；成交额按 USD→CNY 汇率折算。
- **外汇**：只做纸面多空，1 手 = 100000 基础货币；保证金 =
  名义价值（报价币种）× 报价币种→CNY 汇率 ÷ 杠杆；点差成本 =
  1 pip 大小（JPY 为 0.01，其余 0.0001）× pips × 合约大小 × 手数；
  浮动盈亏按开仓价差 × 合约大小 × 手数折算 CNY。当前只支持做多方向。
- **费用与估值**：所有费用和总资产统一折算为 CNY；已实现盈亏在平仓时结算；
  缺价格时按开仓价估值，缺汇率时外汇只计保证金，并在报告里注明。

## 输出文件

| 文件 | 内容 |
| --- | --- |
| `state.json` | 现金、已实现盈亏、持仓、本次更新时间、下次运行时间 |
| `trades.csv` | 时间/市场/代码/方向/数量/成交价/费用/触发原因（`buyLine`/`stopLoss`/`takeProfit`/`manual`），追加写 |
| `equity.csv` | 时间/总资产（CNY），每轮追加一行 |
| `report.md` | 本次运行摘要：账户概览、各标的行情与持仓状态、触发动作、异常说明、免责声明 |

`state.json` 里的持仓记录开仓日期用于 A股 T+1 判断；删除它等于重置账户。

## 测试

```bash
cd tools/auto_trader
python3 -m unittest discover -s tests -v
```

测试全部使用录制的行情字符串，不访问真实网络。

## 数据源

- 实时行情（A股/美股）：`https://qt.gtimg.cn/q=sh600519,usAAPL`，GBK 解码，`~` 分隔
- 外汇：`https://query1.finance.yahoo.com/v8/finance/chart/USDJPY=X?interval=1m&range=1d`
  （桌面 Chrome UA；`chart.error` 非空视为失败）
- 汇率（USD 基准，折算 CNY）：`https://api.frankfurter.dev/v1/latest?base=USD&symbols=CNY,JPY,AUD,GBP,EUR,CHF,HKD`，
  失败回退 `https://open.er-api.com/v6/latest/USD`

单个标的取数失败只会在 `report.md` 记录原因并跳过该标的，不会中断整轮运行；
汇率失败时，A股以外标的会被跳过（不按 1:1 折算）。

## 已知限制

- 模拟成交按最新价立即全额成交，忽略滑点、盘口深度、停牌、涨跌停与真实撮合规则。
- 非交易时段也按接口返回的最新价判断，可能触发实际无法成交的价格线。
- 外汇只支持做多；同一标的不加仓、不部分平仓。
- A股 T+1 按日期字符串比较，节假日与调休不额外处理。
- 金额保留两位小数，外汇报价可能因此有细微的舍入差异。

## 免责声明

本工具仅用于学习与本地模拟，不构成任何投资建议。行情接口可能延迟、限流或返回错误，
模拟结果不能代表真实交易表现；据此进行真实交易的风险由使用者自行承担。
