#!/usr/bin/env python3
"""WOOMI FREE: sync per-device WireGuard leases on the dedicated first-device VPS."""
import base64
import fcntl
import http.client
import ipaddress
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time

HOST = "zxwdodxtyineutmmwqfo.supabase.co"
PUBLISHABLE = "sb_publishable_b07ab6_kUnR126vruzySeA_l3Qfn3IT"
WG = "woomi0"
UNIT = "wg-quick@woomi0"
SERVICE = "woomi-free.service"
CONF = Path("/etc/wireguard/woomi0.conf")
KEY = CONF.with_name("woomi-agent.key")
AGENT = Path("/usr/local/lib/woomi-free.py")
UNIT_FILE = Path("/etc/systemd/system") / SERVICE
SUBNET = ipaddress.ip_network("10.117.0.0/24")


def run(*args):
    return subprocess.check_output(args, text=True, timeout=30).strip()


def public(key):
    if len(key) != 44 or len(base64.b64decode(key, validate=True)) != 32:
        raise ValueError("Invalid peer")
    return key


def installed():
    slots = {}
    for row in run("wg", "show", WG, "allowed-ips").splitlines():
        key, routes = row.split(maxsplit=1)
        net = ipaddress.ip_network(routes)
        slot = int(net.network_address) - int(SUBNET.network_address)
        if net.prefixlen != 32 or not 2 <= slot <= 254 or slot in slots:
            raise ValueError("Unexpected peer on dedicated interface")
        slots[slot] = public(key)
    owner = slots.pop(2)
    return owner, slots


class Controller:
    def __init__(self):
        self.conn = http.client.HTTPSConnection(HOST, timeout=7)
        self.credential = KEY.read_text()
        if not re.fullmatch("[0-9a-f]{64}\\n", self.credential) or KEY.stat().st_mode & 0o077:
            raise ValueError("Check agent key and permissions")

    def sync(self, owner, have):
        server = public(run("wg", "show", WG, "public-key"))
        data = json.dumps(dict(credential=self.credential, wg_key=server,
                               owner_pub=owner, installed=have))
        self.conn.request("POST", "/rest/v1/rpc/woomi_sync", data,
                          {"apikey": PUBLISHABLE, "Content-Type": "application/json"})
        res = self.conn.getresponse()
        payload = res.read(32768)
        if res.status != 200:
            raise RuntimeError("WOOMI sync HTTP " + str(res.status))
        desired = {}
        seen = {owner, server}
        for slot, (key, expiry) in json.loads(payload).items():
            slot = int(slot)
            if not 3 <= slot <= 254 or key in seen or not isinstance(expiry, int):
                raise ValueError("Unexpected peer lease")
            seen.add(public(key))
            desired[slot] = (key, expiry)
        return desired


def reconcile(have, leases):
    want = {slot: key for slot, (key, expiry) in leases.items() if expiry > time.time()}
    if want == have:
        return False
    args = ["wg", "set", WG]
    for slot, key in have.items():
        if want.get(slot) != key:
            args += ["peer", key, "remove"]
    for slot, key in want.items():
        if have.get(slot) != key:
            args += ["peer", key, "allowed-ips", str(SUBNET[slot]) + "/32"]
    run(*args)
    return True


def serve():
    api = Controller()
    leases = {}
    failures = 0
    while True:
        owner, have = installed()
        try:
            leases = api.sync(owner, have)
            failures = 0
        except Exception as exc:
            api.conn.close()
            failures += 1
            if failures == 1 or failures % 30 == 0:
                print("Sync unavailable:", type(exc).__name__, flush=True)
        # A short control-plane outage does not disconnect valid clients.
        changed = reconcile(have, leases)
        if not changed:
            time.sleep(3 if not failures else min(30, failures * 4))


def upgrade(raw):
    if raw.count("[Peer]") != 1 or "woomi0-first" not in raw or "AllowedIPs = 10.117.0.2/32" not in raw:
        raise ValueError("Expected the unmodified WOOMI first-device setup")
    # Keep the owner's cryptokey route /32. Only expand the forwarding and NAT hooks.
    lines = raw.splitlines(keepends=True)
    for i, line in enumerate(lines):
        if line.startswith(("PostUp = iptables ", "PostDown = iptables ")):
            lines[i] = line.replace("10.117.0.2/32", "10.117.0.0/24")
    updated = "".join(lines)
    if updated.count("10.117.0.0/24") != 6:
        raise ValueError("Unexpected firewall configuration")
    return updated


def atomic(path, content, mode=0o600):
    temp = path.with_suffix(".woomi-new")
    with temp.open("x") as stream:
        os.fchmod(stream.fileno(), mode)
        stream.write(content)
    temp.replace(path)


def install():
    if os.geteuid() != 0:
        sys.exit("Run as root")
    lock = open("/run/woomi-install.lock", "w")
    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    if "src 2.26.87.140 " not in run("ip", "-4", "route", "get", "1.1.1.1") + " ":
        sys.exit("Wrong VPS")
    old = CONF.read_text()
    new = upgrade(old)
    api = Controller()
    owner, have = installed()
    if have and not UNIT_FILE.exists():
        sys.exit("Unexpected extra peers. Nothing changed.")
    if new != old:
        backup = CONF.with_name("woomi0.before-free")
        if not backup.exists():
            atomic(backup, old)
        run("systemctl", "stop", UNIT)
        try:
            atomic(CONF, new)
            run("systemctl", "start", UNIT)
        except Exception:
            atomic(CONF, old)
            run("systemctl", "start", UNIT)
            raise
    if run("sysctl", "-n", "net.ipv4.ip_forward") != "1":
        sys.exit("IPv4 forwarding is off")
    api.sync(*installed())
    api.conn.close()
    AGENT.parent.mkdir(exist_ok=True, parents=True)
    atomic(AGENT, Path(__file__).read_text())
    atomic(UNIT_FILE, """[Unit]
Description=WOOMI FREE peer updates
After=network-online.target wg-quick@woomi0.service
Requires=wg-quick@woomi0.service
PartOf=wg-quick@woomi0.service
[Service]
ExecStart=/usr/bin/python3 -I /usr/local/lib/woomi-free.py serve
Restart=always
RestartSec=5
NoNewPrivileges=yes
ProtectSystem=strict
ProtectHome=yes
PrivateTmp=yes
ProtectKernelTunables=yes
CapabilityBoundingSet=CAP_NET_ADMIN
RestrictAddressFamilies=AF_INET AF_INET6 AF_NETLINK AF_UNIX
UMask=0077
[Install]
WantedBy=multi-user.target
""", 0o644)
    run("systemctl", "daemon-reload")
    run("systemctl", "enable", SERVICE)
    run("systemctl", "restart", SERVICE)
    time.sleep(2)
    run("systemctl", "is-active", SERVICE)
    print("WOOMI FREE ready")


if __name__ == "__main__":
    os.umask(0o077)
    if sys.argv[1:] == ["serve"]:
        serve()
    elif sys.argv[1:] == ["install"]:
        install()
    else:
        sys.exit("Specify install or serve")
