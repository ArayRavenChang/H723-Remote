"""Build and sign the Android controller and its update manifest with SDK 35 build-tools and a JDK."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile
import xml.etree.ElementTree as ET

from test_update import test_download
import runpy

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--release", metavar="NOTES", help="Build the next app version with a one-line change note")
args = parser.parse_args()
ROOT = Path(__file__).resolve().parent
local = Path(os.environ.get("LOCALAPPDATA", Path.home()))
sdk = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or local / "H723-build/android-sdk")
tools = sdk / "build-tools/35.0.0"
android = sdk / "platforms/android-35/android.jar"
suffix = ".exe" if os.name == "nt" else ""
jdk = os.environ.get("JAVA_HOME")
java_bin = Path(jdk) / "bin" if jdk else Path(shutil.which("javac") or
    "C:/Program Files/STMicroelectronics/STM32Cube/STM32CubeMX/jre/bin/javac.exe").parent

def java_tool(name):
    return java_bin / (name + suffix)

def run(*args):
    subprocess.run([str(a) for a in args], check=True)

def android_tool(name):
    return tools / (name + suffix)

if not android.is_file() or not android_tool("aapt2").is_file() or not java_tool("javac").is_file():
    raise SystemExit("Set ANDROID_HOME (platforms/android-35, build-tools/35.0.0) and JAVA_HOME (JDK 17+).")

ns = "{http://schemas.android.com/apk/res/android}"
def prepare_manifest(work):
    source = ROOT / "AndroidManifest.xml"
    content = source.read_text(encoding="utf-8")
    notes = (ROOT / "release-notes.txt").read_text(encoding="utf-8").strip()
    if args.release is not None:
        notes = args.release.strip()
        if not notes or len(notes.splitlines()) != 1 or len(notes) > 300:
            parser.error("Use one line of release notes, 1 to 300 characters")
        attrs = ET.fromstring(content).attrib
        code, name = attrs[ns+"versionCode"], attrs[ns+"versionName"]
        prefix, _, patch = name.rpartition(".")
        next_name = f"{prefix}.{int(patch)+1}"
        next_code = int(code)+1
        content = content.replace(f'android:versionName="{name}"', f'android:versionName="{next_name}"')
        content = content.replace(f'android:versionCode="{code}"', f'android:versionCode="{next_code}"')
        attrs = ET.fromstring(content).attrib
        if attrs[ns+"versionName"] != next_name or int(attrs[ns+"versionCode"]) != next_code:
            raise SystemExit("Version fields could not be incremented")
        print(f"Preparing {next_name} ({next_code})")
    (work / "AndroidManifest.xml").write_text(content, encoding="utf-8", newline="\n")
    (work / "release-notes.txt").write_text(notes+"\n", encoding="utf-8", newline="\n")


with tempfile.TemporaryDirectory(prefix="h723_apk_") as temp:
    work = Path(temp)
    classes = work / "classes"
    classes.mkdir()
    sources = sorted((ROOT / "src").rglob("*.java"))
    run(java_tool("javac"), "-encoding", "UTF-8", "--release", "8", "-classpath", android, "-d", classes, *sources)
    with zipfile.ZipFile(work / "app.jar", "w") as jar:
        for item in sorted(classes.rglob("*.class")):
            jar.write(item, item.relative_to(classes).as_posix())
    if (ROOT / "test/WireTest.java").is_file():
        run(java_tool("javac"), "-encoding", "UTF-8", "--release", "8", "-cp", classes, "-d", classes, ROOT / "test/WireTest.java")
        run(java_tool("java"), "-cp", classes, "cn.h723.remote.WireTest")
    runpy.run_path(str(ROOT / "test/gatt_test.py"))["test"](java_bin, ROOT, work)
    run(java_tool("java"), "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8", "--min-api", "23",
        "--lib", android, "--output", work, work / "app.jar")
    # Windows aapt2 cannot open absolute source paths with Chinese directory names.
    shutil.copytree(ROOT / "res", work / "res")
    prepare_manifest(work)
    run(android_tool("aapt2"), "compile", "--dir", work / "res", "-o", work / "res.zip")
    run(android_tool("aapt2"), "link", "-I", android, "--manifest", work / "AndroidManifest.xml",
        "-o", work / "base.apk", work / "res.zip")
    with zipfile.ZipFile(work / "base.apk", "a") as apk:
        # Use the same fixed timestamp as aapt2. A wall-clock timestamp here
        # would change the signed release digest on a clean rebuild.
        apk.writestr(zipfile.ZipInfo("classes.dex"), (work / "classes.dex").read_bytes(),
                     compress_type=zipfile.ZIP_DEFLATED)
    run(android_tool("zipalign"), "-f", "4", work / "base.apk", work / "aligned.apk")
    key = Path.home() / ".android/debug.keystore"
    if not key.is_file():
        raise SystemExit("Restore the original H723 signing key. A newly generated key cannot update installed copies.")
    signer = [java_tool("java"), "-jar", tools / "lib/apksigner.jar"]
    run(*signer, "sign", "--ks", key, "--ks-key-alias", "androiddebugkey", "--ks-pass", "pass:android",
        "--v4-signing-enabled", "false", "--out", work / "signed.apk", work / "aligned.apk")
    run(*signer, "verify", "--verbose", work / "signed.apk")
    run(android_tool("zipalign"), "-c", "4", work / "signed.apk")
    manifest = ET.parse(work / "AndroidManifest.xml").getroot()
    if manifest.attrib["package"] != "cn.h723.remote":
        raise SystemExit("Application ID changed")
    run(java_tool("javac"), "-encoding", "UTF-8", "-cp", classes, "-d", classes,
        ROOT / "tools/SignRelease.java", ROOT / "test/UpdateTest.java", ROOT / "test/UpdateLinkTest.java")
    run(java_tool("java"), "-cp", classes, "cn.h723.remote.SignRelease", key, work / "signed.apk",
        work / "release-notes.txt", manifest.attrib[ns+"versionCode"], manifest.attrib[ns+"versionName"],
        work / "signed.info")
    run(java_tool("java"), "-cp", classes, "cn.h723.remote.UpdateTest", key, work / "signed.info", work / "signed.apk")
    test_download(java_tool("java"), classes, key, work)
    # The server checks the APK digest before advertising. Replace the index last.
    outputs = [("signed.apk", "H723-Remote.apk"), ("signed.info", "H723-Remote.info")]
    if args.release is not None:
        outputs[:0] = [(name, name) for name in ("AndroidManifest.xml", "release-notes.txt")]
    for source, name in outputs:
        dest = ROOT / name
        with tempfile.NamedTemporaryFile(dir=ROOT, delete=False) as pending:
            pending.write((work / source).read_bytes())
        os.replace(pending.name, dest)
        print(dest)
