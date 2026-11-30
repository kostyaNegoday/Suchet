#!/usr/bin/env python3
"""Check security boundaries on a local instance with synthetic demo accounts."""

from http.cookiejar import CookieJar
from urllib.parse import urlencode, urlparse
from urllib.request import HTTPCookieProcessor, build_opener

from check_access import ADMIN_PASSWORD, BASE_URL, DEMO_PASSWORD, ROLES, Session


def named_cookie(jar, name):
    cookies = [cookie for cookie in jar if cookie.name == name]
    assert len(cookies) == 1, f"Expected one {name} cookie"
    return cookies[0]


def main():
    assert urlparse(BASE_URL).hostname in {"127.0.0.1", "localhost", "::1"}, "Use the isolated local demo"
    session = Session()
    jar = CookieJar()
    session.client = build_opener(HTTPCookieProcessor(jar))
    csrf = session.csrf()
    assert csrf.get("X-CSRF-TOKEN"), "Expected the documented CSRF token header name and value"
    csrf_cookie = named_cookie(jar, "SUCHET_CSRF")
    assert csrf_cookie.has_nonstandard_attr("HttpOnly")
    assert csrf_cookie.get_nonstandard_attr("SameSite") == "Lax"
    assert not [cookie for cookie in jar if cookie.name == "SUCHET_SESSION"], \
        "An anonymous CSRF request must not allocate a server-side session"
    session.request("/api/v1/auth/login", 204, "POST", urlencode({
        "username": "staff", "password": DEMO_PASSWORD,
    }).encode(), csrf)
    authenticated_session = named_cookie(jar, "SUCHET_SESSION")
    assert not [cookie for cookie in jar if cookie.name == "SUCHET_CSRF"], \
        "Successful login should rotate the CSRF token"

    profile_fields = {"username", "displayName", "role", "roleLabel", "permissions"}
    for username in ROLES:
        account = Session()
        account.login(username, ADMIN_PASSWORD if username == "admin" else DEMO_PASSWORD)
        profile = account.request("/api/v1/auth/me")
        assert set(profile) == profile_fields and profile["username"] == username
        assert account.request("/api/v1/auth/me?username=admin") == profile

    session.request("/api/v1/branches?" + urlencode({"query": "О'Коннор"}))
    session.request("/api/v1/branches/420001/resources", 404)
    session.request("/api/v1/branches/420001/energy-works", 404)
    session.request("/api/v1/branches/420001/photo", 404)
    session.request("/api/v1/admin/access", 403)
    session.request("/api/v1/auth/logout", 403, "POST")
    session.request("/api/v1/auth/me")

    old_session = Session()
    old_jar = CookieJar()
    old_jar.set_cookie(authenticated_session)
    old_session.client = build_opener(HTTPCookieProcessor(old_jar))
    session.request("/api/v1/auth/logout", 204, "POST", headers=session.csrf())
    session.request("/api/v1/auth/me", 401)
    old_session.request("/api/v1/auth/me", 401)
    print("OK: anonymous CSRF without a session, cookie attributes, own profile, scopes and server-side logout")


if __name__ == "__main__":
    main()
