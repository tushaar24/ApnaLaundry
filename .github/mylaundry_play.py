"""MyLaundry Play Console operations for the manual release workflow."""
import json
import os
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

HOST = "https://androidpublisher.googleapis.com"
APP = "/androidpublisher/v3/applications/com.dailyworks.apnalaundry"


def request(method, path, body=None, upload=False):
    headers = {"Authorization": "Bearer " + os.environ["PLAY_TOKEN"]}
    if upload:
        headers["Content-Type"] = "application/octet-stream"
    elif body is not None:
        headers["Content-Type"] = "application/json"
        body = json.dumps(body).encode()
    url = HOST + ("/upload" if upload else "") + APP + path
    try:
        with urlopen(Request(url, body, headers, method=method), timeout=300) as result:
            return json.loads(result.read() or b"{}")
    except HTTPError as error:
        # Keep private Play responses out of public workflow logs.
        raise SystemExit(f"Play API {method} {path.split('?')[0]} failed (HTTP {error.code})") from None


def report(track):
    releases = request("GET", f"/tracks/{track}/releases").get("releases", [])
    if not releases:
        print(f"{track}: no current releases returned")
    for release in releases:
        codes = [str(int(item["versionCode"])) for item in release.get("activeArtifacts", [])]
        state = release.get("releaseLifecycleState", "UNKNOWN")
        print(f"{track} version codes {', '.join(codes) or 'unknown'}: {state}")
    return releases


def publish(track, operation):
    releases = report(track)
    if any(item.get("releaseLifecycleState") != "RELEASE_LIFECYCLE_STATE_PUBLISHED"
           for item in releases):
        raise SystemExit("Resolve pending changes on this track first.")
    edit = "/edits/" + request("POST", "/edits", {})["id"]
    committing = False
    try:
        track_path = f"{edit}/tracks/{track}"
        current = request("GET", track_path)
        if any(item.get("status") != "completed" for item in current.get("releases", [])):
            raise SystemExit("Existing draft or partial rollout requires review.")
        bundle = Path(os.environ["RUNNER_TEMP"], "signed.aab").read_bytes()
        uploaded = request("POST", edit + "/bundles?uploadType=media", bundle, upload=True)
        code = str(int(uploaded["versionCode"]))
        status = "draft" if operation == "draft" else "completed"
        release = {"versionCodes": [code], "status": status}
        request("PUT", track_path, {"track": track, "releases": [release]})
        request("POST", edit + ":validate")
        committing = True
        request("POST", edit + ":commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW")
        print(f"Committed {operation} for {track} version {code}. Check status separately.")
    finally:
        if not committing:
            request("DELETE", edit)


if __name__ == "__main__":
    operation = os.environ["OPERATION"]
    track = os.environ["TRACK"]
    if operation == "status":
        report(track)
    elif operation in ("draft", "release"):
        publish(track, operation)
    else:
        raise SystemExit("Unknown operation")
