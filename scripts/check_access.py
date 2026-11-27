#!/usr/bin/env python3
"""Verify the running Suchet demo against PostgreSQL and the public proxy."""

import json
import os
from pathlib import Path
from http.cookiejar import CookieJar
from urllib.error import HTTPError
from uuid import uuid4
from urllib.parse import urlencode
from urllib.request import Request, build_opener, HTTPCookieProcessor

BASE_URL = os.environ.get("SUCHET_URL", "http://127.0.0.1:8088").rstrip("/")
def configured(name):
    if name in os.environ:
        return os.environ[name]
    env_file = Path(__file__).resolve().parents[1] / ".env"
    if env_file.exists():
        for line in env_file.read_text(encoding="utf-8").splitlines():
            key, _, value = line.partition("=")
            if key.strip() == name:
                return value.strip().strip("\"'")
    return ""

DEMO_PASSWORD = configured("SUCHET_DEMO_PASSWORD")
ADMIN_PASSWORD = configured("SUCHET_ADMIN_PASSWORD") or DEMO_PASSWORD
ROLES = {
    "staff": ("STAFF", {"443001"}, {"REPORT_READINGS"}),
    "manager": ("BRANCH_MANAGER", {"443001"}, {"EDIT_BRANCH", "REVIEW_WORK"}),
    "maintenance": ("MAINTENANCE", {"443001", "420001"}, {"MANAGE_METERS", "MANAGE_WORK"}),
    "regional": ("REGIONAL_MANAGER", {"443001", "445001"}, {"COMPARE_BRANCHES", "ASSIGN_WORK"}),
    "admin": ("ADMIN", {"443001", "445001", "420001", "423800"}, {"MANAGE_ACCESS", "MANAGE_CATALOGS"}),
}


class Session:
    def __init__(self):
        self.client = build_opener(HTTPCookieProcessor(CookieJar()))

    def request(self, path, status=200, method="GET", data=None, headers=None):
        url = BASE_URL + path
        request = Request(url, data=data, method=method, headers=headers or {})
        try:
            response = self.client.open(request, timeout=8)
        except HTTPError as error:
            response = error
        with response:
            content = response.read()
            assert response.status == status, (method, path, response.status, status, content)
            if "json" in response.headers.get("Content-Type", ""):
                return json.loads(content)
            return content

    def csrf(self):
        info = self.request("/api/v1/auth/csrf")
        return {info["headerName"]: info["token"]}

    def login(self, username, password, status=204):
        self.request("/api/v1/auth/login", status, "POST",
                     urlencode({"username": username, "password": password}).encode(), self.csrf())

    def branches(self):
        return {branch["code"] for branch in self.request("/api/v1/branches")}

    def json_request(self, path, method, data, status=200):
        headers = self.csrf()
        headers["Content-Type"] = "application/json"
        return self.request(path, status, method, json.dumps(data).encode(), headers)

    def upload(self, path, filename, content, status=204):
        boundary = uuid4().hex
        headers = self.csrf()
        headers["Content-Type"] = f"multipart/form-data; boundary={boundary}"
        body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{filename}"'
                f'\r\nContent-Type: image/png\r\n\r\n').encode()
        body += content + f"\r\n--{boundary}--\r\n".encode()
        return self.request(path, status, "POST", body, headers)

    def assign(self, username, assignment, status=200, csrf=True):
        headers = self.csrf() if csrf else {}
        headers["Content-Type"] = "application/json"
        return self.request("/api/v1/admin/access/" + username, status, "PUT",
                            json.dumps(assignment).encode(), headers)


def main():
    visitor = Session()
    assert visitor.request("/healthz")["status"] == "UP"
    assert b"/assets/" in visitor.request("/")
    assert visitor.request("/api/v1/auth/options")["demoEnabled"] is True
    visitor.request("/api/v1/auth/me", 401)
    visitor.request("/api/v1/branches", 401)
    visitor.request("/api/v1/auth/login", 403, "POST", b"username=staff")
    visitor.login("staff", "incorrect-password", 401)

    sessions = {}
    for username, (role, allowed, permissions) in ROLES.items():
        session = Session()
        sessions[username] = session
        session.login(username, ADMIN_PASSWORD if username == "admin" else DEMO_PASSWORD)
        profile = session.request("/api/v1/auth/me")
        assert profile["role"] == role
        assert set(profile["permissions"]) == permissions
        visible = session.request("/api/v1/branches")
        codes = {branch["code"] for branch in visible}
        if role in {"ADMIN", "REGIONAL_MANAGER"}:
            assert codes >= allowed
            if role == "REGIONAL_MANAGER":
                assert {branch["regionCode"] for branch in visible} == {"SAM"}
        else:
            assert codes == allowed
        for branch in ROLES["admin"][1]:
            session.request("/api/v1/branches/" + branch, 200 if branch in allowed else 404)
        if username != "admin":
            session.request("/api/v1/admin/access", 403)
            session.assign("staff", {"role": "ADMIN"}, 403)

    admin = sessions["admin"]
    staff = sessions["staff"]
    settings = admin.request("/api/v1/admin/access")
    initial = next(account for account in settings["accounts"] if account["username"] == "staff")
    original = {key: initial[key] for key in ("role", "regionCode", "branchCodes")}
    assert not next(account for account in settings["accounts"] if account["username"] == "admin")["editable"]
    admin.assign("admin", {"role": "STAFF", "branchCodes": ["443001"]}, 403)
    admin.assign("staff", original, 403, csrf=False)
    admin.assign("staff", {"role": "STAFF", "branchCodes": ["999999"]}, 400)
    admin.assign("staff", {"role": "REGIONAL_MANAGER", "branchCodes": ["443001"]}, 400)
    try:
        admin.assign("staff", {"role": "REGIONAL_MANAGER", "regionCode": "TAT"})
        assert staff.request("/api/v1/auth/me")["role"] == "REGIONAL_MANAGER"
        reassigned = staff.request("/api/v1/branches")
        assert {branch["code"] for branch in reassigned} >= {"420001", "423800"}
        assert {branch["regionCode"] for branch in reassigned} == {"TAT"}
        staff.request("/api/v1/branches/443001", 404)
    finally:
        admin.assign("staff", original)
    assert staff.branches() == {"443001"}
    staff.request("/api/v1/auth/logout", 204, "POST", headers=staff.csrf())
    staff.request("/api/v1/auth/me", 401)
    print("OK: readiness, five roles, branch scopes, CSRF, role assignment and logout")


if __name__ == "__main__":
    main()
