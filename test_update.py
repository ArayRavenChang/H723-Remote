"""End-to-end updater regression. Loopback only, independent of Windows firewall rules."""
from pathlib import Path
import ipaddress
import socket
import subprocess

from update_server import Release, serving


def test_download(java, classes, key, work):
    folder = work / "test-update"
    folder.mkdir()
    info = (work / "signed.info").read_bytes()
    apk = (work / "signed.apk").read_bytes()
    index = folder / "H723-Remote.info"
    image = folder / "H723-Remote.apk"
    index.write_bytes(info)
    image.write_bytes(apk)
    release = Release(folder)
    with serving(release, [ipaddress.ip_interface("127.0.0.1/32")], port=0) as port:
        subprocess.run([java, "-cp", classes, "cn.h723.remote.UpdateLinkTest", key, str(port),
                        folder / "downloaded.apk", image], check=True, timeout=15)
        for command in (b"GET / HTTP/1.0\n", b"H723-Remote/1 " + b"0" * 64 + b"\n"):
            with socket.create_connection(("127.0.0.1", port), timeout=2) as conn:
                conn.sendall(command)
                assert not conn.recv(1), "unknown file or stale hash served"
        image.write_bytes(apk[:-1])
        index.write_bytes(info[:-2] + b"00\n")
        with socket.create_connection(("127.0.0.1", port), timeout=2) as conn:
            conn.sendall(b"H723-Remote/1?\n")
            assert not conn.recv(1), "mixed release advertised"
    print("PASS no server directory access, stale downloads or mixed releases")
