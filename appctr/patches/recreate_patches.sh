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

# Patches 04 and 05 already edit the engine and daemon API. Rebuild that
# baseline in isolation so the Rosenpass delta applies *after* them. Preserve
# the original hunks for those shared files when regenerating 04 and 05.
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
for file in client/proto/{daemon.proto,daemon.pb.go} client/internal/engine.go; do
    mkdir -p "$stage/$(dirname "$file")"
    cp "netbird_orig/$file" "$stage/$file"
done
for base in patches/04-daemon-network-events.patch patches/05-engine-android-hooks.patch; do
    awk '/^--- netbird_orig\// {keep=($2 ~ /\/(daemon.proto|daemon.pb.go|engine.go)$/)} keep' "$base" |
        patch --silent -p1 --batch -F0 -d "$stage"
done
# prepare.sh adds this local replacement after the pinned patches apply.
awk '/^replace cunicu[.]li\/go-rosenpass => [.][.]\/rosenpass_src$/ {exit}
     {if(NR>1) print prev; prev=$0}
     END {if(prev!="") print prev}' netbird_src/go.mod > "$stage/go.mod"

# Keep the optional guard isolated from the patches it builds upon.
# Reconstruct the state of shared files just before patch 15.
guard_files=(
    client/internal/engine_rosenpass_netstack_test.go
    client/internal/rosenpass/guard.go
    client/internal/rosenpass/guard_test.go
    client/iface/netstack/vpn_guard_test.go
    client/iface/netstack/dnsproxy.go
    client/iface/netstack/dns_guard_test.go
    client/internal/engine.go
    client/internal/connect.go
    client/internal/profilemanager/config.go
    client/internal/profilemanager/birdsocks_guard_test.go
    client/internal/peer/conn.go
    client/internal/peer/conn_rosenpass_test.go
    client/internal/peer/worker_relay.go
    client/internal/rosenpass/manager_reconnect_test.go
    client/internal/peer/status.go
    client/internal/peer/birdsocks_guard_test.go
    client/internal/rosenpass/manager.go
    client/internal/rosenpass/netbird_handler.go
    client/iface/netstack/vpn_split.go
    client/iface/netstack/vpn_other.go
    client/status/status.go
    client/server/server.go
    client/proto/daemon.proto
    client/proto/daemon.pb.go
)
# Reconstruct just the shared files, keeping each earlier patch independent.
baseline() {
    local dir=$1 list=$2 file base
    shift 2
    while read -r file; do
        mkdir -p "$dir/$(dirname "$file")"
        if [[ -f netbird_orig/$file ]]; then cp "netbird_orig/$file" "$dir/$file"; fi
    done < "$list"
    for base in "$@"; do
        awk 'NR==FNR {files["netbird_orig/" $0]=1; next}
             /^--- netbird_orig\// {keep=($2 in files)} keep' "$list" "$base" > "$stage/hunks"
        if [[ -s "$stage/hunks" ]]; then patch --silent -p1 --batch -F0 -d "$dir" < "$stage/hunks"; fi
    done
}
guard_base="$stage/pre-guard"
printf '%s\n' "${guard_files[@]}" > "$stage/guard-files"
baseline "$guard_base" "$stage/guard-files" patches/{0[1-9],1[0-4]}-*.patch

dns_base="$stage/pre-exit-dns"
printf '%s\n' client/iface/netstack/{dnsproxy,front,proxy_policy,route}.go > "$stage/dns-files"
baseline "$dns_base" "$stage/dns-files" patches/{0[1-9],1[0-7]}-*.patch

make_patch() {
    local out="patches/$1"; shift
    : > "$out"
    for f in "$@"; do
        local before="netbird_orig/$f" after="netbird_src/$f"
        if [[ -f "$stage/$f" ]]; then
            if [[ "$out" == patches/13-* || "$out" == patches/14-* ]]; then before="$stage/$f"; else after="$stage/$f"; fi
        fi
        if [[ "$out" == patches/15-* ]]; then
            before="$guard_base/$f"
            after="netbird_src/$f"
        elif [[ "$after" == netbird_src/* && -f "$guard_base/$f" ]]; then
            after="$guard_base/$f"
        fi
        if [[ "$out" == patches/18-* && -f "$dns_base/$f" ]]; then
            before="$dns_base/$f"
            after="netbird_src/$f"
        elif [[ "$after" == netbird_src/* && -f "$dns_base/$f" ]]; then
            after="$dns_base/$f"
        fi
        diff -uN --label "netbird_orig/$f" --label "netbird_src/$f" "$before" "$after" >> "$out" || [[ $? == 1 ]]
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
    client/iface/netstack/monitor.go \
    client/iface/netstack/monitor_test.go \
    client/iface/netstack/inspect_linux.go \
    client/iface/netstack/inspect_linux_test.go \
    client/iface/netstack/exit_check_linux.go \
    client/iface/netstack/exit_check_linux_test.go \
    client/iface/netstack/proxy_policy.go \
    client/iface/netstack/proxy_policy_test.go \
    client/iface/netstack/http_connect.go \
    client/iface/netstack/proxy_soak_test.go \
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
# ListNetworks also reports every candidate peer for exit-node selection.
# Regenerate daemon.pb.go with protoc 33.1 and protoc-gen-go 1.36.6.
make_patch 04-daemon-network-events.patch \
    client/server/server.go \
    client/server/network.go \
    client/proto/daemon.proto \
    client/proto/daemon.pb.go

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

# Avoid unavailable Android kernel probes and keep sensitive data out of logs.
make_patch 10-android-diagnostics.patch \
    client/internal/stdnet/wgdetector.go \
    client/internal/ipcauth/authz_gate.go \
    client/server/debug.go

# Keep the daemon and bridge on the networking dependencies used by TailSocks.
make_patch 11-network-dependencies.patch go.mod go.sum

# Validate peer keys through the error-returning API before NaCl precomputation.
make_patch 12-netbird-box-compat.patch encryption/encryption.go encryption/loworder_test.go

# Android overlay transport and engine lifecycle. The dependency itself is
# patched separately in appctr/rosenpass. Regenerate protobufs as in patch 04.
make_patch 13-rosenpass-netstack.patch \
    client/internal/engine.go \
    client/internal/engine_rosenpass_netstack_test.go \
    client/internal/rosenpass/manager.go \
    client/internal/rosenpass/manager_netstack_test.go

make_patch 14-rosenpass-status.patch \
    client/internal/rosenpass/netbird_handler.go \
    client/internal/rosenpass/birdsocks_status.go \
    client/internal/rosenpass/birdsocks_status_test.go \
    client/internal/peer/birdsocks_rosenpass.go \
    client/internal/peer/birdsocks_rosenpass_test.go \
    client/internal/peer/status.go \
    client/status/status.go \
    client/proto/daemon.proto \
    client/proto/daemon.pb.go

make_patch 15-rosenpass-guard.patch "${guard_files[@]}"

# The embedded client is updated with the APK.
make_patch 16-disable-version-fetch.patch \
    version/update.go \
    version/update_test.go \
    version/birdsocks_no_updater_test.go

# The Linux daemon runs on Android, where cloud instance detection is irrelevant.
make_patch 17-local-system-info.patch \
    client/system/static_info_update.go \
    client/system/birdsocks_metadata_linux_test.go

make_patch 18-exit-dns.patch \
    client/iface/netstack/dns_route.go \
    client/iface/netstack/dns_route_test.go \
    client/iface/netstack/dnsproxy.go \
    client/iface/netstack/front.go \
    client/iface/netstack/proxy_policy.go \
    client/iface/netstack/route.go \
    client/internal/dns/server.go \
    client/internal/dns/local/local.go \
    client/internal/dns/local/local_test.go \
    client/internal/dns/upstream_general.go \
    client/internal/dns/birdsocks_dns_linux_test.go

make_patch 19-exit-monitor.patch \
    client/iface/netstack/exit_monitor_linux.go \
    client/iface/netstack/exit_monitor_linux_test.go
