"""行情抓取与解析（仅 Python 标准库）。

红线：
- 金额一律 Decimal；JSON 解析用 parse_float=Decimal，禁止 float 参与金额计算。
- 缺字段 / 非法价返回 None（上层跳过该标的并记录原因），绝不 0 填充。
- 腾讯实时行情 GBK 解码；Yahoo 外汇必须带桌面 Chrome UA，pair 后加 "=X"。
"""

from __future__ import annotations

import datetime as dt
import gzip
import json
import re
import urllib.error
import urllib.request
from dataclasses import dataclass
from decimal import Decimal, InvalidOperation, ROUND_HALF_UP
from typing import Any, Iterable

ASHARE = "ASHARE"
US = "US"
FX = "FX"

TENCENT_URL = "https://qt.gtimg.cn/q="
YAHOO_URL = (
    "https://query1.finance.yahoo.com/v8/finance/chart/"
    "{pair}=X?interval=1m&range=1d"
)
FRANKFURTER_URL = (
    "https://api.frankfurter.dev/v1/latest"
    "?base=USD&symbols=CNY,JPY,AUD,GBP,EUR,CHF,HKD"
)
ER_API_URL = "https://open.er-api.com/v6/latest/USD"
DESKTOP_UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)
TIMEOUT_SECONDS = 10
CENT = Decimal("0.01")
MICRO = Decimal("0.000001")

_ASSIGNMENT = re.compile(r'v_([A-Za-z0-9_.]+)="([^"]*)"')
_ASHARE_CODE = re.compile(r"^(sh|sz|bj)\d{6}$")
_US_CODE = re.compile(r"^us[a-z0-9.\-]+$", re.IGNORECASE)
_TIME_14 = re.compile(r"^\d{14}$")
_TIME_US = re.compile(r"^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$")

# 主流货币，用于把 "USDJPY" 与 "usAAPL" 区分开。
_FX_CURRENCIES = frozenset(
    {"USD", "EUR", "JPY", "GBP", "AUD", "CHF", "CAD", "NZD", "CNY", "HKD", "SGD"}
)


class MarketDataError(Exception):
    """网络、解码或上游返回失败；调用方应跳过并记录原因。"""


@dataclass(frozen=True)
class Quote:
    """统一的行情快照。price / prev_close 永远是 Decimal 或 None。"""

    code: str
    market: str
    name: str
    price: Decimal
    prev_close: Decimal | None
    open: Decimal | None
    timestamp: str | None
    currency: str

    @property
    def change_percent(self) -> Decimal | None:
        """涨跌幅（%），缺昨收时返回 None，绝不按 0 处理。"""
        if self.prev_close is None or self.prev_close <= 0:
            return None
        change = (self.price - self.prev_close) / self.prev_close * Decimal("100")
        return change.quantize(CENT, rounding=ROUND_HALF_UP)


# --------------------------------------------------------------------- 基础工具


def decode_gbk(body: bytes) -> str:
    """腾讯实时行情是 GBK 编码（含中文名称），用 replace 兜底避免整批失败。"""
    return body.decode("gbk", errors="replace")


def _as_decimal(value: Any) -> Decimal | None:
    """把上游字段转成 Decimal；布尔/浮点/非法字符串一律 None。"""
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, Decimal):
        parsed = value
    elif isinstance(value, int):
        parsed = Decimal(value)
    elif isinstance(value, str):
        try:
            parsed = Decimal(value.strip())
        except (InvalidOperation, ValueError):
            return None
    else:
        # float 不允许进入金额体系；上游 JSON 已用 parse_float=Decimal。
        return None
    return parsed if parsed.is_finite() else None


def _positive(value: Any) -> Decimal | None:
    """正数才有意义（价格、昨收、开盘），0 / 负数 / None 都返回 None。"""
    parsed = _as_decimal(value)
    if parsed is None or parsed <= 0:
        return None
    return parsed


def _field(fields: list[str], index: int) -> str:
    """按下标取字段并 trim；越界返回空串。"""
    if index < 0 or index >= len(fields):
        return ""
    return fields[index].strip()


def _timestamp_14(raw: str) -> str | None:
    """A股时间戳 20261128150000 -> 2026-11-28 15:00:00。"""
    value = raw.strip()
    if _TIME_14.match(value):
        return (
            f"{value[0:4]}-{value[4:6]}-{value[6:8]} "
            f"{value[8:10]}:{value[10:12]}:{value[12:14]}"
        )
    return value or None


def _loads(text: str) -> Any:
    """JSON 解码：数字保留为 Decimal，解析失败返回 None 而不是抛异常。"""
    try:
        return json.loads(text, parse_float=Decimal, parse_int=Decimal)
    except (json.JSONDecodeError, TypeError, ValueError):
        return None


def _rates_from(root: Any) -> dict[str, Decimal]:
    """从 {"rates": {...}} 提取正数汇率，键统一大写。"""
    if not isinstance(root, dict):
        return {}
    rates = root.get("rates")
    if not isinstance(rates, dict):
        return {}
    result: dict[str, Decimal] = {}
    for key, value in rates.items():
        if not isinstance(key, str):
            continue
        parsed = _positive(value)
        if parsed is not None:
            result[key.strip().upper()] = parsed
    return result


# --------------------------------------------------------------------- 代码规则


def is_fx_code(code: str) -> bool:
    """6 位且两段都是主流货币才是外汇，避免把 usAAPL 当 USDXXX。"""
    value = code.strip().upper()
    return (
        len(value) == 6
        and value.isalpha()
        and value[:3] in _FX_CURRENCIES
        and value[3:] in _FX_CURRENCIES
    )


def normalize_code(raw: str) -> tuple[str, str]:
    """统一代码风格：sh600519 / usAAPL / USDJPY；返回 (市场, 规范代码)。"""
    code = raw.strip()
    if not code:
        raise ValueError("代码为空")
    low = code.lower()
    if _ASHARE_CODE.match(low):
        return ASHARE, low
    if is_fx_code(code):
        return FX, code.upper()
    if _US_CODE.match(code):
        return US, "us" + code[2:].upper()
    raise ValueError(
        f"无法识别的代码：{raw}（A股用 sh600519 / sz000001，美股用 usAAPL，外汇用 USDJPY）"
    )


def split_pair(pair: str) -> tuple[str, str]:
    """USDJPY -> ("USD", "JPY")。"""
    code = pair.strip().upper()
    if not is_fx_code(code):
        raise ValueError(f"外汇代码应为 6 位主流货币对：{pair}")
    return code[:3], code[3:]


def quote_currency_of_pair(pair: str) -> str:
    """货币对的报价币种（USDJPY 的 JPY）。"""
    return split_pair(pair)[1]


# ------------------------------------------------------------------- 腾讯实时行情


def parse_tencent_quote_line(key: str, payload: str) -> Quote | None:
    """解析单条 `v_xxx="..."`：A股与美股字段布局不同，分别处理。

    A股（实测）：下标 1 名称、3 最新、4 昨收、5 今开、30 时间戳。
    美股（实测）：1 名称、2 代码、3 最新、4 昨收、5 今开；时间戳形如
    "2026-11-25 16:00:02"，从下标 20 起向后扫描，避免写死绝对下标。
    """
    fields = payload.split("~")
    low = key.strip().lower()

    if _ASHARE_CODE.match(low):
        price = _positive(_field(fields, 3))
        if price is None:
            # 停牌 / 字段缺失：返回 None，绝不 0 填充。
            return None
        return Quote(
            code=low,
            market=ASHARE,
            name=_field(fields, 1) or low,
            price=price,
            prev_close=_positive(_field(fields, 4)),
            open=_positive(_field(fields, 5)),
            timestamp=_timestamp_14(_field(fields, 30)),
            currency="CNY",
        )

    if low.startswith("us") and len(low) > 2:
        price = _positive(_field(fields, 3))
        if price is None:
            return None
        timestamp = None
        for index in range(20, len(fields)):
            candidate = fields[index].strip()
            if _TIME_US.match(candidate):
                timestamp = candidate
                break
        return Quote(
            code="us" + key.strip()[2:].upper(),
            market=US,
            name=_field(fields, 1) or key.strip(),
            price=price,
            prev_close=_positive(_field(fields, 4)),
            open=_positive(_field(fields, 5)),
            timestamp=timestamp,
            currency="USD",
        )

    return None


def parse_tencent_quotes(text: str) -> dict[str, Quote]:
    """解析整批响应；无法定价的标的直接不出现在结果里。"""
    quotes: dict[str, Quote] = {}
    for match in _ASSIGNMENT.finditer(text):
        quote = parse_tencent_quote_line(match.group(1), match.group(2))
        if quote is not None:
            quotes[quote.code] = quote
    return quotes


# --------------------------------------------------------------------- Yahoo 外汇


def parse_yahoo_chart(text: str, pair: str) -> Quote | None:
    """解析 chart v8：chart.error 非空即失败；meta 字段缺失返回 None。"""
    root = _loads(text)
    if not isinstance(root, dict):
        return None
    chart = root.get("chart")
    if not isinstance(chart, dict) or chart.get("error") is not None:
        return None
    results = chart.get("result")
    if not isinstance(results, list) or not results:
        return None
    first = results[0]
    if not isinstance(first, dict):
        return None
    meta = first.get("meta")
    if not isinstance(meta, dict):
        return None
    price = _positive(meta.get("regularMarketPrice"))
    if price is None:
        return None

    base, quote = split_pair(pair)
    raw_currency = meta.get("currency")
    currency = (
        raw_currency.strip().upper()
        if isinstance(raw_currency, str) and raw_currency.strip()
        else quote
    )
    return Quote(
        code=pair.strip().upper(),
        market=FX,
        name=f"{base}/{quote}",
        price=price,
        prev_close=_positive(meta.get("chartPreviousClose")),
        open=None,
        timestamp=_epoch_text(meta.get("regularMarketTime")),
        currency=currency,
    )


def _epoch_text(value: Any) -> str | None:
    """epoch 秒 -> UTC 时间字符串；非法值返回 None。"""
    seconds = _as_decimal(value)
    if seconds is None:
        return None
    try:
        moment = dt.datetime.fromtimestamp(int(seconds), tz=dt.timezone.utc)
    except (OverflowError, OSError, ValueError):
        return None
    return moment.strftime("%Y-%m-%d %H:%M:%S UTC")


# --------------------------------------------------------------------- 汇率解析


def parse_frankfurter(text: str) -> dict[str, Decimal]:
    """Frankfurter latest：{"rates":{"CNY":7.08,...}}，返回 1 USD 兑多少目标币。"""
    return _rates_from(_loads(text))


def parse_er_api(text: str) -> dict[str, Decimal]:
    """open.er-api 兜底：result 必须是 success，否则视为失败。

    返回「1 外币兑多少 CNY」的已成表（USD / CNY 都在表内），
    与 parse_frankfurter 的「1 USD 兑多少外币」不同，由 _as_cny_rates 统一。
    """
    root = _loads(text)
    if not isinstance(root, dict):
        return {}
    result = root.get("result")
    if not isinstance(result, str) or result.strip().lower() != "success":
        return {}
    return build_cny_rates(_rates_from(root))


def build_cny_rates(per_usd: dict[str, Decimal]) -> dict[str, Decimal]:
    """把「1 USD 兑多少外币」换算成「1 外币兑多少 CNY」；缺 CNY 返回空表。"""
    cny_per_usd = per_usd.get("CNY")
    if cny_per_usd is None or cny_per_usd <= 0:
        return {}
    rates: dict[str, Decimal] = {"CNY": Decimal("1"), "USD": cny_per_usd}
    for code, per_unit in per_usd.items():
        if code in rates or per_unit <= 0:
            continue
        rates[code] = (cny_per_usd / per_unit).quantize(MICRO, rounding=ROUND_HALF_UP)
    return rates


# ----------------------------------------------------------------------- 网络抓取


def http_get(
    url: str,
    headers: dict[str, str] | None = None,
    timeout: float = TIMEOUT_SECONDS,
) -> bytes:
    """GET 原始字节；任何网络失败统一转成 MarketDataError。"""
    merged = {"User-Agent": DESKTOP_UA, "Accept": "*/*"}
    if headers:
        merged.update(headers)
    request = urllib.request.Request(url, headers=merged)
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            body = response.read()
            encoding = response.headers.get("Content-Encoding", "")
    except (urllib.error.URLError, urllib.error.HTTPError, TimeoutError, OSError) as exc:
        raise MarketDataError(f"请求失败：{url}（{exc}）") from exc
    if "gzip" in encoding.lower():
        try:
            body = gzip.decompress(body)
        except OSError:
            pass
    return body


def fetch_tencent_text(codes: Iterable[str]) -> str:
    """批量实时行情原始文本（GBK 解码后）。"""
    code_list = [code for code in codes if code]
    if not code_list:
        return ""
    return decode_gbk(http_get(TENCENT_URL + ",".join(code_list)))


def fetch_yahoo_quote(pair: str) -> Quote | None:
    """抓取并解析单个外汇货币对；必须带桌面 Chrome UA。"""
    url = YAHOO_URL.format(pair=pair.strip().upper())
    return parse_yahoo_chart(http_get(url).decode("utf-8", errors="replace"), pair)


def _as_cny_rates(raw: dict[str, Decimal]) -> dict[str, Decimal]:
    """上游解析结果统一成「1 外币兑多少 CNY」；已是该口径的直接返回。"""
    if "USD" in raw and "CNY" in raw:
        return raw
    return build_cny_rates(raw)


def fetch_cny_rates() -> dict[str, Decimal]:
    """汇率：Frankfurter 主源，open.er-api 兜底；都失败抛 MarketDataError。"""
    errors: list[str] = []
    attempts = (
        ("Frankfurter", FRANKFURTER_URL, parse_frankfurter),
        ("er-api", ER_API_URL, parse_er_api),
    )
    for label, url, parser in attempts:
        try:
            text = http_get(url).decode("utf-8", errors="replace")
        except MarketDataError as exc:
            errors.append(f"{label}：{exc}")
            continue
        rates = _as_cny_rates(parser(text))
        if rates:
            return rates
        errors.append(f"{label}：响应中没有可用的 CNY 汇率")
    raise MarketDataError("汇率全部获取失败（" + "；".join(errors) + "）")


def fetch_quotes(codes: Iterable[str]) -> tuple[dict[str, Quote], list[str]]:
    """按市场批量取行情；返回 (行情表, 失败原因列表)，单个失败不影响其他标的。"""
    quotes: dict[str, Quote] = {}
    errors: list[str] = []
    items: list[tuple[str, str]] = []
    for raw in codes:
        try:
            items.append(normalize_code(raw))
        except ValueError as exc:
            errors.append(str(exc))

    tencent_codes = [code for market, code in items if market in (ASHARE, US)]
    if tencent_codes:
        try:
            quotes.update(parse_tencent_quotes(fetch_tencent_text(tencent_codes)))
        except MarketDataError as exc:
            errors.append(f"腾讯行情：{exc}")

    for market, code in items:
        if market != FX:
            continue
        try:
            quote = fetch_yahoo_quote(code)
        except MarketDataError as exc:
            errors.append(f"{code}：{exc}")
            continue
        if quote is None:
            errors.append(f"{code}：Yahoo 行情字段缺失或无效")
        else:
            quotes[code] = quote

    for market, code in items:
        if market in (ASHARE, US) and code not in quotes:
            errors.append(f"{code}：腾讯行情缺失或字段无效")
    return quotes, errors
