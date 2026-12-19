"""MyLaundry App Store Connect operations for the manual iOS release workflow.

Mirrors .github/mylaundry_play.py (Android). Builds happen on Xcode Cloud; this script only
talks to the App Store Connect API:

  status   Xcode Cloud runs, latest builds (TestFlight) and App Store versions + review state
  build    start an Xcode Cloud workflow (default "Release") on the branch this run is on
  submit   put a processed build on the App Store version and send it to App Review
           (release type MANUAL: an approved version waits for `release`)
  release  make an approved version ("Pending Developer Release") live on the App Store
"""
import json
import os
import re
import time
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

import jwt  # PyJWT[crypto]

HOST = "https://api.appstoreconnect.apple.com"
BUNDLE_ID = "com.dailyworks.apnalaundry"
PBXPROJ = Path("kmp/iosApp/iosApp.xcodeproj/project.pbxproj")
EDITABLE = {"PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED",
            "METADATA_REJECTED", "INVALID_BINARY"}


def token():
    now = int(time.time())
    return jwt.encode(
        {"iss": os.environ["ASC_ISSUER_ID"], "iat": now, "exp": now + 15 * 60,
         "aud": "appstoreconnect-v1"},
        os.environ["ASC_PRIVATE_KEY"].replace("\\n", "\n"),
        algorithm="ES256",
        headers={"kid": os.environ["ASC_KEY_ID"], "typ": "JWT"},
    )


def api(method, path, body=None, **query):
    url = HOST + path + ("?" + urlencode(query) if query else "")
    headers = {"Authorization": "Bearer " + token()}
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    try:
        with urlopen(Request(url, data, headers, method=method), timeout=120) as result:
            raw = result.read()
            return json.loads(raw) if raw else {}
    except HTTPError as error:
        try:
            errors = json.loads(error.read()).get("errors", [])
            why = "; ".join(f"{e.get('title', '')}: {e.get('detail', '')}" for e in errors)
        except Exception:  # noqa: BLE001 - only for the message
            why = ""
        raise SystemExit(f"App Store Connect {method} {path} failed (HTTP {error.code}) {why}") from None


def marketing_version():
    versions = set(re.findall(r"MARKETING_VERSION = ([0-9.]+);", PBXPROJ.read_text()))
    if len(versions) != 1:
        raise SystemExit(f"Expected one MARKETING_VERSION in {PBXPROJ}, found {sorted(versions)}")
    return versions.pop()


def the_app():
    apps = api("GET", "/v1/apps", **{"filter[bundleId]": BUNDLE_ID})["data"]
    if not apps:
        raise SystemExit(f"No App Store Connect app with bundle id {BUNDLE_ID}.")
    return apps[0]


def state(version):
    attrs = version["attributes"]
    return attrs.get("appVersionState") or attrs.get("appStoreState") or "UNKNOWN"


def ci_product(app_id):
    try:
        return api("GET", f"/v1/apps/{app_id}/ciProduct")["data"]
    except SystemExit as error:
        print(f"Xcode Cloud: not set up yet ({error})")
        return None


def report_ci(product):
    runs = api("GET", f"/v1/ciProducts/{product['id']}/buildRuns", limit=10,
               include="workflow,sourceBranchOrTag")
    names = {i["id"]: i["attributes"].get("name") for i in runs.get("included", [])}
    print("Xcode Cloud builds (newest first):")
    for run in sorted(runs["data"], key=lambda r: -(r["attributes"].get("number") or 0))[:8]:
        a, rel = run["attributes"], run["relationships"]
        workflow = names.get((rel.get("workflow", {}).get("data") or {}).get("id"), "?")
        ref = names.get((rel.get("sourceBranchOrTag", {}).get("data") or {}).get("id"), "?")
        commit = ((a.get("sourceCommit") or {}).get("commitSha") or "")[:7]
        print(f"  #{a.get('number')} {workflow} on {ref} {commit}: {a.get('executionProgress')}"
              f" {a.get('completionStatus') or ''} (started {a.get('startedDate') or a.get('createdDate')})")


def report(app):
    app_id = app["id"]
    print(f"App: {app['attributes'].get('name')} ({BUNDLE_ID}), repo version {marketing_version()}")
    product = ci_product(app_id)
    if product:
        report_ci(product)
    builds = api("GET", "/v1/builds", limit=8, sort="-uploadedDate", include="preReleaseVersion,buildBetaDetail",
                 **{"filter[app]": app_id})
    included = {(i["type"], i["id"]): i["attributes"] for i in builds.get("included", [])}
    print("Uploaded builds (TestFlight):")
    if not builds["data"]:
        print("  none yet")
    for build in builds["data"]:
        a, rel = build["attributes"], build["relationships"]
        pre = (rel.get("preReleaseVersion", {}).get("data") or {})
        beta = (rel.get("buildBetaDetail", {}).get("data") or {})
        version = included.get((pre.get("type"), pre.get("id")), {}).get("version", "?")
        internal = included.get((beta.get("type"), beta.get("id")), {}).get("internalBuildState", "")
        print(f"  {version} ({a.get('version')}): {a.get('processingState')}"
              f" {internal} uploaded {a.get('uploadedDate')}")
    versions = api("GET", f"/v1/apps/{app_id}/appStoreVersions", limit=5,
                   **{"filter[platform]": "IOS"})["data"]
    print("App Store versions:")
    if not versions:
        print("  none yet")
    for version in versions:
        a = version["attributes"]
        print(f"  {a.get('versionString')}: {state(version)} (release type {a.get('releaseType')})")
    return versions


def start_build(app, workflow_name, branch):
    product = ci_product(app["id"])
    if not product:
        raise SystemExit("Set up Xcode Cloud first (one time, in Xcode on a Mac).")
    workflows = api("GET", f"/v1/ciProducts/{product['id']}/workflows", limit=50)["data"]
    found = [w for w in workflows if w["attributes"].get("name") == workflow_name]
    if not found:
        names = ", ".join(w["attributes"].get("name") for w in workflows)
        raise SystemExit(f"No Xcode Cloud workflow named {workflow_name!r} (have: {names}).")
    workflow = found[0]
    repo = api("GET", f"/v1/ciWorkflows/{workflow['id']}/repository")["data"]
    refs = api("GET", f"/v1/scmRepositories/{repo['id']}/gitReferences", limit=200)["data"]
    ref = next((r for r in refs if r["attributes"].get("canonicalName") == f"refs/heads/{branch}"), None)
    if not ref:
        raise SystemExit(f"Xcode Cloud does not see branch {branch} yet.")
    run = api("POST", "/v1/ciBuildRuns", {"data": {"type": "ciBuildRuns", "relationships": {
        "workflow": {"data": {"type": "ciWorkflows", "id": workflow["id"]}},
        "sourceBranchOrTag": {"data": {"type": "scmGitReferences", "id": ref["id"]}},
    }}})["data"]
    print(f"Started Xcode Cloud {workflow_name} build #{run['attributes'].get('number')} on {branch}."
          " Check status separately.")


def pick_build(app_id, version, build_number):
    query = {"filter[app]": app_id, "filter[preReleaseVersion.version]": version,
             "filter[processingState]": "VALID", "sort": "-uploadedDate", "limit": 1}
    if build_number:
        query["filter[version]"] = build_number
    builds = api("GET", "/v1/builds", **query)["data"]
    if not builds:
        raise SystemExit(f"No processed (VALID) build of {version}"
                         f"{' (' + build_number + ')' if build_number else ''} in App Store Connect yet.")
    return builds[0]


def submit(app, build_number, whats_new):
    app_id, version = app["id"], marketing_version()
    versions = report(app)
    if any(state(v) in {"WAITING_FOR_REVIEW", "IN_REVIEW", "PENDING_DEVELOPER_RELEASE"} for v in versions):
        raise SystemExit("A version is already in review or waiting for release. Resolve it first.")
    build = pick_build(app_id, version, build_number)
    target = next((v for v in versions if v["attributes"].get("versionString") == version), None)
    editable = [v for v in versions if state(v) in EDITABLE]
    if not target and editable:
        # App Store Connect allows one editable version at a time (the app record starts with "1.0"):
        # rename it to the repo's MARKETING_VERSION instead of creating a second one.
        target = editable[0]
        api("PATCH", f"/v1/appStoreVersions/{target['id']}", {"data": {
            "type": "appStoreVersions", "id": target["id"], "attributes": {"versionString": version}}})
    if target and state(target) not in EDITABLE:
        raise SystemExit(f"Version {version} is {state(target)}; bump MARKETING_VERSION for a new release.")
    if not target:
        target = api("POST", "/v1/appStoreVersions", {"data": {
            "type": "appStoreVersions",
            "attributes": {"platform": "IOS", "versionString": version, "releaseType": "MANUAL"},
            "relationships": {"app": {"data": {"type": "apps", "id": app_id}}},
        }})["data"]
    else:
        api("PATCH", f"/v1/appStoreVersions/{target['id']}", {"data": {
            "type": "appStoreVersions", "id": target["id"], "attributes": {"releaseType": "MANUAL"}}})
    api("PATCH", f"/v1/appStoreVersions/{target['id']}/relationships/build",
        {"data": {"type": "builds", "id": build["id"]}})
    if whats_new:
        localizations = api("GET", f"/v1/appStoreVersions/{target['id']}/appStoreVersionLocalizations")["data"]
        for loc in localizations:
            api("PATCH", f"/v1/appStoreVersionLocalizations/{loc['id']}", {"data": {
                "type": "appStoreVersionLocalizations", "id": loc["id"],
                "attributes": {"whatsNew": whats_new}}})
    submission = api("POST", "/v1/reviewSubmissions", {"data": {
        "type": "reviewSubmissions", "attributes": {"platform": "IOS"},
        "relationships": {"app": {"data": {"type": "apps", "id": app_id}}}}})["data"]
    api("POST", "/v1/reviewSubmissionItems", {"data": {"type": "reviewSubmissionItems", "relationships": {
        "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": submission["id"]}},
        "appStoreVersion": {"data": {"type": "appStoreVersions", "id": target["id"]}}}}})
    api("PATCH", f"/v1/reviewSubmissions/{submission['id']}", {"data": {
        "type": "reviewSubmissions", "id": submission["id"], "attributes": {"submitted": True}}})
    print(f"Submitted {version} ({build['attributes'].get('version')}) for App Review."
          " Once approved it waits for the release operation.")


def release(app):
    versions = report(app)
    ready = [v for v in versions if state(v) == "PENDING_DEVELOPER_RELEASE"]
    if not ready:
        raise SystemExit("No approved version is waiting for release.")
    api("POST", "/v1/appStoreVersionReleaseRequests", {"data": {
        "type": "appStoreVersionReleaseRequests", "relationships": {
            "appStoreVersion": {"data": {"type": "appStoreVersions", "id": ready[0]["id"]}}}}})
    print(f"Released {ready[0]['attributes'].get('versionString')} to the App Store.")


if __name__ == "__main__":
    operation = os.environ["OPERATION"]
    app = the_app()
    if operation == "status":
        report(app)
    elif operation == "build":
        start_build(app, os.environ.get("XCODE_WORKFLOW") or "Release", os.environ["GITHUB_REF_NAME"])
    elif operation == "submit":
        submit(app, os.environ.get("BUILD_NUMBER", "").strip(), os.environ.get("WHATS_NEW", "").strip())
    elif operation == "release":
        release(app)
    else:
        raise SystemExit("Unknown operation")
