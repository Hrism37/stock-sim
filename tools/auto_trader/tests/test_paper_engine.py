"""paper_engine 单元测试：价格线、费用、T+1、外汇保证金与 Decimal 精度。"""

import datetime as dt
import sys
import unittest
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from paper_engine import ASHARE, FX, US, FeeSchedule, PaperEngine, PriceLines

NOW = dt.datetime(2026, 11, 28, 10, 0, 0)
NEXT_DAY = dt.datetime(2026, 11, 30, 10, 0, 0)


class PriceLineTests(unittest.TestCase):
    """三条价格线的触发条件与优先级。"""

    def test_buy_line_triggers_at_or_below(self):
        lines = PriceLines(buy_line=Decimal("10.00"))
        self.assertEqual(lines.signal(Decimal("10.00"), False), "buyLine")
        self.assertEqual(lines.signal(Decimal("9.99"), False), "buyLine")
        self.assertIsNone(lines.signal(Decimal("10.01"), False))

    def test_stop_and_take_only_when_holding(self):
        lines = PriceLines(stop_loss=Decimal("9.00"), take_profit=Decimal("11.00"))
        self.assertIsNone(lines.signal(Decimal("10.00"), False))
        self.assertEqual(lines.signal(Decimal("9.00"), True), "stopLoss")
        self.assertEqual(lines.signal(Decimal("11.00"), True), "takeProfit")
        self.assertIsNone(lines.signal(Decimal("10.00"), True))

    def test_stop_loss_has_priority(self):
        lines = PriceLines(stop_loss=Decimal("10.00"), take_profit=Decimal("10.00"))
        self.assertEqual(lines.signal(Decimal("10.00"), True), "stopLoss")

    def test_requires_at_least_one_line(self):
        with self.assertRaises(ValueError):
            PriceLines()


class FeeTests(unittest.TestCase):
    """A股费用拆分与最低佣金。"""

    def setUp(self):
        self.fees = FeeSchedule()

    def test_ashare_buy_fee(self):
        fee = self.fees.ashare_fees("BUY", Decimal("1000"))
        self.assertEqual(fee.commission, Decimal("5.00"))
        self.assertEqual(fee.stamp_duty, Decimal("0.00"))
        self.assertEqual(fee.transfer_fee, Decimal("0.01"))
        self.assertEqual(fee.total, Decimal("5.01"))

    def test_ashare_sell_fee(self):
        fee = self.fees.ashare_fees("SELL", Decimal("1100"))
        self.assertEqual(fee.commission, Decimal("5.00"))
        self.assertEqual(fee.stamp_duty, Decimal("0.55"))
        self.assertEqual(fee.transfer_fee, Decimal("0.01"))
        self.assertEqual(fee.total, Decimal("5.56"))

    def test_us_zero_commission(self):
        self.assertEqual(self.fees.us_fees("BUY", Decimal("1400")).total, Decimal("0"))

    def test_fx_spread(self):
        self.assertEqual(self.fees.fx_spread_quote("JPY", Decimal("1")), Decimal("1500"))
        self.assertEqual(self.fees.fx_spread_quote("EUR", Decimal("2")), Decimal("30"))


class EngineTests(unittest.TestCase):
    """买 / 卖 / T+1 / 保证金 / 精度。"""

    def test_ashare_buy_and_t_plus_one(self):
        engine = PaperEngine(initial_cash=Decimal("200000"))
        buy = engine.buy("sh600519", ASHARE, Decimal("10.00"), Decimal("100"), NOW, reason="buyLine")
        self.assertTrue(buy.accepted, buy.message)
        self.assertEqual(engine.cash, Decimal("198994.99"))
        self.assertIn("sh600519", engine.positions)
        same_day = engine.sell("sh600519", Decimal("11.00"), NOW)
        self.assertFalse(same_day.accepted)
        self.assertIn("T+1", same_day.message)
        sell = engine.sell("sh600519", Decimal("11.00"), NEXT_DAY, reason="takeProfit")
        self.assertTrue(sell.accepted, sell.message)
        self.assertEqual(engine.cash, Decimal("200089.43"))
        self.assertEqual(engine.realized_pnl, Decimal("89.43"))

    def test_ashare_rejects_odd_lot(self):
        engine = PaperEngine(initial_cash=Decimal("100000"))
        result = engine.buy("sz000001", ASHARE, Decimal("10"), Decimal("150"), NOW)
        self.assertFalse(result.accepted)
        self.assertIn("100", result.message)

    def test_ashare_duplicate_position_rejected(self):
        engine = PaperEngine(initial_cash=Decimal("200000"))
        engine.buy("sh600519", ASHARE, Decimal("10"), Decimal("100"), NOW)
        again = engine.buy("sh600519", ASHARE, Decimal("9"), Decimal("100"), NOW)
        self.assertFalse(again.accepted)
        self.assertIn("持仓", again.message)

    def test_us_buy_and_sell(self):
        engine = PaperEngine(initial_cash=Decimal("2000"))
        buy = engine.buy("usAAPL", US, Decimal("200"), Decimal("1"), NOW, quote_to_cny=Decimal("7"))
        self.assertTrue(buy.accepted, buy.message)
        self.assertEqual(engine.cash, Decimal("600.00"))
        sell = engine.sell("usAAPL", Decimal("210"), NOW, quote_to_cny=Decimal("7"))
        self.assertTrue(sell.accepted, sell.message)
        self.assertEqual(engine.cash, Decimal("2070.00"))
        self.assertEqual(engine.realized_pnl, Decimal("70.00"))

    def test_us_missing_rate_rejected(self):
        engine = PaperEngine(initial_cash=Decimal("2000"))
        result = engine.buy("usAAPL", US, Decimal("200"), Decimal("1"), NOW)
        self.assertFalse(result.accepted)
        self.assertIn("汇率", result.message)

    def test_fx_margin_and_spread(self):
        engine = PaperEngine(initial_cash=Decimal("100000"))
        buy = engine.buy(
            "USDJPY", FX, Decimal("150"), Decimal("1"), NOW, reason="buyLine", quote_to_cny=Decimal("0.05")
        )
        self.assertTrue(buy.accepted, buy.message)
        position = engine.positions["USDJPY"]
        self.assertEqual(position.margin, Decimal("25000.00"))
        self.assertEqual(position.fees_paid, Decimal("75.00"))
        self.assertEqual(engine.cash, Decimal("74925.00"))
        sell = engine.sell(
            "USDJPY", Decimal("151"), NOW, reason="takeProfit", quote_to_cny=Decimal("0.05")
        )
        self.assertTrue(sell.accepted, sell.message)
        self.assertEqual(engine.cash, Decimal("104850.00"))
        self.assertEqual(engine.realized_pnl, Decimal("4850.00"))

    def test_fx_missing_rate_rejected(self):
        engine = PaperEngine(initial_cash=Decimal("100000"))
        result = engine.buy("USDJPY", FX, Decimal("150"), Decimal("1"), NOW)
        self.assertFalse(result.accepted)
        self.assertIn("汇率", result.message)

    def test_decimal_precision(self):
        engine = PaperEngine(initial_cash=Decimal("100000"))
        self.assertTrue(engine.buy("usAAPL", US, Decimal("0.10"), Decimal("1"), NOW, quote_to_cny=Decimal("1")).accepted)
        self.assertIsInstance(engine.cash, Decimal)
        self.assertEqual(engine.cash, Decimal("99999.90"))
        self.assertTrue(engine.sell("usAAPL", Decimal("0.30"), NOW, quote_to_cny=Decimal("1")).accepted)
        self.assertIsInstance(engine.cash, Decimal)
        self.assertEqual(engine.cash, Decimal("100000.20"))

    def test_equity_uses_latest_price(self):
        engine = PaperEngine(initial_cash=Decimal("100000"))
        engine.buy("sh600519", ASHARE, Decimal("10"), Decimal("100"), NOW)
        self.assertEqual(engine.equity({"sh600519": Decimal("12")}), Decimal("100194.99"))


if __name__ == "__main__":
    unittest.main()
