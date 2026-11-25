#!/usr/bin/env python3
"""Exercise the branch registry and photo access on an isolated demo database."""

import struct
import sys
import zlib
from urllib.parse import urlencode

from check_access import ADMIN_PASSWORD, DEMO_PASSWORD, Session

BRANCHES = "/api/v1/branches"
CODE = "QA-OFFICE"
PATH = BRANCHES + "/" + CODE


def sample_png():
    def chunk(tag, payload):
        return struct.pack(">I", len(payload)) + tag + payload + struct.pack(">I", zlib.crc32(tag + payload))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(b"\x00\x19\x28\xdc")) + chunk(b"IEND", b""))


def signed_in(user):
    session = Session()
    session.login(user, ADMIN_PASSWORD if user == "admin" else DEMO_PASSWORD)
    return session


def check_photo(admin, staff):
    item = admin.request(PATH)
    assert item["hasPhoto"] and item["area"] == 125.5 and item["floors"] == 2
    assert item["responsiblePeople"] == "Анна Тестова"
    assert admin.request(PATH + "/photo").startswith(b"\x89PNG\r\n\x1a\n")
    staff.request(PATH, 404)
    staff.request(PATH + "/photo", 404)
    Session().request(PATH + "/photo", 401)


def main():
    admin, staff, manager = (signed_in(user) for user in ("admin", "staff", "manager"))
    assert {item["code"] for item in admin.request(BRANCHES + "/catalog")["types"]} >= {"OFFICE", "WAREHOUSE"}
    if "--verify-persisted" in sys.argv:
        check_photo(admin, staff)
        print("OK: branch and protected photo persisted")
        return

    branch = dict(code="QA-ORIGINAL", name="Проверка реестра", address="Казань, Тестовый проезд, 12",
                  regionCode="TAT", typeCode="WAREHOUSE", area="125.50", floors=2,
                  openingHours="Пн–Пт 08:00–17:00", responsiblePeople="Анна Тестова")
    admin.json_request(BRANCHES, "POST", {**branch, "area": "-1"}, 400)
    admin.json_request(BRANCHES, "POST", {**branch, "responsiblePeople": " "}, 400)
    staff.json_request(BRANCHES, "POST", branch, 403)
    original_path = BRANCHES + "/" + branch["code"]
    assert admin.json_request(BRANCHES, "POST", branch, 201)["code"] == branch["code"]
    admin.json_request(BRANCHES, "POST", branch, 409)
    staff.json_request(original_path, "PUT", branch, 404)
    admin.assign("manager", {"role": "BRANCH_MANAGER", "branchCodes": [branch["code"]]})
    try:
        manager.json_request(original_path, "PUT", {**branch, "regionCode": "SAM"}, 403)
        branch = {**branch, "code": CODE, "openingHours": "Пн–Сб 08:00–18:00"}
        assert manager.json_request(original_path, "PUT", branch)["code"] == CODE
        assert manager.branches() == {CODE}
        admin.request(original_path, 404)
        admin.upload(PATH + "/photo", "fake.png", b"not a photo", 400)
        manager.upload(PATH + "/photo", "photo.png", sample_png())
        assert manager.request(PATH + "/photo").startswith(b"\x89PNG")
    finally:
        admin.assign("manager", {"role": "BRANCH_MANAGER", "branchCodes": ["443001"]})

    for query in ("qa-office", "ТЕСТОВЫЙ ПРОЕЗД"):
        filters = urlencode(dict(query=query, region="TAT", type="WAREHOUSE"))
        result = admin.request(BRANCHES + "?" + filters)
        assert [item["code"] for item in result] == [CODE], result
        assert staff.request(BRANCHES + "?" + filters) == []
    assert admin.request(BRANCHES + "?query=QA-OFFICE&region=SAM") == []
    assert admin.request(BRANCHES + "?query=QA-OFFICE&type=OFFICE") == []
    check_photo(admin, staff)
    print("OK: branch creation, validation, filters, edit, role scope and protected photo")


if __name__ == "__main__":
    main()
