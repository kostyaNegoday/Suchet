#!/usr/bin/env python3
"""Verify downloadable reports and integration metadata against a demo installation."""

import csv
import io
from decimal import Decimal
from xml.etree import ElementTree
from zipfile import ZipFile

from check_access import Session
from check_registry import signed_in

EXPORT = "/api/v1/analytics/export?month=2026-10"
NS = {"sheet": "http://schemas.openxmlformats.org/spreadsheetml/2006/main"}


def csv_rows(content):
    assert content.startswith(b"\xef\xbb\xbf")
    return list(csv.DictReader(io.StringIO(content.decode("utf-8-sig"), newline=""), delimiter=";"))


def main():
    anonymous = Session()
    spec = anonymous.request("/integration-openapi.yaml").decode("utf-8")
    assert "openapi: 3.0.3" in spec and "/analytics/export:" in spec and "SUCHET_SESSION" in spec
    anonymous.request(EXPORT + "&format=xlsx", 401)

    for role in ("staff", "manager", "maintenance"):
        signed_in(role).request(EXPORT + "&format=csv", 403)

    regional = signed_in("regional")
    admin = signed_in("admin")
    regional.request(EXPORT + "&format=pdf", 400)
    regional.request(EXPORT + "&format=csv&branch=423800", 404)
    assert all(row["row_type"] == "month" for row in csv_rows(
        regional.request(EXPORT + "&format=csv&region=TAT")))
    filtered = "&region=SAM&type=OFFICE&branch=DEMO-EN-01"
    rows = csv_rows(regional.request(EXPORT + "&format=csv" + filtered))
    assert len(rows) == 13 and rows[-2]["month"] == "2026-10"
    branch = rows[-1]
    assert branch["row_type"] == "branch" and branch["branch_code"] == "DEMO-EN-01"
    assert branch["region_code"] == "SAM" and branch["demo"] == "true"
    assert Decimal(branch["energy_kwh"]) == 2277 and Decimal(branch["electricity_kwh"]) == 1034
    assert branch["gas_kwh"] == "" and branch["reason"] == ""

    xlsx = regional.request(EXPORT + "&format=xlsx" + filtered)
    with ZipFile(io.BytesIO(xlsx)) as book:
        assert book.testzip() is None
        workbook = ElementTree.fromstring(book.read("xl/workbook.xml"))
        assert [node.attrib["name"] for node in workbook.findall(".//sheet:sheet", NS)] == ["По месяцам", "Отделения"]
        branch_sheet = ElementTree.fromstring(book.read("xl/worksheets/sheet2.xml"))
        assert branch_sheet.find(".//sheet:c[@r='C2']/sheet:is/sheet:t", NS).text == "DEMO-EN-01"
        amount = branch_sheet.find(".//sheet:c[@r='L2']/sheet:v", NS)
        assert Decimal(amount.text) == 2277

    escaped = ' =HYPERLINK("https://example.invalid";"учебная строка")'
    test_code = "QA-EXPORT-01"
    request = dict(code=test_code, name=escaped, regionCode="SAM", typeCode="OFFICE",
                   address="Учебный адрес для проверки выгрузки", area=100, floors=1,
                   openingHours="Пн–Пт", responsiblePeople="Учебный сотрудник")
    available = admin.request("/api/v1/branches?query=" + test_code)
    if not available:
        admin.json_request("/api/v1/branches", "POST", request, 201)
    csv_branch = csv_rows(regional.request(EXPORT + "&format=csv&branch=" + test_code))[-1]
    assert csv_branch["branch_name"].startswith("'")
    assert "учебная строка" in csv_branch["branch_name"]
    assert csv_branch["energy_kwh"] == "" and csv_branch["reason"]

    with ZipFile(io.BytesIO(admin.request(EXPORT + "&format=xlsx&branch=" + test_code))) as book:
        sheet = ElementTree.fromstring(book.read("xl/worksheets/sheet2.xml"))
        name = sheet.find(".//sheet:c[@r='D2']", NS)
        assert name.attrib["t"] == "inlineStr" and name.find("sheet:f", NS) is None
    print("OK: CSV/XLSX, numeric types, scoped downloads, no-data values and protection against spreadsheet formulas")


if __name__ == "__main__":
    main()
