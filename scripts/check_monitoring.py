#!/usr/bin/env python3
"""Verify the monitoring workflow against an isolated 2026 demo database."""

import json
import sys
from uuid import uuid4

from check_access import Session
from check_registry import sample_png, signed_in

BRANCH = "DEMO-SAM-01"
SCOPE = "/api/v1/branches/" + BRANCH
WORKS = SCOPE + "/energy-works"
REPORT = "/api/v1/monitoring?month=2026-09&region=SAM"


def report(session):
    return session.request(REPORT)


def signal_for(data, resource):
    return next(item for item in data["signals"] if item["site"]["code"] == BRANCH
                and item["resource"] == resource)


def complete(session, url, *, comment="Проверено, течь устранена", image=None, status=200):
    boundary = uuid4().hex
    headers = session.csrf()
    headers["Content-Type"] = f"multipart/form-data; boundary={boundary}"

    def header(name, content_type, filename):
        return (f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"; filename="{filename}"'
                f'\r\nContent-Type: {content_type}\r\n\r\n').encode()

    body = (header("completion", "application/json", "report.json")
            + json.dumps(dict(completedOn="2026-10-01", comment=comment)).encode() + b"\r\n"
            + header("file", "image/png", "work.png")
            + (sample_png() if image is None else image) + f"\r\n--{boundary}--\r\n".encode())
    return session.request(url + "/complete", status, "POST", body, headers)


def check_outcome(regional, work_url):
    observed = regional.request(work_url)
    assert observed["status"] == "OBSERVED"
    assert observed["before"]["consumption"] == 180 and observed["after"]["consumption"] == 72
    assert observed["observedReduction"] == 108 and observed["observedRubles"] == 5940
    assert observed["expectedReduction"] == 120 and observed["expectedRubles"] == 6600
    assert observed["after"]["sources"][0]["last"]["readingValue"] == 536
    assert regional.request(work_url + "/photo").startswith(b"\x89PNG")


def setup_meter(admin, resource, unit, first, balances, rate=None):
    item = admin.json_request(SCOPE + "/meters", "POST", dict(
        resource=resource, unit=unit, serialNumber="MONITOR-" + resource, installedOn=first), 201)
    path = SCOPE + f"/meters/{item['id']}/readings"
    for date, value in balances:
        admin.json_request(path, "POST", dict(readingOn=date, value=str(value)), 201)
    if rate is not None:
        admin.json_request(SCOPE + "/tariffs", "POST", dict(
            resource=resource, unit=unit, effectiveOn=first, rate=str(rate)), 201)
    return path


def main():
    regional, engineer, staff = (signed_in(user) for user in ("regional", "maintenance-scenario", "staff-scenario"))
    if "--verify-persisted" in sys.argv:
        task = regional.request(WORKS)[0]
        check_outcome(regional, WORKS + "/" + str(task["id"]))
        print("OK: work, attached evidence and observed result persisted")
        return

    admin, unrelated = (signed_in(user) for user in ("admin", "maintenance"))
    catalog = admin.request("/api/v1/branches")
    sourced = [site for site in catalog if site["directorySource"] is not None]
    assert len(sourced) == 149 and len({site["regionCode"] for site in sourced}) == 5
    assert {"SORTING", "WAREHOUSE", "OFFICE"} <= {site["typeCode"] for site in sourced}
    assert next(site for site in sourced if site["code"] == "443001")["address"].endswith("дом 27")
    result = report(regional)
    signal = signal_for(result, "WATER")
    assert signal["status"] == "EXCESS" and signal["demo"]
    assert signal["current"]["consumption"] == 180 and signal["baseline"] == 60
    assert signal["rate"]["rate"] == 55 and signal["rate"]["sourceKind"] == "DEMO"
    assert signal["excessRubles"] == 6600 and signal["possibleCause"] and signal["proposedCheck"]
    water_meter = signal["current"]["sources"][0]["meterId"]
    water = SCOPE + f"/meters/{water_meter}/readings"
    assert signal["current"]["sources"][0]["last"]["id"] in {row["id"] for row in staff.request(water)}
    assert not report(unrelated)["signals"] or all(item["site"]["code"] != BRANCH for item in report(unrelated)["signals"])

    electricity = setup_meter(admin, "ELECTRICITY", "KWH", "2026-02-01",
                [("2026-02-01", 0), ("2026-03-01", 56), ("2026-04-01", 118),
                 ("2026-05-01", 178), ("2026-07-01", 300), ("2026-08-01", 362), ("2026-09-01", 424)])
    assert signal_for(report(regional), "ELECTRICITY")["status"] == "INSUFFICIENT"
    admin.json_request(electricity, "POST", dict(readingOn="2026-10-01", value="500"), 201)
    power = signal_for(report(regional), "ELECTRICITY")
    assert power["status"] == "EXCESS" and power["baseline"] == 60
    assert [old["start"] for old in power["history"]] == ["2026-04-01", "2026-07-01", "2026-08-01"]

    setup_meter(admin, "HEAT", "GCAL", "2025-09-01",
                [("2025-09-01", 0), ("2025-10-01", 100), ("2026-09-01", 200), ("2026-10-01", 351)])
    assert signal_for(report(regional), "HEAT")["baseline"] == 100
    gas = setup_meter(admin, "GAS", "M3", "2026-06-01",
                      [("2026-06-01", 0), ("2026-07-01", 60), ("2026-08-01", 122),
                       ("2026-09-01", 184), ("2026-10-01", 259)], 40)
    assert all(item["resource"] != "GAS" for item in report(regional)["signals"] if item["site"]["code"] == BRANCH)
    gas_row = admin.request(gas)[0]
    admin.json_request(gas + "/" + str(gas_row["id"]), "PUT", dict(value="454", reason="Контроль сортировки"))
    excesses = [item for item in report(regional)["signals"] if item["status"] == "EXCESS"]
    assert [item["resource"] for item in excesses] == ["GAS", "WATER", "ELECTRICITY", "HEAT"]
    assert [item["excessRubles"] for item in excesses] == [8400, 6600, None, None]

    assert [worker["username"] for worker in regional.request(WORKS + "/executors")] == ["maintenance-scenario"]
    assignment = dict(month="2026-09", resource="WATER", unit="M3",
                      assignedTo="maintenance-scenario", dueOn="2026-10-01")
    staff.json_request(WORKS, "POST", assignment, 403)
    regional.json_request(WORKS, "POST", {**assignment, "assignedTo": "maintenance"}, 400)
    task = regional.json_request(WORKS, "POST", assignment, 201)
    regional.json_request(WORKS, "POST", assignment, 409)
    path = WORKS + "/" + str(task["id"])
    assert regional.request(path)["status"] == "OPEN"
    assert engineer.request(WORKS)[0]["id"] == task["id"]
    unrelated.request(path, 404)
    complete(regional, path, status=403)
    complete(engineer, path, image=b"invalid image", status=400)
    assert engineer.request(path)["status"] == "OPEN"
    complete(engineer, path)
    complete(engineer, path, status=409)
    assert regional.request(path)["status"] == "WAITING"
    Session().request(path + "/photo", 401)
    unrelated.request(path + "/photo", 404)

    staff.json_request(water, "POST", dict(readingOn="2026-10-31", value="531"), 201)
    assert regional.request(path)["status"] == "WAITING"
    staff.json_request(water, "POST", dict(readingOn="2026-11-01", value="536"), 201)
    check_outcome(regional, path)
    print("OK: directory, source links, monthly baseline, seasonal heat, threshold, ordering, missing data and three-role workflow")


if __name__ == "__main__":
    main()
