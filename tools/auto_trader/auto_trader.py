#!/usr/bin/env python3
"""自动模拟交易 CLI：按价格线（买入线 / 止损线 / 止盈线）执行纸面交易。

一次运行流程：读取配置 -> 恢复 state.json -> 抓取行情与汇率 -> 逐标的判断价格线
-> 模拟成交 -> 追加 trades.csv / equity.csv -> 写 state.json 与 report.md。
所有金额均为 decimal.Decimal，落文件时保留两位小数。
"""

from __future__ import annotations

import argparse
import copy
import csv
import datetime as dt
import json
import sys
import time
from dataclasses import dataclass
from decimal import Decimal, InvalidOperation
from pathlib import Path
from typing import Any

import market_data as md
from paper_engine import (
    ASHARE,
    FX,
    US,
    FeeSchedule,
    PaperEngine,
    PriceLines,
    format_price,
    format_quantity,
    money,
)

STATE_FILE = "state.json"
TRADES_FILE = "trades.csv"
EQUITY_FILE = "equity.csv"
REPORT_FILE = "report.md"
TRADE_HEADER = ["时间", "市场", "代码", "方向", "数量", "成交价", "费用", "触发原因"]
EQUITY_HEADER = ["时间", "总资产CNY"]
MARKET_NAMES = {ASHARE: "A股", US: "美股", FX: "外汇"}


@dataclass(frozen=True)
class Instrument:
    """一个配置标的：代码、市场、价格线、下单数量（股票为股，外汇为手）。"""

    code: str
    market: str
    lines: PriceLines
    quantity: Decimal


def _decimal(value: Any, default: Decimal | None, label: str) -> Decimal | None:
    """配置数值转 Decimal；拒绝 float，避免 0.1 这类二进制误差。"""
    if value is None:
        return default
    if isinstance(value, bool):
        raise ValueError(f"{label}不能是布尔值")
    if isinstance(value, float):
        raise ValueError(f"{label}请写成字符串（如 \"10.5\"），不要用浮点数")
    if isinstance(value, Decimal):
        parsed = value
    elif isinstance(value, int):
        parsed = Decimal(value)
    elif isinstance(value, str):
        try:
            parsed = Decimal(value.strip())
        except (InvalidOperation, ValueError) as exc:
            raise ValueError(f"{label}不是合法数字：{value}") from exc
    else:
        raise ValueError(f"{label}必须是数字或字符串")
    if not parsed.is_finite():
        raise ValueError(f"{label}必须是有限数字")
    return parsed


def _non_negative(value: Any, default: Decimal, label: str) -> Decimal:
    parsed = _decimal(value, default, label)
    if parsed is None or parsed < 0:
        raise ValueError(f"{label}不能为负数")
    return parsed


def _int(value: Any, default: int, label: str, minimum: int = 0) -> int:
    """配置整数项；拒绝浮点数。"""
    if value is None:
        return default
    if isinstance(value, bool):
        raise ValueError(f"{label}必须是整数")
    if isinstance(value, float):
        raise ValueError(f"{label}请写成整数，不要用浮点数")
    try:
        parsed = int(value)
    except (TypeError, ValueError) as exc:
        raise ValueError(f"{label}必须是整数") from exc
    if isinstance(value, Decimal) and value != value.to_integral_value():
        raise ValueError(f"{label}必须是整数")
    if parsed < minimum:
        raise ValueError(f"{label}不能小于 {minimum}")
    return parsed


def _price_line(value: Any, label: str) -> Decimal | None:
    if value is None:
        return None
    return _decimal(value, None, label)


def load_config(config_path: Path) -> tuple[FeeSchedule, Decimal, list[Instrument]]:
    """读取 JSON 配置，返回（费用参数、初始资金、标的列表）。"""
    try:
        text = config_path.read_text(encoding="utf-8")
    except OSError as exc:
        raise ValueError(f"读取配置文件失败：{exc}") from exc
    try:
        data = json.loads(text, parse_float=Decimal)
    except json.JSONDecodeError as exc:
        raise ValueError(f"配置文件不是合法 JSON：{exc}") from exc
    if not isinstance(data, dict):
        raise ValueError("配置文件顶层必须是对象")

    base = FeeSchedule()
    fees = FeeSchedule(
        ashare_commission_rate=_non_negative(
            data.get("ashareCommissionRate"), base.ashare_commission_rate, "A股佣金费率"
        ),
        ashare_min_commission=_non_negative(
            data.get("ashareMinCommission"), base.ashare_min_commission, "A股最低佣金"
        ),
        stamp_duty_rate=_non_negative(data.get("stampDutyRate"), base.stamp_duty_rate, "印花税率"),
        transfer_fee_rate=_non_negative(
            data.get("transferFeeRate"), base.transfer_fee_rate, "过户费率"
        ),
        us_commission_rate=_non_negative(
            data.get("usCommissionRate"), base.us_commission_rate, "美股佣金费率"
        ),
        us_min_commission=_non_negative(
            data.get("usMinCommission"), base.us_min_commission, "美股最低佣金"
        ),
        fx_commission_per_lot=_non_negative(
            data.get("fxCommissionPerLot"), base.fx_commission_per_lot, "外汇每手佣金"
        ),
        fx_contract_size=_int(data.get("fxContractSize"), base.fx_contract_size, "外汇合约大小", 1),
        fx_leverage=_int(data.get("fxLeverage"), base.fx_leverage, "外汇杠杆", 1),
        fx_spread_pips=_non_negative(
            data.get("fxSpreadPips"), base.fx_spread_pips, "外汇点差（pips）"
        ),
    )
    initial_cash = _decimal(data.get("initialCash"), Decimal("100000"), "initialCash")
    if initial_cash is None or initial_cash <= 0:
        raise ValueError("initialCash 必须大于 0")
    fx_lots_default = _decimal(data.get("fxLots"), Decimal("1"), "fxLots")
    if fx_lots_default is None or fx_lots_default <= 0:
        raise ValueError("fxLots 必须大于 0")

    raw_list = data.get("instruments")
    if not isinstance(raw_list, list) or not raw_list:
        raise ValueError("配置至少需要一个 instruments 条目")
    instruments: list[Instrument] = []
    seen: set[str] = set()
    for index, item in enumerate(raw_list, start=1):
        if not isinstance(item, dict):
            raise ValueError(f"第 {index} 个标的必须是对象")
        raw_code = item.get("code")
        if not isinstance(raw_code, str) or not raw_code.strip():
            raise ValueError(f"第 {index} 个标的缺少 code")
        try:
            market, code = md.normalize_code(raw_code)
        except ValueError as exc:
            raise ValueError(f"第 {index} 个标的代码非法：{exc}") from exc
        if code in seen:
            raise ValueError(f"标的代码重复：{code}")
        seen.add(code)
        lines = PriceLines(
            buy_line=_price_line(item.get("buyLine"), f"{code} 的 buyLine"),
            stop_loss=_price_line(item.get("stopLoss"), f"{code} 的 stopLoss"),
            take_profit=_price_line(item.get("takeProfit"), f"{code} 的 takeProfit"),
        )
        if market == FX:
            quantity = _decimal(item.get("lots"), fx_lots_default, f"{code} 的 lots")
            if quantity is None or quantity <= 0:
                raise ValueError(f"{code} 的 lots 必须大于 0")
        else:
            quantity = _decimal(item.get("shares"), Decimal("100" if market == ASHARE else "1"), f"{code} 的 shares")
            if quantity is None or quantity != quantity.to_integral_value() or quantity < 1:
                raise ValueError(f"{code} 的 shares 必须是正整数")
            if market == ASHARE and int(quantity) % 100 != 0:
                raise ValueError(f"{code} 的 shares 必须是 100 的整数倍")
        instruments.append(Instrument(code=code, market=market, lines=lines, quantity=quantity))
    return fees, money(initial_cash), instruments


def load_engine(state_path: Path, fees: FeeSchedule, initial_cash: Decimal) -> PaperEngine:
    """有 state.json 就恢复账户，否则按 initialCash 新建。"""
    if not state_path.exists():
        return PaperEngine(initial_cash=initial_cash, fees=fees)
    try:
        data = json.loads(state_path.read_text(encoding="utf-8"), parse_float=Decimal)
    except (OSError, json.JSONDecodeError) as exc:
        raise ValueError(f"读取 state.json 失败：{exc}") from exc
    if not isinstance(data, dict):
        raise ValueError("state.json 顶层必须是对象")
    try:
        return PaperEngine.from_state(data, fees=fees)
    except (KeyError, ValueError) as exc:
        raise ValueError(f"state.json 内容损坏：{exc}") from exc


def fetch_environment(instruments: list[Instrument]) -> tuple[dict[str, Any], dict[str, Decimal], list[str]]:
    """抓行情与汇率；单个标的失败只记录，不影响其他标的。"""
    quotes: dict[str, Any] = {}
    errors: list[str] = []
    try:
        quotes, fetch_errors = md.fetch_quotes([item.code for item in instruments])
        errors.extend(fetch_errors)
    except Exception as exc:  # 抓取整体失败：记录后继续（无行情则跳过全部标的）
        errors.append(f"行情抓取失败：{exc}")
    rates: dict[str, Decimal] = {}
    if any(item.market != ASHARE for item in instruments):
        try:
            rates = md.fetch_cny_rates()
        except Exception as exc:
            errors.append(f"汇率抓取失败：{exc}")
    return quotes, rates, errors


def _find_quote(quotes: dict[str, Any], code: str) -> Any:
    """按配置代码找行情，兼容大小写差异；找不到返回 None。"""
    quote = quotes.get(code)
    if quote is not None:
        return quote
    target = code.upper()
    for key, candidate in quotes.items():
        if key.upper() == target or candidate.code.upper() == target:
            return candidate
    return None


def _position_key(engine: PaperEngine, code: str) -> str | None:
    """持仓字典的键，兼容历史 state 的大小写差异。"""
    if code in engine.positions:
        return code
    target = code.upper()
    for key in engine.positions:
        if key.upper() == target:
            return key
    return None


def _rate_for(instrument: Instrument, quote: Any, rates: dict[str, Decimal]) -> Decimal | None:
    """标的价格折算成 CNY 的汇率：A股为 1，美股用 USD，外汇用报价币种。"""
    if instrument.market == ASHARE:
        return Decimal("1")
    if instrument.market == US:
        return rates.get("USD")
    currency = ""
    if quote is not None and quote.currency:
        currency = quote.currency
    if not currency:
        try:
            currency = md.quote_currency_of_pair(instrument.code)
        except ValueError:
            return None
    return rates.get(currency)


def _prices_map(quotes: dict[str, Any]) -> dict[str, Decimal]:
    """构造持仓估值用的价格表，同时以代码键和行情代码键登记。"""
    prices: dict[str, Decimal] = {}
    for key, quote in quotes.items():
        prices[key] = quote.price
        prices[quote.code] = quote.price
    return prices


def execute_signals(
    engine: PaperEngine,
    instruments: list[Instrument],
    quotes: dict[str, Any],
    rates: dict[str, Decimal],
    now: dt.datetime,
    dry_run: bool = False,
) -> tuple[list[str], list[str]]:
    """逐标的判断价格线并下单；返回（成交描述列表、说明/异常列表）。"""
    actions: list[str] = []
    notes: list[str] = []
    for instrument in instruments:
        quote = _find_quote(quotes, instrument.code)
        if quote is None:
            notes.append(f"{instrument.code}：未取得行情，本次跳过")
            continue
        position_key = _position_key(engine, instrument.code)
        reason = instrument.lines.signal(quote.price, position_key is not None)
        if reason is None:
            continue
        price_text = format_price(quote.price, instrument.market)
        if dry_run:
            print(f"[试运行] 将执行：{instrument.code} 触发 {reason}，最新价 {price_text}")
        rate = _rate_for(instrument, quote, rates)
        if position_key is not None:
            result = engine.sell(position_key, quote.price, now, reason=reason, quote_to_cny=rate)
            side_text = "卖出"
        else:
            result = engine.buy(
                instrument.code,
                instrument.market,
                quote.price,
                instrument.quantity,
                now,
                reason=reason,
                quote_to_cny=rate,
            )
            side_text = "买入"
        if not result.accepted:
            notes.append(f"{instrument.code} 触发 {reason} 但未成交：{result.message}")
            continue
        actions.append(
            f"{instrument.code} {MARKET_NAMES.get(instrument.market, instrument.market)} 触发 {reason}，"
            f"{side_text} {format_quantity(instrument.quantity)} @ {price_text}"
        )
    return actions, notes


def append_rows(path: Path, header: list[str], rows: list[list[str]]) -> None:
    """追加 CSV；文件不存在时先写表头。"""
    has_content = path.exists() and path.stat().st_size > 0
    with path.open("a", encoding="utf-8", newline="") as handle:
        writer = csv.writer(handle)
        if not has_content:
            writer.writerow(header)
        for row in rows:
            writer.writerow(row)


def save_state(state_path: Path, engine: PaperEngine, now: dt.datetime, loop_seconds: float | None) -> None:
    """写 state.json，并记录本次时间与下次运行时间。"""
    state: dict[str, Any] = engine.to_state()
    state["updatedAt"] = _format_time(now)
    state["loopSeconds"] = loop_seconds
    state["nextRunAt"] = (
        _format_time(now + dt.timedelta(seconds=loop_seconds)) if loop_seconds else None
    )
    state_path.write_text(json.dumps(state, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def _format_time(now: dt.datetime) -> str:
    return now.strftime("%Y-%m-%d %H:%M:%S")


def _format_percent(value: Decimal | None) -> str:
    return f"{value:.2f}%" if value is not None else "—"


def build_report(
    now: dt.datetime,
    engine: PaperEngine,
    instruments: list[Instrument],
    quotes: dict[str, Any],
    rates: dict[str, Decimal],
    actions: list[str],
    notes: list[str],
    mode: str,
    total: Decimal,
) -> str:
    """生成本次运行摘要（Markdown 文本）。"""
    lines: list[str] = [
        "# 自动模拟交易报告",
        "",
        f"- 生成时间：{_format_time(now)}",
        f"- 运行模式：{mode}",
        "- 数据源：腾讯实时行情（A股/美股）、Yahoo Finance（外汇）、Frankfurter / er-api（汇率）",
        "",
        "## 账户概览",
        "",
        f"- 初始资金：{format(money(engine.initial_cash), 'f')} CNY",
        f"- 当前现金：{format(money(engine.cash), 'f')} CNY",
        f"- 总资产：{format(money(total), 'f')} CNY",
        f"- 已实现盈亏：{format(money(engine.realized_pnl), 'f')} CNY",
    ]
    if engine.initial_cash > 0:
        return_rate = (total - engine.initial_cash) / engine.initial_cash * Decimal("100")
        lines.append(f"- 总收益率：{format(money(return_rate), 'f')}%")
    lines.extend(["", "## 行情与信号", "", "| 代码 | 名称 | 市场 | 最新价 | 涨跌幅 | 状态 |", "| --- | --- | --- | --- | --- | --- |"])
    for instrument in instruments:
        quote = _find_quote(quotes, instrument.code)
        market_name = MARKET_NAMES.get(instrument.market, instrument.market)
        if quote is None:
            lines.append(f"| {instrument.code} | — | {market_name} | — | — | 无行情 |")
            continue
        status = "持仓" if _position_key(engine, instrument.code) else "空仓"
        lines.append(
            f"| {instrument.code} | {quote.name or '—'} | {market_name} | "
            f"{format_price(quote.price, instrument.market)} | {_format_percent(quote.change_percent)} | {status} |"
        )
    lines.extend(["", "## 本次动作", ""])
    lines.extend([f"- {action}" for action in actions] or ["- 无（价格线未触发）"])
    lines.extend(["", "## 当前持仓", ""])
    if engine.positions:
        lines.extend(["| 代码 | 市场 | 数量 | 开仓价 | 保证金CNY | 开仓日期 |", "| --- | --- | --- | --- | --- | --- |"])
        for position in engine.positions.values():
            margin_text = format(money(position.margin), "f") if position.market == FX else "—"
            lines.append(
                f"| {position.code} | {MARKET_NAMES.get(position.market, position.market)} | "
                f"{format_quantity(position.quantity)} | {format_price(position.open_price, position.market)} | "
                f"{margin_text} | {position.opened_on} |"
            )
    else:
        lines.append("- 当前空仓")
    lines.extend(["", "## 说明与异常", ""])
    lines.extend([f"- {note}" for note in notes] or ["- 无"])
    lines.extend(
        [
            "",
            "## 免责声明",
            "",
            "本工具仅用于本地学习与模拟交易，不构成任何投资建议；行情可能延迟或错误，"
            "模拟成交忽略滑点、流动性与真实撮合规则，请勿据此进行真实交易。",
            "",
        ]
    )
    return "\n".join(lines)


def run_cycle(args: argparse.Namespace) -> None:
    """跑一轮：取数、判断、成交、落盘。"""
    config_path = Path(args.config)
    fees, initial_cash, instruments = load_config(config_path)
    engine = load_engine(Path(STATE_FILE), fees, initial_cash)
    now = dt.datetime.now().replace(microsecond=0)
    quotes, rates, errors = fetch_environment(instruments)
    total = engine.equity(_prices_map(quotes), rates)

    if args.report_only:
        report = build_report(now, engine, instruments, quotes, rates, [], errors, "仅输出报告", total)
        Path(REPORT_FILE).write_text(report + "\n", encoding="utf-8")
        print(f"已根据 state.json 与最新行情生成 {REPORT_FILE}")
        return

    if args.dry_run:
        preview = copy.deepcopy(engine)
        actions, notes = execute_signals(preview, instruments, quotes, rates, now, dry_run=True)
        preview_total = preview.equity(_prices_map(quotes), rates)
        print(build_report(now, preview, instruments, quotes, rates, actions, errors + notes, "试运行（不写盘）", preview_total))
        print("[试运行] 未写入 state.json / trades.csv / equity.csv / report.md")
        return

    actions, notes = execute_signals(engine, instruments, quotes, rates, now)
    total = engine.equity(_prices_map(quotes), rates)
    append_rows(Path(TRADES_FILE), TRADE_HEADER, [trade.to_csv_row() for trade in engine.trades])
    append_rows(Path(EQUITY_FILE), EQUITY_HEADER, [[_format_time(now), format(money(total), "f")]])
    save_state(Path(STATE_FILE), engine, now, args.loop)
    mode = f"循环模式（间隔 {args.loop:g} 秒）" if args.loop else "单次运行"
    report = build_report(now, engine, instruments, quotes, rates, actions, errors + notes, mode, total)
    Path(REPORT_FILE).write_text(report + "\n", encoding="utf-8")
    _print_summary(now, engine, actions, total, notes)


def _print_summary(
    now: dt.datetime, engine: PaperEngine, actions: list[str], total: Decimal, notes: list[str]
) -> None:
    print(f"[{_format_time(now)}] 现金 {format(money(engine.cash), 'f')} CNY，总资产 {format(money(total), 'f')} CNY")
    if actions:
        for action in actions:
            print(f"  成交：{action}")
    else:
        print("  本次没有触发任何价格线")
    for note in notes:
        print(f"  提示：{note}")
    print(f"  明细见 {REPORT_FILE}")


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="按价格线执行的自动模拟交易脚本（纯纸面交易）")
    parser.add_argument("--config", default="config.json", help="配置文件路径，默认 config.json")
    parser.add_argument("--loop", type=float, default=None, help="循环运行间隔（秒）；默认只运行一次")
    parser.add_argument("--dry-run", action="store_true", help="只打印将执行的动作，不写 state/trades")
    parser.add_argument("--report-only", action="store_true", help="只根据 state 与最新行情生成 report.md")
    args = parser.parse_args(argv)
    if args.loop is not None and args.loop <= 0:
        parser.error("--loop 必须大于 0")
    if args.loop is not None and args.report_only:
        parser.error("--loop 不能与 --report-only 同时使用")
    if args.dry_run and args.report_only:
        parser.error("--dry-run 不能与 --report-only 同时使用")
    return args


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    try:
        while True:
            try:
                run_cycle(args)
            except (ValueError, OSError) as exc:
                print(f"错误：{exc}", file=sys.stderr)
                return 1
            except Exception as exc:  # 单轮异常不应整体崩溃；非循环模式直接退出
                print(f"本轮运行异常：{exc}", file=sys.stderr)
                if args.loop is None:
                    return 1
            if args.loop is None:
                return 0
            time.sleep(args.loop)
    except KeyboardInterrupt:
        print("\n已停止循环")
        return 0


if __name__ == "__main__":
    raise SystemExit(main())
