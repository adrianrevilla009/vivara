#!/usr/bin/env python3
"""Reference calculation of daily totals, independent of the service's code.

Adds up days of real foods (values per 100 g from USDA FoodData Central) with
exact fractions and writes reference-days.json next to this file; TotalsTest
compares the service with it. The same seed gives the same file.
"""
import json
import random
from decimal import ROUND_HALF_UP, Decimal
from fractions import Fraction
from pathlib import Path

NUTRIENTS = ["energyKcal", "proteinG", "carbohydrateG", "fatG", "fiberG", "calciumMg", "vitaminB12Ug"]
FOODS = {
    "Banana, raw": ["89", "1.09", "20.24", "0.33", "2.6", "5", "0"],
    "Milk, whole": ["61", "3.15", "4.8", "3.25", "0", "113", "0.45"],
    "Bread, whole wheat": ["252", "12.45", "36.71", "3.5", "6", "161", None],
    "Egg, whole, raw": ["143", "12.56", "0.72", "9.51", "0", "56", "0.89"],
    "Olive oil": ["884", "0", "0", "100", "0", "1", "0"],
    "Lentils, cooked": ["116", "9.02", "12.23", "0.38", "7.9", "19", "0"],
    "Salmon, Atlantic, raw": ["208", "20.42", "0", "13.42", "0", "9", "3.23"],
    "Yogurt of a small brand": ["97.333", "9.001", "3.999", "5.005", None, None, None],
}


def rounded(value: Fraction) -> str:
    exact = Decimal(value.numerator) / Decimal(value.denominator)  # denominators are powers of ten here
    text = format(exact.quantize(Decimal("0.001"), rounding=ROUND_HALF_UP), "f")
    return text.rstrip("0").rstrip(".")


def day(rng: random.Random) -> dict:
    entries, sums, incomplete = [], {}, set()
    for _ in range(rng.randint(1, 15)):
        food = rng.choice(list(FOODS))
        grams = Fraction(rng.randint(1, 600_000), 1000)
        entries.append({"food": food, "grams": rounded(grams), "per100": {
            key: value for key, value in zip(NUTRIENTS, FOODS[food]) if value is not None}})
        for key, value in zip(NUTRIENTS, FOODS[food]):
            if value is None:
                incomplete.add(key)
            else:
                sums[key] = sums.get(key, Fraction(0)) + Fraction(value) * grams / 100
    return {
        "entries": entries,
        "totals": {key: rounded(value) for key, value in sorted(sums.items())},
        "incomplete": sorted(incomplete & sums.keys()),
    }


if __name__ == "__main__":
    generator = random.Random(2026)
    target = Path(__file__).with_name("reference-days.json")
    target.write_text(json.dumps([day(generator) for _ in range(40)], indent=1) + "\n", encoding="utf-8")
