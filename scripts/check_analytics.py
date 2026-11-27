#!/usr/bin/env python3
"""Check monthly energy analytics against an isolated demo installation."""

from decimal import Decimal
from urllib.parse import urlencode

from check_access import Session
from check_registry import signed_in

PATH = "/api/v1/analytics"
HEADER = "branch_code;month;visitors;shipments;cargo_kg;heated_area;gas_kwh_per_m3;gas_source"

def report(session, **filters):
    return session.request(PATH + "?" + urlencode({"month": "2026-10", **filters}))

def main():
    admin, regional, staff = (signed_in(user) for user in ("admin", "regional", "staff"))
    Session().request(PATH, 401)
    staff.request(PATH, 403)
    assert not report(regional, region="TAT")["branches"]
    regional.request(PATH + "?branch=423800", 404)
    regional.request(PATH + "?month=2026-00", 400)

    row = report(regional, branch="DEMO-EN-01")
    assert len(row["trend"]) == 12
    assert len(row["branches"]) == 1
    current = row["trend"][-1]
    assert (current["electricityKwh"], current["heatKwh"], current["energyKwh"]) == (1034, 1243, 2277)
    assert current["complete"] == 1 and current["demo"]
    assert abs(current["perVisitor"] - (2277 / 1511)) < 1e-7
    assert abs(current["perArea"] - (2277 / 113)) < 1e-7
    assert report(regional, branch="DEMO-EN-01", month="2026-12")["trend"][-1]["energyKwh"] is None

    offices = report(regional, region="SAM", type="OFFICE")
    eligible = [site for site in offices["branches"] if site["energyKwh"] is not None and site["visitors"]]
    weighted = sum(site["energyKwh"] for site in eligible) / sum(site["visitors"] for site in eligible)
    assert abs(offices["trend"][-1]["perVisitor"] - weighted) < 1e-7
    assert any(site["energyKwh"] is None for site in offices["branches"])

    period = "2026-09"
    target = f"DEMO-EN-01;{period};0;420;;113;;"
    body = {"csv": "\ufeff" + HEADER + "\r\n" + target + "\r\n"}
    staff.json_request(PATH + "/activity", "POST", body, 403)
    assert regional.json_request(PATH + "/activity", "POST", body)["imported"] == 1
    after = report(admin, branch="DEMO-EN-01", month=period)["branches"][0]
    assert after["visitors"] == 0 and after["perVisitor"] is None
    assert after["perShipment"] > 0 and Decimal(str(after["area"])) == Decimal(113)
    conflict = f"DEMO-EN-01;{period};25;420;;113;;"
    for invalid in (conflict, f"423800;{period};43;10;;;;", conflict.replace("113;;", "113;10;")):
        regional.json_request(PATH + "/activity", "POST", {"csv": HEADER + "\n" + conflict + "\n" + invalid}, 400)
    assert report(regional, branch="DEMO-EN-01", month=period)["branches"][0]["visitors"] == 0
    print("OK: monthly calculations, weighted indicators, scope, CSV upsert and atomic validation")

if __name__ == "__main__":
    main()
