"""market_data 解析单元测试：全部使用录制字符串，不访问网络。"""

import json
import sys
import unittest
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import market_data as md


def _tencent_text(*items: tuple[str, str]) -> str:
    return "\n".join(f'v_{key}="{payload}";' for key, payload in items)


def _ashare_payload(last: str = "1500.00", prev: str = "1490.00") -> str:
    fields = ["0"] * 46
    fields[0] = "1"
    fields[1] = "贵州茅台"
    fields[2] = "600519"
    fields[3] = last
    fields[4] = prev
    fields[5] = "1495.00"
    fields[6] = "1000"
    fields[30] = "20261128150000"
    fields[31] = "10.00"
    fields[32] = "0.67"
    return "~".join(fields)


def _us_payload() -> str:
    fields = ["0"] * 40
    fields[1] = "苹果"
    fields[2] = "AAPL"
    fields[3] = "230.50"
    fields[4] = "228.00"
    fields[5] = "229.00"
    fields[6] = "12345"
    fields[30] = "2026-11-28 16:00:02"
    fields[31] = "2.50"
    fields[32] = "1.10"
    return "~".join(fields)


class TencentParseTests(unittest.TestCase):
    """腾讯行情：A股 GBK 中文、美股字段布局、缺失字段返回 None。"""

    def test_ashare_quote(self):
        text = _tencent_text(("sh600519", _ashare_payload()))
        quotes = md.parse_tencent_quotes(md.decode_gbk(text.encode("gbk")))
        quote = quotes["sh600519"]
        self.assertEqual(quote.market, md.ASHARE)
        self.assertEqual(quote.name, "贵州茅台")
        self.assertEqual(quote.price, Decimal("1500.00"))
        self.assertEqual(quote.prev_close, Decimal("1490.00"))
        self.assertEqual(quote.open, Decimal("1495.00"))
        self.assertEqual(quote.timestamp, "2026-11-28 15:00:00")
        self.assertEqual(quote.currency, "CNY")
        self.assertIsNotNone(quote.change_percent)

    def test_missing_last_price_returns_none(self):
        payload = _ashare_payload(last="")
        self.assertIsNone(md.parse_tencent_quote_line("sh600519", payload))
        raw = _tencent_text(("sh600519", payload)).encode("gbk")
        self.assertNotIn("sh600519", md.parse_tencent_quotes(md.decode_gbk(raw)))

    def test_missing_prev_close_is_none(self):
        quote = md.parse_tencent_quote_line("sh600519", _ashare_payload(prev=""))
        self.assertIsNotNone(quote)
        self.assertIsNone(quote.prev_close)

    def test_us_quote(self):
        text = _tencent_text(("usAAPL", _us_payload()))
        quotes = md.parse_tencent_quotes(md.decode_gbk(text.encode("gbk")))
        self.assertEqual(len(quotes), 1)
        quote = next(iter(quotes.values()))
        self.assertEqual(quote.market, md.US)
        self.assertEqual(quote.code.lower(), "usaapl")
        self.assertEqual(quote.name, "苹果")
        self.assertEqual(quote.price, Decimal("230.50"))
        self.assertEqual(quote.prev_close, Decimal("228.00"))
        self.assertEqual(quote.timestamp, "2026-11-28 16:00:02")
        self.assertEqual(quote.currency, "USD")


class YahooParseTests(unittest.TestCase):
    """Yahoo chart v8：正常、error 非空、缺价格。"""

    def _chart(self, meta: dict, error: dict | None = None) -> str:
        return json.dumps({"chart": {"result": [{"meta": meta}], "error": error}})

    def test_parse_fx_quote(self):
        text = self._chart(
            {
                "regularMarketPrice": 150.25,
                "chartPreviousClose": 149.10,
                "regularMarketTime": 1764312000,
                "currency": "JPY",
            }
        )
        quote = md.parse_yahoo_chart(text, "USDJPY")
        self.assertIsNotNone(quote)
        self.assertEqual(quote.market, md.FX)
        self.assertEqual(quote.code, "USDJPY")
        self.assertEqual(quote.price, Decimal("150.25"))
        self.assertEqual(quote.prev_close, Decimal("149.10"))
        self.assertEqual(quote.currency, "JPY")

    def test_error_returns_none(self):
        text = json.dumps(
            {"chart": {"result": None, "error": {"code": "Not Found", "description": "No data found"}}}
        )
        self.assertIsNone(md.parse_yahoo_chart(text, "USDJPY"))

    def test_missing_price_returns_none(self):
        self.assertIsNone(md.parse_yahoo_chart(self._chart({"currency": "JPY"}), "USDJPY"))


class FxRateParseTests(unittest.TestCase):
    """Frankfurter / er-api 汇率解析（USD 为基准）。"""

    FRANKFURTER = json.dumps(
        {
            "amount": 1.0,
            "base": "USD",
            "date": "2026-11-28",
            "rates": {"CNY": 7.08, "JPY": 151.20, "EUR": 0.92, "GBP": 0.79, "AUD": 1.52, "CHF": 0.88, "HKD": 7.78},
        }
    )

    def test_parse_frankfurter(self):
        per_usd = md.parse_frankfurter(self.FRANKFURTER)
        self.assertEqual(per_usd["CNY"], Decimal("7.08"))
        rates = md.build_cny_rates(per_usd)
        self.assertEqual(rates["CNY"], Decimal("1"))
        self.assertEqual(rates["USD"], Decimal("7.08"))
        self.assertEqual(rates["JPY"], Decimal("0.046825"))

    def test_er_api_success(self):
        text = json.dumps({"result": "success", "base_code": "USD", "rates": {"CNY": 7.10, "JPY": 151.5}})
        rates = md.parse_er_api(text)
        self.assertEqual(rates["USD"], Decimal("7.10"))
        self.assertEqual(rates["CNY"], Decimal("1"))

    def test_er_api_error_returns_empty(self):
        text = json.dumps({"result": "error", "error-type": "unsupported-code"})
        self.assertEqual(md.parse_er_api(text), {})


class CodeTests(unittest.TestCase):
    """代码归一化与 GBK 解码。"""

    def test_normalize_ashare(self):
        market, code = md.normalize_code("sh600519")
        self.assertEqual(market, md.ASHARE)
        self.assertEqual(code.lower(), "sh600519")

    def test_normalize_us(self):
        market, code = md.normalize_code("usAAPL")
        self.assertEqual(market, md.US)
        self.assertEqual(code.lower(), "usaapl")

    def test_normalize_fx(self):
        market, code = md.normalize_code("USDJPY")
        self.assertEqual(market, md.FX)
        self.assertEqual(code.upper(), "USDJPY")

    def test_invalid_code_raises(self):
        with self.assertRaises(ValueError):
            md.normalize_code("AAPL")

    def test_decode_gbk(self):
        self.assertEqual(md.decode_gbk("贵州茅台".encode("gbk")), "贵州茅台")


if __name__ == "__main__":
    unittest.main()
