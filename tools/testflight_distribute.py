#!/usr/bin/env python3
"""Sends an uploaded build to the TestFlight testers outside the team (the iOS TestFlight workflow runs it after the upload).

Through the App Store Connect API, with the same key the upload uses:
  1. waits for Apple to finish processing the build,
  2. sets its "What to Test" text,
  3. adds it to the external tester groups (the public link's group among them),
  4. submits it for beta app review (needed before external testers can install it; Apple approves within about a day).
Every step is safe to repeat: a build already in a group or already submitted is left as it is, so a rerun just finishes the job.

Standard library only (like the other tools here); the token is signed with the openssl command. Settings come from the
environment: KEY_PATH (the .p8), KEY_ID, ISSUER, BUNDLE_ID, MARKETING (e.g. 0.8.0), BUILD (e.g. 9), and optionally
GROUPS (comma-separated group names; default every external group), WHATS_NEW (the text) and WAIT_MINUTES (default 30).
"""
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

API = "https://api.appstoreconnect.apple.com"


def b64url(data: bytes) -> str:
    import base64
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def der_to_raw(der: bytes) -> bytes:
    """An ECDSA signature as openssl writes it (DER: SEQUENCE of two INTEGERs) to the 64 bytes r || s that a JWT carries."""
    if der[0] != 0x30:
        raise ValueError("not a DER signature")
    i = 2 if der[1] < 0x80 else 2 + (der[1] & 0x7F)
    out = b""
    for _ in range(2):
        if der[i] != 0x02:
            raise ValueError("not a DER integer")
        n = der[i + 1]
        value = der[i + 2:i + 2 + n].lstrip(b"\x00")
        if len(value) > 32:
            raise ValueError("integer too long for P-256")
        out += value.rjust(32, b"\x00")
        i += 2 + n
    return out


def token(key_path: str, key_id: str, issuer: str) -> str:
    """A 20-minute App Store Connect API token (ES256), signed by openssl with the .p8 key."""
    now = int(time.time())
    head = b64url(json.dumps({"alg": "ES256", "kid": key_id, "typ": "JWT"}).encode())
    body = b64url(json.dumps({"iss": issuer, "iat": now, "exp": now + 1150, "aud": "appstoreconnect-v1"}).encode())
    signing_input = f"{head}.{body}".encode()
    der = subprocess.run(["openssl", "dgst", "-sha256", "-sign", key_path], input=signing_input, capture_output=True, check=True).stdout
    return f"{head}.{body}.{b64url(der_to_raw(der))}"


class Api:
    def __init__(self, key_path, key_id, issuer):
        self.key = (key_path, key_id, issuer)
        self.tok, self.made = None, 0

    def call(self, method, path, body=None, ok=(200, 201, 204)):
        if not self.tok or time.time() - self.made > 900:
            self.tok, self.made = token(*self.key), time.time()
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(API + path, data=data, method=method,
                                     headers={"Authorization": "Bearer " + self.tok, "Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                text = r.read().decode()
                return r.status, json.loads(text) if text else {}
        except urllib.error.HTTPError as e:
            text = e.read().decode(errors="replace")
            try:
                parsed = json.loads(text)
            except ValueError:
                parsed = {"errors": [{"detail": text[:500]}]}
            if e.code in ok:
                return e.code, parsed
            return e.code, parsed


def detail(resp) -> str:
    return "; ".join(f"{e.get('title', '')}: {e.get('detail', '')}".strip(": ") for e in resp.get("errors", [])) or json.dumps(resp)[:500]


def main() -> int:
    env = os.environ
    api = Api(env["KEY_PATH"], env["KEY_ID"], env["ISSUER"])
    bundle, marketing, build = env.get("BUNDLE_ID", "ws.labs.aurafarm"), env["MARKETING"], env["BUILD"]
    wanted = [g.strip() for g in env.get("GROUPS", "").split(",") if g.strip()]
    whats_new = env.get("WHATS_NEW", "").strip()[:4000]
    q = urllib.parse.urlencode

    status, apps = api.call("GET", "/v1/apps?" + q({"filter[bundleId]": bundle}))
    if status != 200 or not apps.get("data"):
        print(f"::error::No app with bundle ID {bundle} in App Store Connect ({detail(apps)})")
        return 1
    app = apps["data"][0]["id"]

    # 1. Apple processes an upload for a few minutes (sometimes much longer) before it can go to testers
    deadline = time.time() + 60 * float(env.get("WAIT_MINUTES", "30"))
    while True:
        status, builds = api.call("GET", "/v1/builds?" + q({"filter[app]": app, "filter[version]": build,
                                                            "filter[preReleaseVersion.version]": marketing, "limit": 1}))
        found = builds.get("data") or []
        state = found[0]["attributes"].get("processingState") if found else "not there yet"
        if state == "VALID":
            break
        if state in ("FAILED", "INVALID"):
            print(f"::error::Apple couldn't process {marketing} ({build}): {state}. App Store Connect has the reason.")
            return 1
        if time.time() > deadline:
            print(f"::error::{marketing} ({build}) still {state} after the wait. When App Store Connect shows it, run the workflow "
                  f"by hand with distribute_only = {build} to send it to the testers.")
            return 1
        print(f"Waiting for Apple to process {marketing} ({build}): {state}")
        time.sleep(30)
    b = found[0]
    build_id = b["id"]
    print(f"{marketing} ({build}) is processed.")

    # Without an export compliance answer the build can't go to testers. The answer is a declaration to Apple, so it is not
    # made here: answer it once in App Store Connect (or set ITSAppUsesNonExemptEncryption in the app), then rerun.
    if b["attributes"].get("usesNonExemptEncryption") is None:
        print(f"::error::{marketing} ({build}) is waiting for its export compliance answer (\"Missing Compliance\" in App Store "
              f"Connect, TestFlight). Answer it there, then run the workflow by hand with distribute_only = {build}.")
        return 1

    # 2. What to Test
    if whats_new:
        status, locs = api.call("GET", f"/v1/builds/{build_id}/betaBuildLocalizations")
        mine = next((l for l in locs.get("data", []) if l["attributes"].get("locale") == "en-US"), None)
        if mine and (mine["attributes"].get("whatsNew") or "").strip():
            # someone wrote one already (in App Store Connect): theirs stands
            status, r = None, {}
            print("What to Test already set; left as it is.")
        elif mine:
            status, r = api.call("PATCH", f"/v1/betaBuildLocalizations/{mine['id']}",
                                 {"data": {"type": "betaBuildLocalizations", "id": mine["id"], "attributes": {"whatsNew": whats_new}}})
        else:
            status, r = api.call("POST", "/v1/betaBuildLocalizations", {"data": {"type": "betaBuildLocalizations",
                                 "attributes": {"locale": "en-US", "whatsNew": whats_new},
                                 "relationships": {"build": {"data": {"type": "builds", "id": build_id}}}}})
        if status is not None:
            print("What to Test set." if status in (200, 201) else f"::warning::What to Test not set ({detail(r)}); the review doesn't need it.")

    # 3. The external groups
    status, groups = api.call("GET", f"/v1/apps/{app}/betaGroups?" + q({"limit": 200}))
    external = [g for g in groups.get("data", []) if not g["attributes"].get("isInternalGroup")]
    if wanted:
        external = [g for g in external if g["attributes"].get("name") in wanted]
    if not external:
        print("::error::No external tester group to add the build to" + (f" named {', '.join(wanted)}" if wanted else "") + ".")
        return 1
    for g in external:
        name = g["attributes"].get("name")
        status, r = api.call("POST", f"/v1/betaGroups/{g['id']}/relationships/builds", {"data": [{"type": "builds", "id": build_id}]})
        if status in (200, 201, 204):
            print(f"Added to the group \"{name}\".")
        else:
            print(f"::error::Couldn't add the build to \"{name}\": {detail(r)}")
            return 1

    # 4. Beta app review
    status, sub = api.call("GET", f"/v1/builds/{build_id}/betaAppReviewSubmission")
    existing = (sub or {}).get("data")
    if existing:
        print(f"Already submitted for beta review: {existing['attributes'].get('betaReviewState')}.")
        return 0
    status, r = api.call("POST", "/v1/betaAppReviewSubmissions",
                         {"data": {"type": "betaAppReviewSubmissions", "relationships": {"build": {"data": {"type": "builds", "id": build_id}}}}})
    if status in (200, 201):
        print(f"::notice::{marketing} ({build}) submitted for beta review. Testers in {', '.join(g['attributes']['name'] for g in external)} "
              f"get it once Apple approves it (usually within a day).")
        return 0
    # Apple answers 409 when the build doesn't need its own review (a later build of an already approved version) or is in review
    if status == 409:
        print(f"::notice::Not submitted for beta review ({detail(r)}). That's expected when Apple doesn't need to review this build.")
        return 0
    print(f"::error::Beta review submission failed: {detail(r)}")
    return 1


if __name__ == "__main__":
    sys.exit(main())
