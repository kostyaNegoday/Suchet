#!/usr/bin/env python3
"""Verify real API resource accounting on the isolated demo database."""

from concurrent.futures import ThreadPoolExecutor
from decimal import Decimal
import json
import os
import sys
from urllib.parse import urlencode
from uuid import uuid4

from check_access import Session
from check_registry import sample_png, signed_in

BASE = "/api/v1/branches/443001"
SERIAL = os.environ.get("SUCHET_TEST_SERIAL", "QA")
INVENTORY = BASE + "/resources"


def tariff(session, resource, unit, date, rate):
    data = dict(resource=resource, unit=unit, effectiveOn=date, rate=rate)
    existing = next((item for item in session.request(INVENTORY)["tariffs"]
                     if all(item[key] == data[key] for key in ("resource", "unit", "effectiveOn"))), None)
    if existing:
        assert Decimal(existing["rate"]) == Decimal(rate)
    else:
        session.json_request(BASE + "/tariffs", "POST", data, 201)


def meter(session, tag, resource, unit, date, opening=None):
    return session.json_request(BASE + "/meters", "POST",
                                dict(resource=resource, unit=unit, serialNumber=f"{SERIAL}-{tag}",
                                     installedOn=date, openingValue=opening), 201)


def ledger(item):
    return BASE + f"/meters/{item['id']}/readings"


def reading(session, path, date, value, status=201):
    return session.json_request(path, "POST", dict(readingOn=date, value=value), status)


def photo_reading(session, path, date, value, image=None, status=201):
    boundary = uuid4().hex
    headers = session.csrf()
    headers["Content-Type"] = f"multipart/form-data; boundary={boundary}"

    def header(name, content_type, filename):
        return (f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"; filename="{filename}"'
                f'\r\nContent-Type: {content_type}\r\n\r\n').encode()

    body = (header("reading", "application/json", "reading.json")
            + json.dumps(dict(readingOn=date, value=value)).encode() + b"\r\n"
            + header("file", "image/png", "meter.png")
            + (sample_png() if image is None else image) + f"\r\n--{boundary}--\r\n".encode())
    return session.request(path, status, "POST", body, headers)


def assert_charge(result, consumption, cost, status):
    assert result["status"] == status, result
    assert result["consumption"] == consumption, result
    assert result["cost"] == cost, result


def persisted(maintenance, staff):
    meters = maintenance.request(INVENTORY)["meters"]
    old = next(item for item in meters if item["serialNumber"] == SERIAL + "-E")
    new = next(item for item in meters if item["serialNumber"] == SERIAL + "-E-NEW")
    assert new["replacesId"] == old["id"] and old["retiredOn"] == "2026-10-11"
    assert_charge(staff.request(ledger(new))[0]["calculation"], "3", "30.00", "EXACT")
    rows = staff.request(ledger(old))
    assert rows[-2]["corrections"][0]["reason"] == "Уточнено по фотографии"
    photo = next(row for row in rows if row["hasPhoto"])
    assert staff.request(f"{ledger(old)}/{photo['id']}/photo").startswith(b"\x89PNG")
    print("OK: replacement, calculations, audit and reading photo persisted")


def main():
    maintenance, staff, manager = (signed_in(user) for user in ("maintenance", "staff", "manager"))
    if "--verify-persisted" in sys.argv:
        persisted(maintenance, staff)
        return

    tariff(maintenance, "ELECTRICITY", "KWH", "2026-10-01", "8")
    tariff(maintenance, "ELECTRICITY", "KWH", "2026-10-06", "10")
    maintenance.json_request(BASE + "/tariffs", "POST",
                             dict(resource="ELECTRICITY", unit="KWH", effectiveOn="2026-10-06", rate="10"), 409)
    staff.json_request(BASE + "/meters", "POST", {}, 403)
    maintenance.json_request(BASE + "/meters", "POST",
                             dict(resource="WATER", unit="KWH", installedOn="2026-10-01", serialNumber="bad"), 400)

    electric = meter(maintenance, "E", "ELECTRICITY", "KWH", "2026-10-01", "100")
    history = ledger(electric)
    assert_charge(staff.request(history)[0]["calculation"], None, None, "NO_PREVIOUS")
    preview_query = urlencode(dict(date="2026-10-11", value="200"))
    estimate = staff.request(history + "/preview?" + preview_query)
    assert estimate["previousValue"] == "100" and estimate["previousOn"] == "2026-10-01"
    assert_charge(estimate, "100", "900.00", "ESTIMATED")
    manager.json_request(history, "POST", dict(readingOn="2026-10-11", value="200"), 403)
    photo_reading(staff, history, "2026-10-11", "200", b"invalid image", 400)
    assert len(staff.request(history)) == 1
    photographed = photo_reading(staff, history, "2026-10-11", "200")
    assert photographed["hasPhoto"]
    assert_charge(photographed["calculation"], "100", "900.00", "ESTIMATED")
    reading(staff, history, "2026-10-11", "200", 409)
    reading(staff, history, "2026-10-06", "99", 400)
    reading(staff, history, "2026-10-06", "201", 400)
    exact = reading(staff, history, "2026-10-06", "160")
    assert_charge(exact["calculation"], "60", "480.00", "EXACT")
    assert_charge(staff.request(history)[0]["calculation"], "40", "400.00", "EXACT")

    correction_url = f"{history}/{exact['id']}"
    staff.json_request(correction_url, "PUT", dict(value="155", reason="Попытка"), 403)
    maintenance.json_request(correction_url, "PUT", dict(value="155", reason=" "), 400)
    correction = maintenance.json_request(correction_url, "PUT", dict(value="155", reason="Уточнено по фотографии"))
    audit = correction["corrections"][0]
    assert audit["author"] == "maintenance" and audit["previousValue"] == "160" and audit["correctedValue"] == "155"
    assert_charge(correction["calculation"], "55", "440.00", "EXACT")
    assert_charge(staff.request(history)[0]["calculation"], "45", "450.00", "EXACT")

    replacement_path = BASE + f"/meters/{electric['id']}/replacement"
    replacement = dict(serialNumber=SERIAL + "-E-NEW", installedOn="2026-10-11", openingValue="2")
    maintenance.json_request(replacement_path, "POST", {**replacement, "installedOn": "2026-10-10"}, 400)
    new = maintenance.json_request(replacement_path, "POST", replacement, 201)
    assert new["replacesId"] == electric["id"]
    maintenance.json_request(replacement_path, "POST", replacement, 409)
    reading(staff, history, "2026-10-12", "205", 400)
    assert_charge(reading(staff, ledger(new), "2026-10-12", "5")["calculation"], "3", "30.00", "EXACT")

    water = meter(maintenance, "W", "WATER", "M3", "2026-10-01", "5.20")
    assert_charge(reading(staff, ledger(water), "2026-10-02", "5.35")["calculation"], "0.15", None, "UNAVAILABLE")
    tariff(maintenance, "HEAT", "GCAL", "2026-10-01", "1200.123456")
    heat = meter(maintenance, "H", "HEAT", "GCAL", "2026-10-01", "3.1")
    assert_charge(reading(staff, ledger(heat), "2026-10-11", "3.2")["calculation"], "0.1", "120.01", "EXACT")
    tariff(maintenance, "GAS", "M3", "2026-10-06", "7.3")
    gas = meter(maintenance, "G", "GAS", "M3", "2026-10-01", "3")
    assert_charge(reading(staff, ledger(gas), "2026-10-11", "4")["calculation"], "1", None, "UNAVAILABLE")

    staff.request(INVENTORY.replace("443001", "420001"), 404)
    maintenance.request(history.replace("443001", "420001"), 404)
    Session().request(f"{history}/{photographed['id']}/photo", 401)
    staff.request(f"{history}/{photographed['id']}/photo".replace("443001", "420001"), 404)
    assert staff.request(f"{history}/{photographed['id']}/photo").startswith(b"\x89PNG")

    def concurrent_reading(_):
        session = signed_in("staff")
        try:
            reading(session, ledger(water), "2026-10-03", "5.41")
            return 201
        except AssertionError as error:
            if error.args[0][2] != 409:
                raise
            return 409

    with ThreadPoolExecutor(max_workers=2) as pool:
        assert sorted(pool.map(concurrent_reading, range(2))) == [201, 409]
    assert len(staff.request(ledger(water))) == 3
    persisted(maintenance, staff)
    print("OK: tariffs, exact and estimated charges, unavailable rate, decimals, corrections, role scope and duplicates")


if __name__ == "__main__":
    main()
