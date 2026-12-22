#!/usr/bin/env bash
# Run manually as root on a new, dedicated Ubuntu 24.04 VPS.
# Creates one private test profile. Never publish the .conf or reuse it on another device.
set -euo pipefail
umask 022
export LC_ALL=C
die() { echo "$*" >&2; exit 1; }
[[ $EUID == 0 ]] || die "Run as root."
. /etc/os-release
[[ $ID == ubuntu && $VERSION_ID == 24.04 ]] || die "Expected Ubuntu 24.04."
conf=/etc/wireguard/woomi0.conf
client=/root/woomi-free-01.conf
unit=wg-quick@woomi0
exec 9>/run/woomi-install.lock
flock -n 9 || die "Another setup is running."
if [[ -s $conf && -s $client ]] && systemctl is-active --quiet "$unit"; then
    echo "Already running. Use SFTP to download $client"
    exit 0
fi
[[ ! -e $conf && ! -e $client ]] || die "Existing configuration found. Nothing overwritten."
[[ ! -e /var/run/docker.sock ]] || die "Use a fresh VPS without other network services."
if ip link show woomi0 >/dev/null 2>&1 || [[ -n $(ss -Huln 'sport = :51820') ]]; then
    die "woomi0 or UDP 51820 already in use."
fi
route=$(ip -4 route get 1.1.1.1)
wan=$(awk 'NR==1{for(i=1;i<NF;i++) if($i=="dev")print $(i+1)}' <<<"$route")
addr=$(awk 'NR==1{for(i=1;i<NF;i++) if($i=="src")print $(i+1)}' <<<"$route")
[[ $wan =~ ^[a-zA-Z0-9_.-]+$ ]] || die "Unknown network interface."
python3 - "$addr" <<'PY'
import ipaddress, json, subprocess, sys
if not ipaddress.IPv4Address(sys.argv[1]).is_global:
    sys.exit('Direct public IPv4 is required.')
for route in json.loads(subprocess.check_output(['ip','-j','-4','route','show'])):
    net = route.get('dst','default')
    if net != 'default' and ipaddress.ip_network('10.117.0.0/24').overlaps(ipaddress.ip_network(net,strict=False)):
        sys.exit('Tunnel subnet already routed.')
PY
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq --no-install-recommends wireguard-tools iptables
[[ -z $(wg show interfaces) ]] || die "Another WireGuard interface exists."
[[ $(sysctl -n net.ipv4.ip_forward) == 0 ]] || die "Forwarding already enabled. Check existing routing first."
umask 077
install -d -m 700 /etc/wireguard
work=$(mktemp -d /etc/wireguard/.first.XXXXXX)
cleanup() { rm -rf -- "$work"; }
trap cleanup EXIT
wg genkey > "$work/server"
wg genkey > "$work/phone"
wg pubkey < "$work/server" > "$work/server.pub"
wg pubkey < "$work/phone" > "$work/phone.pub"
# Only this peer may reach the public internet. Never expose SSH, LAN or cloud metadata through the tunnel.
{
    echo '[Interface]'
    echo 'Address = 10.117.0.1/24'
    echo 'ListenPort = 51820'
    echo 'MTU = 1380'
    printf 'PrivateKey = '; cat "$work/server"
    rules=(
        "INPUT -i $wan -p udp --dport 51820 -j ACCEPT"
        "INPUT -i %i -j DROP"
        "FORWARD -i %i -j DROP"
        "FORWARD -o %i -j DROP"
        "FORWARD -i %i -s 10.117.0.2/32 -o $wan -j ACCEPT"
        "FORWARD -i $wan -o %i -d 10.117.0.2/32 -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT"
        "FORWARD -i %i -p tcp -m multiport --dports 25,465,587 -j DROP"
    )
    for net in 0.0.0.0/8 10.0.0.0/8 100.64.0.0/10 127.0.0.0/8 169.254.0.0/16 172.16.0.0/12 192.168.0.0/16 198.18.0.0/15 224.0.0.0/3; do
        rules+=("FORWARD -i %i -d $net -j DROP")
    done
    for i in "${!rules[@]}"; do
        rules[i]=${rules[i]/ -j / -m comment --comment woomi0-first -j }
    done
    for rule in "${rules[@]}"; do
        echo "PostUp = iptables -w -I $rule"
    done
    nat="POSTROUTING -s 10.117.0.2/32 -o $wan -m comment --comment woomi0-first -j MASQUERADE"
    echo "PostUp = iptables -w -t nat -A $nat"
    echo 'PostUp = sysctl -q -w net.ipv4.ip_forward=1'
    echo 'PreDown = sysctl -q -w net.ipv4.ip_forward=0'
    echo "PostDown = iptables -w -t nat -D $nat || true"
    for rule in "${rules[@]}"; do
        echo "PostDown = iptables -w -D $rule || true"
    done
    echo '[Peer]'
    printf 'PublicKey = '; cat "$work/phone.pub"
    echo 'AllowedIPs = 10.117.0.2/32'
} > "$work/woomi0.conf"
{
    echo '[Interface]'
    printf 'PrivateKey = '; cat "$work/phone"
    echo 'Address = 10.117.0.2/32'
    echo 'DNS = 1.1.1.1, 1.0.0.1'
    echo 'MTU = 1380'
    echo '[Peer]'
    printf 'PublicKey = '; cat "$work/server.pub"
    echo "Endpoint = $addr:51820"
    echo 'AllowedIPs = 0.0.0.0/0, ::/0'
    echo 'PersistentKeepalive = 25'
} > "$work/phone.conf"
install -m 600 "$work/woomi0.conf" "$conf"
install -m 600 "$work/phone.conf" "$client"
if ! systemctl start "$unit"; then
    # wg-quick removes the device on a hook failure, but leaves any earlier rules.
    if ! ip link show woomi0 >/dev/null 2>&1; then
        while IFS= read -r hook; do
            read -r -a args <<< "${hook//%i/woomi0}"
            iptables -w "${args[@]}" 2>/dev/null || true
        done < <(sed -n 's/^PostDown = iptables -w \(.*\) || true$/\1/p' "$conf")
        rm -f -- "$client" "$conf"
    fi
    die "Failed to start WireGuard. Check journalctl -u $unit --no-pager -n 20."
fi
systemctl enable "$unit"
systemctl is-active --quiet "$unit"
[[ $(wg show woomi0 peers) == "$(cat "$work/phone.pub")" ]] || die "Peer check failed."
echo "WOOMI ready on UDP 51820. Download $client via SFTP. Keep it private."
