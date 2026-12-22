"""Offer one signed H723 release to the local Wi-Fi. No repository or directory access."""
from __future__ import annotations

import hashlib
import ipaddress
import socket
import socketserver
import threading
from contextlib import contextmanager
from pathlib import Path

PORT = 37231
ROOT = Path(__file__).resolve().parent
PROBE = b"H723-Remote/1?"
PRIVATE = [ipaddress.ip_network(cidr) for cidr in ("192.168.0.0/16", "172.16.0.0/12", "10.0.0.0/8")]


def lan_addresses():
    try:
        import psutil
    except ImportError:
        # Windows' hostname typically resolves to the Wi-Fi address as well.
        rows = [(addr, "255.255.255.0") for addr in socket.gethostbyname_ex(socket.gethostname())[2]]
    else:
        rows = [(a.address, a.netmask) for group in psutil.net_if_addrs().values()
                for a in group if a.family == socket.AF_INET and a.netmask]
    return [ipaddress.ip_interface(f"{addr}/{mask}") for addr, mask in rows
            if any(ipaddress.ip_address(addr) in network for network in PRIVATE)]


class Release:
    """Reload on the next request after a rebuild. Never mix two releases."""
    def __init__(self, directory):
        self.directory = directory
        self.lock = threading.Lock()
        self.current = None

    def read(self):
        with self.lock:
            info = (self.directory / "H723-Remote.info").read_bytes()
            if self.current is not None and self.current[0] == info:
                return self.current
            parts = info.split(b"\n")
            if (len(parts) != 9 or len(info) > 2048 or parts[0] != b"H723-Remote/1" or
                    parts[1] != b"cn.h723.remote" or not parts[2].isdigit() or not parts[4].isdigit()):
                raise ValueError("Invalid update manifest")
            apk = (self.directory / "H723-Remote.apk").read_bytes()
            if (not 0 < len(apk) <= 16 * 1024 * 1024 or len(apk) != int(parts[4]) or
                    hashlib.sha256(apk).hexdigest().encode() != parts[5]):
                raise ValueError("APK does not match its update manifest")
            self.current = (info, apk, parts[5], parts[3].decode("ascii"))
            return self.current


class LocalOnly:
    def verify_request(self, request, client_address):
        addr = ipaddress.ip_address(client_address[0])
        return any(addr in subnet for subnet in self.allowed)


class Announce(LocalOnly, socketserver.UDPServer):
    def finish_request(self, request, client_address):
        data, sock = request
        if data != PROBE:
            return
        try:
            sock.sendto(self.release.read()[0], client_address)
        except (OSError, ValueError):
            return


class Download(LocalOnly, socketserver.TCPServer):
    def finish_request(self, request, client_address):
        try:
            request.settimeout(2)
            with request.makefile("rb") as stream:
                query = stream.readline(96)
            info, apk, digest, _ = self.release.read()
            if query == PROBE + b"\n":
                request.sendall(info)
            elif query == b"H723-Remote/1 " + digest + b"\n":
                request.sendall(apk)
        except (OSError, ValueError):
            return


@contextmanager
def serving(release, interfaces, port=PORT):
    # Bind TCP only to explicitly selected interfaces. UDP listens for subnet broadcasts.
    import contextlib
    with contextlib.ExitStack() as ctx:
        udp_host = "127.0.0.1" if all(i.ip.is_loopback for i in interfaces) else "0.0.0.0"
        udp = ctx.enter_context(Announce((udp_host, port), socketserver.BaseRequestHandler))
        actual = udp.server_address[1]
        udp.allowed = [i.network for i in interfaces]
        servers = [udp]
        for interface in interfaces:
            server = ctx.enter_context(Download((str(interface.ip), actual), socketserver.BaseRequestHandler))
            server.allowed = [interface.network]
            servers.append(server)
        for server in servers:
            server.release = release
            thread = threading.Thread(target=server.serve_forever, args=(0.15,), daemon=True)
            thread.start()
            ctx.callback(server.shutdown)
        yield actual


def main():
    interfaces = lan_addresses()
    if not interfaces:
        raise SystemExit("请先把电脑和手机接入同一个 Wi-Fi 或手机热点。")
    release = Release(ROOT)
    version = release.read()[3]
    try:
        with serving(release, interfaces):
            print(f"舵轮遥控 {version}  ·  手机更新已开启")
            print("请在手机上打开舵轮遥控，保持蓝牙断开。")
            print("自动发现失败时，在手机上输入电脑地址。")
            for interface in interfaces:
                print(f"    {interface.ip}")
            print("只在可信网络使用。保持窗口开启可提供后续新版。关掉窗口即停止。")
            threading.Event().wait()
    except KeyboardInterrupt:
        pass
    except OSError as error:
        raise SystemExit(f"启动失败，请检查是否已打开另一个更新窗口。{error}")


if __name__ == "__main__":
    main()
