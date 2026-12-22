"""Publish the signed APK and index only. Without --publish-public, perform a local check."""
import argparse
import hashlib
import io
import os
from pathlib import Path
import subprocess
import zipfile

import requests
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding
from cryptography.hazmat.primitives.serialization.pkcs7 import load_der_pkcs7_certificates

OWNER = "ArayRavenChang"
NAME = "H723-Remote"
REPO = f"{OWNER}/{NAME}"
API = "https://api.github.com"
ROOT = Path(__file__).resolve().parent
CERT = "bb3817fa10aa7d91f1dd52d123ead47b8790a974c9ebd265cba469b5f00e212c"
APK, INDEX = "H723-Remote.apk", "H723-Remote.info"


def bundle():
    apk = (ROOT / APK).read_bytes()
    index = (ROOT / INDEX).read_bytes()
    lines = index.split(b"\n")
    if (len(lines) != 9 or lines[0] != b"H723-Remote/1" or lines[1] != b"cn.h723.remote"
            or lines[8] or len(apk) != int(lines[4]) or hashlib.sha256(apk).hexdigest() != lines[5].decode()):
        raise SystemExit("Release metadata and APK do not match")
    with zipfile.ZipFile(io.BytesIO(apk)) as archive:
        block, = [x for x in archive.namelist() if x.startswith("META-INF/") and x.endswith(".RSA")]
        cert, = load_der_pkcs7_certificates(archive.read(block))
    if cert.fingerprint(hashes.SHA256()).hex() != CERT:
        raise SystemExit("Unexpected signing certificate")
    cert.public_key().verify(bytes.fromhex(lines[7].decode()), b"\n".join(lines[:7])+b"\n",
                             padding.PKCS1v15(), hashes.SHA256())
    return "v"+lines[3].decode(), int(lines[2]), lines[6].decode(), {APK: apk, INDEX: index}


def credentials():
    token = os.environ.get("GH_TOKEN")
    if not token:
        # Use the existing Git Credential Manager account locally, never in Android or logs.
        result = subprocess.run(["git", "credential", "fill"],
            input=f"protocol=https\nhost=github.com\nusername={OWNER}\n\n",
            text=True, capture_output=True, env={**os.environ, "GIT_TERMINAL_PROMPT":"0", "GCM_INTERACTIVE":"never"})
        if result.returncode == 0:
            token = dict(x.split("=",1) for x in result.stdout.splitlines() if "=" in x).get("password")
    if not token:
        raise SystemExit("Sign in to GitHub with Git Credential Manager before publishing")
    return {"Authorization":"Bearer "+token, "Accept":"application/vnd.github+json"}


def publish(tag, code, notes, files, create=False):
    headers = credentials()

    def api(method, route, *, missing=False, upload=False, **kwargs):
        base = "https://uploads.github.com" if upload else API
        res = requests.request(method, base+route, headers={**headers, **kwargs.pop("headers",{})},
                               timeout=40, allow_redirects=False, **kwargs)
        if missing and res.status_code == 404:
            return None
        if not 200 <= res.status_code < 300:
            raise SystemExit(f"GitHub {method} {route} HTTP {res.status_code}")
        return res.json()

    if api("GET","/user")["login"].lower() != OWNER.lower():
        raise SystemExit("Not signed in to the expected account")
    path = "/repos/"+REPO
    repo = api("GET",path,missing=True)
    if not repo and create:
        repo = api("POST","/user/repos",json={"name":NAME,"private":False,"auto_init":True})
    if not repo or repo["private"] or repo["full_name"].lower()!=REPO.lower():
        raise SystemExit("Expected a dedicated public release repository, no visibility changes made")
    releases = path+"/releases"
    latest = api("GET",releases+"/latest",missing=True)
    if latest:
        if latest["tag_name"] == tag:
            raise SystemExit("Already published. Do not replace an existing version")
        old = requests.get(f"https://github.com/{REPO}/releases/download/{latest['tag_name']}/{INDEX}",timeout=30)
        old.raise_for_status()
        if int(old.content.splitlines()[2]) >= code:
            raise SystemExit("Refusing to publish an older build")
    drafts = [d for d in api("GET",releases) if d["draft"] and d["tag_name"]==tag]
    draft = drafts[0] if drafts else api("POST",releases,json={
        "tag_name":tag, "name":"舵轮遥控 "+tag, "body":notes, "draft":True, "prerelease":False})
    release = releases+"/"+str(draft["id"])
    assets = {a["name"]:a for a in draft["assets"]}
    if not assets.keys() <= files.keys():
        raise SystemExit("Unexpected files on draft")
    for name, data in files.items():
        asset = assets.get(name)
        if not asset:
            asset = api("POST",release+"/assets",upload=True,params={"name":name},data=data,
                        headers={"Content-Type":"application/octet-stream"})
        if (asset["state"]!="uploaded" or asset["size"]!=len(data)
                or asset.get("digest")!="sha256:"+hashlib.sha256(data).hexdigest()):
            raise SystemExit("Asset verification failed. Draft not published.")
    result = api("PATCH",release,json={"draft":False,"make_latest":"true","body":notes})
    print(result["html_url"])


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--publish-public",action="store_true")
    parser.add_argument("--create-repo",action="store_true",help="Initialize the dedicated public repository if absent")
    args=parser.parse_args()
    tag, code, notes, files=bundle()
    print(REPO,tag,code,[(name,len(data)) for name,data in files.items()])
    if args.publish_public:
        publish(tag,code,notes,files,args.create_repo)
    else:
        print("Local verification only. No upload.")
