#!/usr/bin/env python3
"""Check the priority list after check_monitoring.py has prepared the repeat reading."""

from decimal import Decimal

from check_registry import signed_in

PATH = "/api/v1/analytics/priorities"

def monthly(session, month="2026-10", filters=""):
    return session.request(f"{PATH}?month={month}{filters}")

def currency(value):
    return Decimal(str(value))

def main():
    regional, staff = (signed_in(user) for user in ("regional", "staff"))
    staff.request(PATH, 403)
    regional.request(PATH + "?branch=423800", 404)
    assert monthly(regional, filters="&region=TAT") == []
    rows = monthly(regional)
    values = [currency(row["deviationRubles"]) if row["deviationRubles"] is not None else Decimal(-1)
              for row in rows]
    assert values == sorted(values, reverse=True)
    assert rows[0]["site"]["code"] == "DEMO-EN-05"
    assert currency(rows[0]["deviationRubles"]) == Decimal("25575")
    single = monthly(regional, filters="&region=SAM&type=OFFICE&branch=DEMO-EN-01")
    assert len(single) == 1 and single[0]["site"]["code"] == "DEMO-EN-01"
    assert currency(single[0]["expectedRubles"]) == Decimal("4677.2")
    assert single[0]["workId"] is None and not single[0]["completed"]

    water = next(row for row in monthly(regional, month="2026-09", filters="&branch=DEMO-SAM-01")
                 if row["resource"] == "WATER")
    assert water["completed"] and currency(water["expectedRubles"]) == Decimal("6600")
    work = regional.request(f"/api/v1/branches/DEMO-SAM-01/energy-works/{water['workId']}")
    assert work["status"] == "OBSERVED"
    assert work["observedReduction"] == 108 and currency(work["observedRubles"]) == Decimal("5940")
    print("OK: priority ordering, branch scope, compact list and linked expected/observed effects")

if __name__ == "__main__":
    main()
