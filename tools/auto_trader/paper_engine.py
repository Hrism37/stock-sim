"""纸面交易引擎：费用 / 持仓 / 现金 / 价格线 / T+1 / 外汇保证金。

约定：
- 账户现金与所有费用、总资产统一为 CNY；A股价格 CNY，美股价格 USD，
  外汇报价为货币对的报价币种（USDJPY 为 JPY），折算用调用方传入的汇率。
- 金额一律 Decimal，落库/落 CSV 时统一保留两位小数（HALF_UP）。
- 价格线只做「多头」：空仓看 buyLine，持仓看 stopLoss / takeProfit，
  同时触发时风控优先（stopLoss > takeProfit）。
"""

from __future__ import annotations

import datetime as dt
from dataclasses import dataclass
from decimal import Decimal, InvalidOperation, ROUND_HALF_UP
from typing import Any

ASHARE = "ASHARE"
US = "US"
FX = "FX"

ZERO = Decimal("0")
CENT = Decimal("0.01")

# 外汇：1 标准手 = 100000 基础货币；JPY 报价的 1 pip = 0.01，其余 0.0001。
FX_PIP_JPY = Decimal("0.01")
FX_PIP_DEFAULT = Decimal("0.0001")


def _dec(value: Any) -> Decimal:
    """严格转 Decimal：拒绝 float / bool，避免二进制误差混入金额。"""
    if isinstance(value, Decimal):
        parsed = value
    elif isinstance(value, bool):
        raise ValueError("金额不能是布尔值")
    elif isinstance(value, int):
        parsed = Decimal(value)
    elif isinstance(value, str):
        try:
            parsed = Decimal(value.strip())
        except (InvalidOperation, ValueError) as exc:
            raise ValueError(f"不是合法数字：{value}") from exc
    else:
        raise ValueError(f"金额必须用 Decimal/str/int，禁止 {type(value).__name__}")
    if not parsed.is_finite():
        raise ValueError(f"金额必须是有限数字：{value}")
    return parsed


def money(value: Decimal) -> Decimal:
    """统一保留两位小数（分）。"""
    return value.quantize(CENT, rounding=ROUND_HALF_UP)


def format_price(price: Decimal, market: str) -> str:
    """价格展示：外汇保留原始精度，股票保留两位小数。"""
    if market == FX:
        return format(price.normalize(), "f")
    return format(money(price), "f")


def format_quantity(quantity: Decimal) -> str:
    """数量展示：去掉无意义的尾随 0。"""
    return format(quantity.normalize(), "f")


def _clamp_rate(value: Any) -> Decimal | None:
    """汇率必须为正数；非法/缺失返回 None（调用方跳过该标的）。"""
    if value is None:
        return None
    try:
        parsed = _dec(value)
    except (TypeError, ValueError):
        return None
    return parsed if parsed > 0 else None


def pair_base_quote(pair: str) -> tuple[str, str]:
    """USDJPY -> ("USD", "JPY")。"""
    code = pair.strip().upper()
    if len(code) != 6 or not code.isascii() or not code.isalpha():
        raise ValueError(f"外汇代码应为 6 位字母：{pair}")
    return code[:3], code[3:]


@dataclass(frozen=True)
class FeeBreakdown:
    """一笔成交的费用拆分（均为 CNY）。"""

    commission: Decimal = ZERO
    stamp_duty: Decimal = ZERO
    transfer_fee: Decimal = ZERO

    @property
    def total(self) -> Decimal:
        return money(self.commission + self.stamp_duty + self.transfer_fee)


@dataclass(frozen=True)
class FeeSchedule:
    """费用与外汇参数；默认值按需求：A股万2.5最低5元、印花税卖出0.05%、过户费0.001%。"""

    ashare_commission_rate: Decimal = Decimal("0.00025")
    ashare_min_commission: Decimal = Decimal("5")
    stamp_duty_rate: Decimal = Decimal("0.0005")
    transfer_fee_rate: Decimal = Decimal("0.00001")
    us_commission_rate: Decimal = Decimal("0")
    us_min_commission: Decimal = Decimal("0")
    fx_commission_per_lot: Decimal = Decimal("0")
    fx_contract_size: int = 100000
    fx_leverage: int = 30
    fx_spread_pips: Decimal = Decimal("1.5")

    def ashare_fees(self, side: str, amount_cny: Decimal) -> FeeBreakdown:
        """A股：佣金 max(成交额×费率, 最低佣金)、印花税仅卖出、过户费双边。"""
        if amount_cny <= 0:
            return FeeBreakdown()
        commission = money(max(amount_cny * self.ashare_commission_rate, self.ashare_min_commission))
        stamp_duty = money(amount_cny * self.stamp_duty_rate) if side == "SELL" else ZERO
        transfer_fee = money(amount_cny * self.transfer_fee_rate)
        return FeeBreakdown(commission, stamp_duty, transfer_fee)

    def us_fees(self, side: str, amount_cny: Decimal) -> FeeBreakdown:
        """美股：默认零佣金，费率可配置。"""
        if amount_cny <= 0:
            return FeeBreakdown()
        commission = money(max(amount_cny * self.us_commission_rate, self.us_min_commission))
        return FeeBreakdown(commission=commission)

    def fx_pip_size(self, quote_currency: str) -> Decimal:
        """JPY 报价 1 pip = 0.01，其余 0.0001。"""
        return FX_PIP_JPY if quote_currency.strip().upper() == "JPY" else FX_PIP_DEFAULT

    def fx_spread_quote(self, quote_currency: str, lots: Decimal) -> Decimal:
        """点差成本，单位是报价币种：pip 大小 × 点差 pips × 合约大小 × 手数。"""
        value = (
            self.fx_pip_size(quote_currency)
            * self.fx_spread_pips
            * Decimal(self.fx_contract_size)
            * lots
        )
        return money(value)

    def fx_commission(self, lots: Decimal) -> Decimal:
        """每标准手固定佣金（CNY）。"""
        return money(self.fx_commission_per_lot * lots)


@dataclass
class Position:
    """一个持仓；股票 quantity 为股数，外汇为手数。"""

    code: str
    market: str
    quantity: Decimal
    open_price: Decimal
    opened_on: str
    margin: Decimal = ZERO
    fees_paid: Decimal = ZERO
    open_rate: Decimal = ZERO
    reason: str = ""

    def to_dict(self) -> dict[str, str]:
        return {
            "code": self.code,
            "market": self.market,
            "quantity": str(self.quantity),
            "openPrice": str(self.open_price),
            "openedOn": self.opened_on,
            "margin": str(self.margin),
            "feesPaid": str(self.fees_paid),
            "openRate": str(self.open_rate),
            "reason": self.reason,
        }

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "Position":
        return cls(
            code=str(data["code"]),
            market=str(data["market"]),
            quantity=_dec(data["quantity"]),
            open_price=_dec(data["openPrice"]),
            opened_on=str(data["openedOn"]),
            margin=_dec(data.get("margin", "0")),
            fees_paid=_dec(data.get("feesPaid", "0")),
            open_rate=_dec(data.get("openRate", "0")),
            reason=str(data.get("reason", "")),
        )


@dataclass(frozen=True)
class Trade:
    """一笔成交，对应 trades.csv 的一行。"""

    time: str
    market: str
    code: str
    side: str
    quantity: Decimal
    price: Decimal
    fee: Decimal
    reason: str

    def to_csv_row(self) -> list[str]:
        return [
            self.time,
            self.market,
            self.code,
            self.side,
            format_quantity(self.quantity),
            format_price(self.price, self.market),
            format(money(self.fee), "f"),
            self.reason,
        ]


@dataclass
class TradeResult:
    """下单结果；accepted=False 时 message 是中文拒绝原因。"""

    accepted: bool
    message: str = ""
    trade: Trade | None = None


@dataclass(frozen=True)
class PriceLines:
    """三条价格线；buyLine 仅空仓有效，stopLoss/takeProfit 仅持仓有效。"""

    buy_line: Decimal | None = None
    stop_loss: Decimal | None = None
    take_profit: Decimal | None = None

    def __post_init__(self) -> None:
        if self.buy_line is None and self.stop_loss is None and self.take_profit is None:
            raise ValueError("buyLine / stopLoss / takeProfit 至少要配置一条")
        for name in ("buy_line", "stop_loss", "take_profit"):
            value = getattr(self, name)
            if value is None:
                continue
            try:
                parsed = _dec(value)
            except (TypeError, ValueError) as exc:
                raise ValueError(f"{name} 不是合法价格：{exc}") from exc
            if parsed <= 0:
                raise ValueError(f"{name} 必须大于 0")
            object.__setattr__(self, name, parsed)

    def signal(self, price: Decimal | None, has_position: bool) -> str | None:
        """返回 buyLine / stopLoss / takeProfit / None；止损优先于止盈。"""
        if price is None or price <= 0:
            return None
        if has_position:
            if self.stop_loss is not None and price <= self.stop_loss:
                return "stopLoss"
            if self.take_profit is not None and price >= self.take_profit:
                return "takeProfit"
            return None
        if self.buy_line is not None and price <= self.buy_line:
            return "buyLine"
        return None


class PaperEngine:
    """账户状态机；所有异常都以 TradeResult(False, 原因) 返回，不抛给调用方。"""

    def __init__(
        self,
        initial_cash: Decimal = Decimal("100000"),
        fees: FeeSchedule | None = None,
    ) -> None:
        self.initial_cash = money(_dec(initial_cash))
        self.cash = self.initial_cash
        self.fees = fees or FeeSchedule()
        self.positions: dict[str, Position] = {}
        self.realized_pnl = ZERO
        self.trades: list[Trade] = []

    # ------------------------------------------------------------------ 买入

    def buy(
        self,
        code: str,
        market: str,
        price: Decimal,
        quantity: Decimal,
        now: dt.datetime,
        reason: str = "manual",
        quote_to_cny: Decimal | None = None,
    ) -> TradeResult:
        """市价买入；已有持仓时拒绝加仓（一笔配置只对应一个持仓）。"""
        try:
            parsed_price = _dec(price)
            parsed_quantity = _dec(quantity)
        except ValueError as exc:
            return TradeResult(False, str(exc))
        if parsed_price <= 0 or parsed_quantity <= 0:
            return TradeResult(False, "价格或数量必须大于 0")
        if code in self.positions:
            return TradeResult(False, "已有持仓，不做加仓")
        if market == ASHARE:
            if parsed_quantity != parsed_quantity.to_integral_value() or int(parsed_quantity) % 100 != 0:
                return TradeResult(False, "A股买入数量必须为 100 股的整数倍")
            return self._buy_stock(code, market, parsed_price, parsed_quantity, now, reason, quote_to_cny)
        if market == US:
            if parsed_quantity != parsed_quantity.to_integral_value() or parsed_quantity < 1:
                return TradeResult(False, "美股买入数量必须为 >=1 的整数股")
            return self._buy_stock(code, market, parsed_price, parsed_quantity, now, reason, quote_to_cny)
        if market == FX:
            if parsed_quantity <= 0:
                return TradeResult(False, "外汇手数必须大于 0")
            return self._buy_fx(code, parsed_price, parsed_quantity, now, reason, quote_to_cny)
        return TradeResult(False, f"不支持的市场：{market}")

    def _buy_stock(
        self,
        code: str,
        market: str,
        price: Decimal,
        quantity: Decimal,
        now: dt.datetime,
        reason: str,
        quote_to_cny: Decimal | None,
    ) -> TradeResult:
        rate = Decimal("1") if market == ASHARE else _clamp_rate(quote_to_cny)
        if rate is None:
            return TradeResult(False, "缺少 USD→CNY 汇率，无法折算")
        amount = money(price * quantity * rate)
        breakdown = (
            self.fees.ashare_fees("BUY", amount)
            if market == ASHARE
            else self.fees.us_fees("BUY", amount)
        )
        cost = money(amount + breakdown.total)
        if cost > self.cash:
            return TradeResult(
                False,
                f"现金不足：需要 {format(money(cost), 'f')} CNY，可用 {format(self.cash, 'f')} CNY",
            )
        self.cash = money(self.cash - cost)
        self.positions[code] = Position(
            code=code,
            market=market,
            quantity=quantity,
            open_price=price,
            opened_on=now.date().isoformat(),
            fees_paid=breakdown.total,
            open_rate=rate,
            reason=reason,
        )
        trade = Trade(
            time=_format_time(now),
            market=market,
            code=code,
            side="BUY",
            quantity=quantity,
            price=price,
            fee=breakdown.total,
            reason=reason,
        )
        return TradeResult(True, "买入成交", trade)

    def _buy_fx(
        self,
        code: str,
        price: Decimal,
        lots: Decimal,
        now: dt.datetime,
        reason: str,
        quote_to_cny: Decimal | None,
    ) -> TradeResult:
        rate = _clamp_rate(quote_to_cny)
        if rate is None:
            return TradeResult(False, "缺少报价币种→CNY 汇率，无法计算保证金")
        try:
            _, quote = pair_base_quote(code)
        except ValueError as exc:
            return TradeResult(False, str(exc))
        if self.fees.fx_leverage <= 0:
            return TradeResult(False, "杠杆配置必须大于 0")
        notional_quote = price * Decimal(self.fees.fx_contract_size) * lots
        margin = money(notional_quote * rate / Decimal(self.fees.fx_leverage))
        spread = money(self.fees.fx_spread_quote(quote, lots) * rate)
        commission = self.fees.fx_commission(lots)
        fee = money(spread + commission)
        needed = money(margin + fee)
        if needed > self.cash:
            return TradeResult(
                False,
                f"保证金不足：需要 {format(needed, 'f')} CNY，可用 {format(self.cash, 'f')} CNY",
            )
        self.cash = money(self.cash - needed)
        self.positions[code] = Position(
            code=code,
            market=FX,
            quantity=lots,
            open_price=price,
            opened_on=now.date().isoformat(),
            margin=margin,
            fees_paid=fee,
            open_rate=rate,
            reason=reason,
        )
        trade = Trade(
            time=_format_time(now),
            market=FX,
            code=code,
            side="BUY",
            quantity=lots,
            price=price,
            fee=fee,
            reason=reason,
        )
        return TradeResult(True, "买入开仓成交", trade)

    # ------------------------------------------------------------------ 卖出

    def sell(
        self,
        code: str,
        price: Decimal,
        now: dt.datetime,
        reason: str = "manual",
        quote_to_cny: Decimal | None = None,
    ) -> TradeResult:
        """市价全平；A股 T+1 当日买入不可卖。"""
        position = self.positions.get(code)
        if position is None:
            return TradeResult(False, "无持仓可卖")
        try:
            parsed_price = _dec(price)
        except ValueError as exc:
            return TradeResult(False, str(exc))
        if parsed_price <= 0:
            return TradeResult(False, "价格必须大于 0")
        if position.market == ASHARE and now.date().isoformat() <= position.opened_on:
            return TradeResult(False, "A股T+1：当日买入的股票次日才能卖出")
        if position.market in (ASHARE, US):
            result = self._sell_stock(position, parsed_price, now, reason, quote_to_cny)
        elif position.market == FX:
            result = self._sell_fx(position, parsed_price, now, reason, quote_to_cny)
        else:
            return TradeResult(False, f"不支持的市场：{position.market}")
        if result.accepted:
            self.positions.pop(code, None)
            if result.trade is not None:
                self.trades.append(result.trade)
        return result

    def _sell_stock(
        self,
        position: Position,
        price: Decimal,
        now: dt.datetime,
        reason: str,
        quote_to_cny: Decimal | None,
    ) -> TradeResult:
        rate = (
            Decimal("1")
            if position.market == ASHARE
            else (_clamp_rate(quote_to_cny) or position.open_rate)
        )
        if rate is None or rate <= 0:
            return TradeResult(False, "缺少 USD→CNY 汇率，无法折算")
        amount = money(price * position.quantity * rate)
        breakdown = (
            self.fees.ashare_fees("SELL", amount)
            if position.market == ASHARE
            else self.fees.us_fees("SELL", amount)
        )
        proceeds = money(amount - breakdown.total)
        cost = money(position.open_price * position.quantity * position.open_rate + position.fees_paid)
        self.cash = money(self.cash + proceeds)
        self.realized_pnl = money(self.realized_pnl + proceeds - cost)
        trade = Trade(
            time=_format_time(now),
            market=position.market,
            code=position.code,
            side="SELL",
            quantity=position.quantity,
            price=price,
            fee=breakdown.total,
            reason=reason,
        )
        return TradeResult(True, "卖出成交", trade)

    def _sell_fx(
        self,
        position: Position,
        price: Decimal,
        now: dt.datetime,
        reason: str,
        quote_to_cny: Decimal | None,
    ) -> TradeResult:
        rate = _clamp_rate(quote_to_cny) or position.open_rate
        if rate is None:
            return TradeResult(False, "缺少报价币种→CNY 汇率，无法结算")
        try:
            _, quote = pair_base_quote(position.code)
        except ValueError as exc:
            return TradeResult(False, str(exc))
        pnl_quote = (price - position.open_price) * Decimal(self.fees.fx_contract_size) * position.quantity
        pnl_cny = money(pnl_quote * rate)
        spread = money(self.fees.fx_spread_quote(quote, position.quantity) * rate)
        commission = self.fees.fx_commission(position.quantity)
        fee = money(spread + commission)
        self.cash = money(self.cash + position.margin + pnl_cny - fee)
        self.realized_pnl = money(self.realized_pnl + pnl_cny - position.fees_paid - fee)
        trade = Trade(
            time=_format_time(now),
            market=FX,
            code=position.code,
            side="SELL",
            quantity=position.quantity,
            price=price,
            fee=fee,
            reason=reason,
        )
        return TradeResult(True, "卖出平仓成交", trade)

    # ------------------------------------------------------------------ 估值

    def equity(
        self,
        prices: dict[str, Decimal] | None = None,
        cny_rates: dict[str, Decimal] | None = None,
    ) -> Decimal:
        """总资产（CNY）：现金 + 股票市值 + 外汇保证金与浮动盈亏。

        缺价格时按开仓价估值，缺汇率时外汇只计保证金，均在报告里标注，绝不 1:1 折算。
        """
        price_map = prices or {}
        rate_map = cny_rates or {}
        total = self.cash
        for code, position in self.positions.items():
            price = _positive_price(price_map.get(code)) or position.open_price
            if position.market == ASHARE:
                total += price * position.quantity
            elif position.market == US:
                rate = _clamp_rate(rate_map.get("USD")) or position.open_rate
                if rate is None:
                    continue
                total += price * position.quantity * rate
            elif position.market == FX:
                try:
                    _, quote = pair_base_quote(code)
                except ValueError:
                    total += position.margin
                    continue
                rate = _clamp_rate(rate_map.get(quote)) or position.open_rate
                if rate is None:
                    total += position.margin
                    continue
                pnl = (
                    (price - position.open_price)
                    * Decimal(self.fees.fx_contract_size)
                    * position.quantity
                    * rate
                )
                total += position.margin + pnl
        return money(total)

    # ------------------------------------------------------------------ 持久化

    def to_state(self) -> dict[str, Any]:
        return {
            "version": 1,
            "initialCash": str(self.initial_cash),
            "cash": str(self.cash),
            "realizedPnl": str(self.realized_pnl),
            "positions": {code: position.to_dict() for code, position in self.positions.items()},
        }

    @classmethod
    def from_state(cls, data: dict[str, Any], fees: FeeSchedule | None = None) -> "PaperEngine":
        engine = cls(
            initial_cash=_dec(data.get("initialCash", "100000")),
            fees=fees,
        )
        engine.cash = money(_dec(data.get("cash", engine.initial_cash)))
        engine.realized_pnl = money(_dec(data.get("realizedPnl", "0")))
        positions = data.get("positions") or {}
        if not isinstance(positions, dict):
            raise ValueError("state.json 的 positions 必须是对象")
        for code, raw in positions.items():
            if not isinstance(raw, dict):
                raise ValueError(f"state.json 持仓 {code} 格式错误")
            engine.positions[str(code)] = Position.from_dict(raw)
        return engine


def _format_time(now: dt.datetime) -> str:
    return now.strftime("%Y-%m-%d %H:%M:%S")


def _positive_price(value: Any) -> Decimal | None:
    if value is None:
        return None
    try:
        parsed = _dec(value)
    except (TypeError, ValueError):
        return None
    return parsed if parsed > 0 else None
