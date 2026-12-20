#!/bin/bash
# Regenerates patches/*.patch from the edits in netbird_src against the
# pristine netbird_orig (both are extracted by build.sh from the pinned
# NetBird release; netbird_orig is kept only for this). Each patch lists its
# files; a file NetBird does not have is created by the patch.
#
# Headers carry fixed labels, no timestamps, so regenerating an unchanged
# patch changes nothing.
set -e
cd "$(dirname "$0")/.."
[ -d netbird_orig ] && [ -d netbird_src ] || { echo "netbird_orig and netbird_src are needed: run build.sh first" >&2; exit 1; }
find netbird_src \( -name "*.orig" -o -name "*.rej" \) -delete 2>/dev/null || true

make_patch() {
    local out="patches/$1"; shift
    : > "$out"
    for f in "$@"; do
        diff -uN --label "netbird_orig/$f" --label "netbird_src/$f" "netbird_orig/$f" "netbird_src/$f" >> "$out" || true
    done
    if [ ! -s "$out" ]; then
        echo "❌ $out came out empty: its files are unchanged" >&2
        exit 1
    fi
    echo "-> $out"
}

# The SOCKS5 proxy of netstack mode, made fit for an Android app: a password,
# NetBird names resolvable through it, the internet reached directly when no
# peer carries the destination (falling back over a name's other addresses),
# a DNS proxy beside it, both kept for the daemon's life and lent to
# whichever engine runs (front.go), the resolver of the app's VPN mode
# answered inside the proxy (tundns.go), and the DNS table the peer got,
# for the app to show (dnstable.go).
make_patch 01-socks5-birdsocks.patch \
    client/iface/netstack/env.go \
    client/iface/netstack/proxy.go \
    client/iface/netstack/proxy_test.go \
    client/iface/netstack/connect.go \
    client/iface/netstack/tun.go \
    client/iface/netstack/dialer.go \
    client/iface/netstack/route.go \
    client/iface/netstack/route_test.go \
    client/iface/netstack/dnsproxy.go \
    client/iface/netstack/dnsproxy_test.go \
    client/iface/netstack/tundns.go \
    client/iface/netstack/tundns_test.go \
    client/iface/netstack/associate.go \
    client/iface/netstack/associate_test.go \
    client/iface/netstack/searchdomains.go \
    client/iface/netstack/searchdomains_test.go \
    client/iface/netstack/fallback.go \
    client/iface/netstack/fallback_test.go \
    client/iface/netstack/front.go \
    client/iface/netstack/front_test.go \
    client/iface/netstack/dnstable.go \
    client/iface/netstack/dnstable_test.go \
    client/iface/device/device_netstack.go

# The device as the dashboard shows it: Android, its version and model, which
# a Linux binary cannot find on its own (no os-release, no DMI).
make_patch 02-android-system-info.patch \
    client/system/info_linux.go

# Interfaces inside an Android app: from Android 11 an app may not bind a
# netlink route socket or ask it for links, so net.Interfaces fails and ICE
# has no candidates. A copy of wlynxg/anet does it the allowed way.
make_patch 03-android-interfaces.patch \
    client/internal/anet/interface_linux.go \
    client/internal/anet/netlink_linux.go \
    client/internal/anet/api_level_linux.go \
    client/internal/anet/anet_other.go \
    client/internal/anet/anet_linux_test.go \
    client/internal/anet/LICENSE \
    client/internal/stdnet/discover_pion.go \
    client/firewall/uspfilter/localip.go \
    client/system/network_addr.go

# Network events in the daemon: NetBird's mobile bindings report network
# switches to the client, the daemon had no way to receive them, and netstack
# mode runs no monitor. The app signals birdsocksd, which calls these.
make_patch 04-daemon-network-events.patch \
    client/server/server.go

# The engine's Android-side hooks: its interface prefixes listed through anet
# (patch 03's package), and its search domains handed to the proxies, which
# expand short names themselves — netstack mode has no system resolver —
# with the domains they must never send to a public resolver.
make_patch 05-engine-android-hooks.patch \
    client/internal/engine.go \
    client/internal/dns/birdsocks.go

# Connecting fast and keeping the connections: no kernel-WireGuard probe in
# netstack mode (on Android it closed Signal's or the relay's socket from a
# GC finalizer), a connection attempt cut after 10 s, not 20, and a Signal
# stream left unanswered after 6 s, not 10, dropped with its transport, so
# the retry dials anew instead of opening another stream on the silent one.
# client/grpc/dialer_generic.go also routes its dials through patch 08's
# control proxy; the file can sit in one patch only.
make_patch 06-connect-faster.patch \
    client/internal/connect.go \
    client/grpc/dialer.go \
    client/grpc/dialer_generic.go \
    shared/signal/client/grpc.go \
    shared/signal/client/registration_redial_test.go

# Peers reaching the phone's own services: with netstack local forwarding on
# (InboundAccess), a connection to the device's NetBird address goes on to
# 127.0.0.1 at the same port — except the app's own proxies, which would
# otherwise give every peer the ACLs let in a free exit through the phone.
# The forwarder also takes another sink for its answers and another dialer,
# so patch 09's VPN mode ends the apps' direct traffic in one (NewDirect),
# which skips upstream's routed-back-into-the-overlay check: its dials leave
# from the daemon, outside the VPN. On Android ping runs by its path, as
# searching PATH trips the seccomp filter.
make_patch 07-inbound-forwarding.patch \
    client/firewall/uspfilter/forwarder/birdsocks.go \
    client/firewall/uspfilter/forwarder/birdsocks_test.go \
    client/firewall/uspfilter/forwarder/birdsocks_vpn.go \
    client/firewall/uspfilter/forwarder/forwarder.go \
    client/firewall/uspfilter/forwarder/endpoint.go \
    client/firewall/uspfilter/forwarder/icmp.go \
    client/firewall/uspfilter/forwarder/tcp.go \
    client/firewall/uspfilter/forwarder/udp.go

# The control plane through a proxy: management, signal, the relay's
# WebSocket and the daemon's HTTP requests take the SOCKS5 or HTTP proxy the
# app names (another proxy, or its own ByeDPI against DPI), since gRPC
# knows only HTTP CONNECT and the relay's transport ignores HTTPS_PROXY.
make_patch 08-control-proxy.patch \
    client/net/birdsocks_ctlproxy.go \
    client/net/birdsocks_ctlproxy_test.go \
    shared/relay/client/dialer/ws/ws.go

# The app's VPN on the device's NetBird address, beside the netstack: the
# app hands the interface over a unix socket, apps' packets to peers go to
# WireGuard as they are, the rest ends in patch 07's forwarder, and peers
# reach the phone's apps with their own address. uspfilter stops sending
# local traffic to 127.0.0.1 while the VPN is attached. The device wraps
# its netstack in patch 01's device_netstack.go (WrapForVPN).
make_patch 09-native-vpn.patch \
    client/iface/netstack/vpn.go \
    client/iface/netstack/vpn_split.go \
    client/iface/netstack/vpn_other.go \
    client/iface/netstack/vpn_test.go \
    client/firewall/uspfilter/filter.go
