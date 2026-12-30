# Changelog

## [0.7.9] - 2026-12-30

### Fixed
- DNS queries to NetBird nameservers now use the tunnel when an exit route is active or Kill Switch is on. Settings warn when the network has no general DNS server.
- The exit card and widget check the installed route. A direct connection can no longer make an offline exit pass its connectivity check.
- The account header refreshes after the first sign-in to a self-hosted server.

## [0.7.8] - 2026-12-30

### Changed
- GitHub update checks at launch are off by default. After a manual install, check for updates on demand or enable checks in Settings. F-Droid installations leave updates to the store.
- The embedded NetBird client no longer checks for desktop releases or contacts cloud instance metadata services.

## [0.7.7] - 2026-12-28

### Fixed
- Peer checks keep SOCKS5 credentials on this device, even after restoring settings.
- The admin panel refuses invalid proxies and requires HTTPS to send credentials through a configured proxy.

## [0.7.6] - 2026-12-28

### Changed
- Updated NetBird to 0.86.1. Closing a standby relay no longer interrupts an active TURN path. Connections get a full idle timeout after waking up.

## [0.7.5] - 2026-12-27

### Added
- Copy buttons for addresses and reports now share one design.
- Copy the proxy IP, port or full address from an optional main screen block. Add DNS and exposure summaries or search for settings and hidden blocks. Adding a block from search opens the editor.
- Add and resize up to eight spacers, adjust grid spacing and restore these settings from a backup.
- Add launcher widgets for proxy details, mesh status, accounts and pinned peers. Tap a profile while stopped to confirm switching.
- Choose a high-contrast palette and adjust launcher widget scale. Japanese translations cover the new controls.

### Fixed
- Widget actions check addresses again before copying or sharing a QR code. The exposure summary follows the running configuration and live publications.
- Widgets recover from a stuck loading screen after an update, and labels adapt to narrow layouts.
- Holding a tile near the edge no longer scrolls the editor until you drag it.

## [0.7.1] - 2026-12-21

### Added
- Japanese translation by @taku42, updated for 0.7.1. Choose Japanese in the app or in Android 13+ language settings.

## [0.7.0] - 2026-12-21

### Added
- Rosenpass now runs over the NetBird tunnel. Select one key exchange method per profile and see the last confirming handshake while the next key awaits confirmation. Strict mode offers an optional block on peer traffic until WireGuard confirms a Rosenpass session. It is off by default.
- ML-KEM settings now distinguish the saved mode from the running mode. Strict mode requires confirmation. Peers and diagnostics show confirmed connections and changes over time.
- Optional trusted exit failover after 20 seconds, recovery after one stable minute and a local decision history.
- On-demand TLS check through the active IPv4 exit in Diagnostics.
- Android TV launcher, remote navigation and device login by QR code.
- Primary SOCKS5 health checks and automatic recovery, counters, network history and address-free diagnostic reports.
- DNS and route inspection, direct IPv4 traceroute and per-app traffic estimates for the native VPN.
- Network type and SSID profiles, priority or latency based exit selection and a kill switch for direct traffic.
- Additional SOCKS5 ports, HTTP CONNECT, domain rules and proxy configuration via QR code.
- CI checks for sustained load, Android emulators, screenshot changes and NetBird updates.

### Changed
- Logs now have swipeable tabs with counts, grouped repeats and a shortcut to new messages.
- Export and copy respect log filters. The screen fetches only new entries.
- Wide screens show lists beside details. Updated the app picker, TV focus and settings search.
- Admin actions are available per account and network event history is separated by profile.
- The daemon and bridge use Go 1.27.5 and updated networking dependencies.
- Shared TailSocks-style settings, status colors, help, focus and loading controls adapt to phones and wide screens.
- Release builds run Android API compatibility checks and unit tests before signing.

### Fixed
- Control proxy errors omit credentials and saving an unchanged form preserves the password.
- Clearing logs also clears file copies. Empty TCP connections no longer count as failures.
- HEV reports startup errors. VPN and ByeDPI shutdown respect the active session owner.
- Cancelled sign-ins cannot update another profile. Widgets, automation and the app apply exit nodes consistently.
- Failed PCAP saves can be retried. Changing trace inputs clears stale results.
- SOCKS5 bounds stalled writes before EOF and finishes delivering queued replies after a write failure.
- Strict DNS keeps querying NetBird after a timeout. Network and DNS changes invalidate cached answers.
- VPN applies app selection, lockdown and search domain changes while running and excludes itself when selected apps disappear.
- Root mode shows exclusions only and repairs missing overlay rules even when another app owns priority 190.
- Backups retain VPN app selection, the preferred VPN engine and automatic lockdown routing.
- Exit node recovery tracks the original routing peers per account and retries failed selections.
- Android 7–9 compatibility for gateway detection and peer probes.

## [0.6.0] - 2026-12-20

### Added
- Post-quantum ML-KEM toggle (`Off` / `Permissive` / `Strict`) in Settings → Access (NetBird 0.85+).
- Background reliability: AlarmManager service watchdog, sleep mode (`Off` / `Brief 10 min` / `Always`), Doze/screen-on daemon nudges, and exit-node offline guard with pause/auto-restore.
- Android 16+ AppFunctions service for on-device agent and assistant control (mutating actions gated by Settings → Automation).
- DNS proxy controls: strict NetBird DNS (no fallback), upstream order preservation (NetBird 0.85.2+), TTL answer cache, and concurrency cap.
- VPN mode: per-app allowlist ("Only selected"), auto transparent routing on Android Lockdown, and NetBird search domains.
- Diagnostics: underlay link MTU check, "What this device exposes" audit dialog, and privacy-safe "Report a problem" summary.

### Changed
- NetBird v0.85.2.
- Notification: status tint, uptime chronometer, expandable text, and Android 16 Live Update chip while connecting.
- Mode selectors (Tunnel mode, Server connection, Sleep mode, ML-KEM): equal-height icon tiles with animated active fill and per-mode pre-configuration tabs before switching.
- Large modals and pickers across the app and admin panel now open as bottom sheets through a shared `AppModalSheet` (locale-safe on HyperOS, height-bounded for landscape/drag smoothness, with keyboard and navigation bar insets), leaving compact `AlertDialog`s for quick confirmations and single-field edits.
- Predictive back on Android 13+ / HyperOS (`enable_back_animation = 0`): translucent page windows (`BackUnderlay` + `Theme.Tailscaled.Page`) slide off smoothly over the real previous screen with dimming scrim and no closing flash across Settings and secondary screens.
- Tunnel mode screen rebuilt to match TailSocks: top `ModeTileRow` with `ModeSwitchSheet`, separate "Settings of each mode" segmented tabs, inactive-mode banner, and quick links to Local proxies from both Proxy and VPN tabs.
- Proxy & DNS copying UI (`ConnectionCopy`): Local / Wi-Fi tabs, separate editable IP and Port fields with copy actions, masked credentials copy, Host & port / SagerNet Link buttons with checkmark feedback, and animated LAN endpoints.
- Appearance & language: theme selector uses nested `ModeTileRow` tiles matching TailSocks, and added interface scale (`80%`–`120%`).
- Configurable gestures (`Gestures` + `GestureKit`) in Settings → Appearance & language: predictive-back preview toggle, swipe actions on the main status card and peer rows with haptic thresholds.
- Exit node card on the main screen matches TailSocks proportions (consistent 2-line `Surface` row with active tint and `min = 280.dp` picker sheet).
- Peer details Connection card is now tappable to measure RTT (`PeerPing`: ICMP ping in VPN/Root mode, authenticated SOCKS5 round-trip probe in Proxy mode, and daemon `Status` refresh).

### Fixed
- SOCKS5 proxy: close half-closed connections when the remote end stays silent (stopping `CLOSE_WAIT` socket leaks), time out stalled handshakes and dials, and recover from transient `Accept` errors instead of dropping the listener loop.
- Proxy & DNS security: block loopback targets from remote (LAN) SOCKS5 clients, lock UDP ASSOCIATE sender port, redact control-proxy username in logs, mark sensitive clipboard copies on Android 13+, and detect missing Root Mode rules on reprobe.
- Logs screen: theme-aware highlighting for light and dark themes with precompiled regexes.

## [0.5.2] - 2026-11-29

### Fixed
- Admin panel: a self-hosted server given as `http://` on a private network — the LAN, the tailnet, a `.local` or Docker name — gets its panel; only this device was allowed before. The public internet still needs `https://`.
- Signing in to an `http://` server checks that it answers, so a typo or a stopped server is reported at once instead of after a long wait.

## [0.5.1] - 2026-11-15

### Changed
- Admin panel: no longer needs NetBird running. It opens with BirdSocks stopped, on the active account, read from NetBird's own files when it was never seen running; only signing in as this device still needs NetBird.
- Release notes open with the release's highlights, in English and Russian, above the changelog.

## [0.5.0] - 2026-11-15

### Changed
- Admin panel: lists read from the server are used for five minutes before an open asks again; the refresh button and a pull still ask at once.
- NetBird v0.83.1.
- Root mode lives beside another VPN: it routes only NetBird's addresses then, or the apps that VPN bypasses; "Take the device" overrides.
- Peers: a pull at the top of the list brings out the search; refresh moved to the top bar, beside a search button. The filter is remembered between visits.

### Added
- Root mode puts NetBird's names into /etc/hosts, so they resolve whichever DNS server Android picks.
- Root mode runs one helper at a time: a new one waits for the old one's teardown (after a reinstall or a killed app) instead of the two taking each other's rules.
- Root mode keeps the local network local and stays off carrier addresses inside NetBird's range.
- Root mode waits for Android to validate the network before redirecting DNS, and steps aside while NetBird's resolver is silent.
- The app language is picked from every translated language; on Android 13+ BirdSocks appears in the system's per-app language settings, and the two choices agree.
- What's new opens once after an update, in Russian from CHANGELOG_RU.md.
- An arrangeable main screen: hold it, or open Settings → Appearance → Main screen, to move, remove, add and widen tiles (Logs, accounts, VPN mode, the proxy address, settings pages) and pick the columns; hidden items stay reachable there, and backups carry the layout.
- Settings search: a field over the sections finds any setting by its name or other words for it, in English or Russian, and opens its section on the row; `birdsocks://settings?q=` opens it with the words typed in.
- Home-screen widgets: a switch that resizes from a 1×1 round toggle to a card with the state, exit node and address, and an exit-node list to pick from or go direct.
- Exit-node sheet: a search by exit node or routing peer once it lists more than six.
- Peers: a long press on a row opens "Copy as…" — name, FQDN, IPv4, IPv6, an ssh or ping command.
- An admin panel for the active account, from the shield on the main screen, a tile, Settings → Account or `birdsocks://admin`: overview, peers (search, rename, login expiration, delete), setup keys (create with an invite QR, revoke) and groups, through the server's API with an access token sealed on the phone; changes ask for the screen lock, read-only by default.
- Admin panel: a home screen with what needs you (peers and users awaiting approval, setup keys about to expire) and its actions inline, and a grid of areas; every change shows what it does and what it changes before the screen lock, and a risky one asks for the name typed back. The panel opens on the last lists it saw while it refreshes.
- Admin panel, Peers: chips for online, offline, awaiting approval, login expiration on, expired, SSH, each group and each system, AND-ed, with sort and search; a peer's sheet edits its groups, SSH server, login and inactivity expiration, shows connection, version, location and which peers it can reach; a long press selects peers to add to or remove from groups at once. A change that may cut this device off says so and asks for the name.
- Admin panel, Groups: create, rename, edit peers and network resources, delete with where the group is used (policies, routes, DNS, setup keys, users' groups); All stays read-only.
- Admin panel, Setup keys: valid, expired and revoked chips; a key's sheet edits the groups new peers join, revokes or deletes it; a new key may allow extra DNS labels.
- Admin panel: networks (resources, routing peers, and which policies let whom reach each resource), routes with exit nodes marked, and DNS (nameserver groups, private zones and records where the server has them, groups with DNS management off); every object also opens as JSON, fields the app does not know kept. Removing a route or nameservers this device uses asks for the name typed back.
- Admin panel: policies and posture checks. Policies list in plain words ("Admins → Servers, TCP 22") with the peers each covers, and switch on and off; a visual editor (rules, protocols, ports as chips, groups or one resource per side, NetBird SSH users, posture checks) and a JSON mode that keep fields the app does not know; all policies as one JSON document saved as a plan of creates, updates and deletes; templates (SSH for admins, web, DNS, monitoring, deny by default); "Who can reach…" for a peer or group. Every save is validated on the phone, re-read against the server, diffed, checked for what it opens and for cutting this device off. Posture checks: an editor per check type, JSON mode, the policies that use each.
- Open-source licenses as a screen of their own: every component in the APK with its license and full text, from About or `birdsocks://licenses`.
- Admin panel: users (roles, block, auto-groups, approve or reject, delete; never your own user or the last owner, making someone owner warned) and link invites, shown once and out of screenshots.
- Admin panel: service users and personal access tokens — expiry and last use, new tokens shown once, a flag on tokens expiring soon and on the one the panel signs in with, which is deleted only after a warning.
- Admin panel: the audit log by day, filtered by activity and by who, each entry's changes as before → after; network traffic events, page by page, where the server keeps them.
- Admin panel: every account setting, each saved on its own and described by what it does; changing the network range or turning approval off goes through the high-risk review.
- Admin panel: event streaming (cloud), identity providers with secrets never shown, and the reverse proxy's services and domains with validation, next to a link to the Publish screen.

### Fixed
- Root mode no longer takes DNS away when Android keeps to the router's IPv6 resolver; the admin panel and every app resolve again.
- Root mode no longer leaves the device without DNS when BirdSocks is killed or updated while it runs; rules a helper left are swept on the next start.
- A switch between redundant routing peers no longer raises a notification each time.
- Dialogs (About, What's new, logout, the VPN warning, debug bundle, packet capture) follow the app's language, not the system's.
- Quick Settings tile: shows the state a tap asked for until the service catches up, says "Stopping…" while it stops, and no longer sticks at "Starting…" when Android refuses a start from the panel.

## [0.4.0] - 2026-10-31

### Added
- Hide from recents: a switch in Settings → Background & permissions, applied immediately and kept in backups; background connections keep running.
- Root mode beside Proxy and VPN, with "Root" on the main card: with root, a real interface on the NetBird address and policy routing instead of Android's VPN slot, so BirdSocks runs beside another VPN; its helper removes every rule when BirdSocks or its daemon stops.

## [0.3.0] - 2026-10-22

### Added
- Support the project: a link to Boosty in About and in Settings → About.
- A native VPN engine, now the default: the tunnel takes the device's NetBird address, so apps reach peers as the phone itself, ping works, and peers reach apps on the phone with their own address (KDE Connect and the like). The engine through the SOCKS5 proxy stays as a choice.

## [0.2.0] - 2026-10-07

### Added
- Updates from GitHub: checked on launch (a switch in Settings → About) and on demand; the APK for the device's ABI, verified against SHA256SUMS, goes to Android's installer.
- About from the Info button on the main screen: versions, the update, what's new, links, credits and licenses; Settings → About opens it too.
- A dashboard button on the main screen opens the active account's NetBird dashboard.

## [0.1.0] - 2026-10-07

### Added
- NetBird v0.80.0 as a userspace node with a local SOCKS5 proxy, without the VPN slot.
- Sign-in to NetBird Cloud or an own server, with a setup key or through the browser.
- A main screen with the status, the exit node and six tiles — Peers, Networks, DNS, Publish, Diagnostics, Settings.
- Peers: this device first with its addresses, key and session; peer details swipe from one peer to the next; filters swipe.
- Settings as a hub of sections; accounts switched, renamed and removed in one sheet.
- Diagnostics: connection and events on swiped pages, with logs, access check, packet capture and the debug bundle.
- A DNS screen: the DNS proxy's test, lookups, NetBird's DNS and its servers.
- Networks with the exit node on top; chip rows follow a dragged finger everywhere.
- Settings: device name, logout, proxy port, credentials and LAN sharing, NetBird's profile switches, force relay, log level.
- Quick Settings tile, start on boot, `birdsocks://` links to screens.
- The proxy listens on 127.0.0.1:48125 and asks for a username and password when they are set.
- Names resolve through NetBird's DNS; destinations no peer routes go out directly.
- The dashboard shows the device as Android with its model and version.
- Interfaces are listed the way Android 11+ allows, so direct connections can form.
- The proxy comes back after a reconnect or a profile switch.
- A DNS proxy on 127.0.0.1:48153: NetBird names first, everything else through the network's resolvers.
- A network switch or loss reaches the daemon, so its connections redial at once.
- Several accounts: switch from the title on the main screen, rename and remove in Settings.
- UDP through the proxy (UDP ASSOCIATE), to peers and to the internet; the relay answers only the client that asked.
- The DNS proxy can send what NetBird does not answer to another resolver, such as another DNS proxy on the phone.
- The daemon restarts by itself after a crash, up to three times in five minutes.
- Peer counts read as peers and active connections, with lazy connections explained.
- The management server row in Settings opens its dashboard.
- Short names resolve through NetBird's search domains, in the proxy and the DNS proxy.
- The proxy and DNS proxy take any 127.x.x.x address, with a dice for a random one.
- Session expiry on the main screen, a notice ten minutes before, extension in the browser without reconnecting.
- Sign-in opens in a Custom Tab; an unreachable server is reported before the browser opens.
- The relay speaks WebSocket only; QUIC is a switch in Settings.
- Settings: pre-shared key, routing for other peers, remote jobs, MTU, lazy connections (server, on, off).
- Debug bundle from Logs: anonymized, saved as a zip or uploaded to NetBird.
- Peers filter for connecting peers; search in Networks; a no-network state on the main screen.
- Accounts can be switched while BirdSocks is stopped.
- About: NetBird docs, source code and licenses.
- Access to the phone: peers reach its own services (adb over Wi-Fi, Termux's sshd, a web server) by its NetBird address; BirdSocks' proxies stay closed to them.
- Publish: a local port gets a public address through the server's NetBird reverse proxy, with a PIN, a password or SSO groups.
- Events: NetBird's network, DNS, sign-in and connection events in a list; warnings arrive as notifications.
- The DNS proxy asks its fallbacks at once, skips a NetBird resolver that stalls for 30 s, and never sends a NetBird name to a public server.
- A new account takes its server and setup key at once; a pasted dashboard link is cut to the server, and the name comes from its domain.
- Backup: a settings file, or a password-protected full backup with NetBird's profiles; restore asks whether to take everything.
- Automation for Tasker and adb: connect, disconnect, toggle, restart, status, exit node, account, VPN mode and server connection, behind a token.
- Action links (`birdsocks://connect`, `exit-node`, `account`, `tun`) ask before they act; `birdsocks://add-account` opens the new-account dialog filled in, an invite an admin can send.
- Launcher shortcuts: On / Off, Peers, DNS, Diagnostics.
- BirdSocks' own icon, a bird in socks, with 40 variants to pick from in Appearance, in BirdSocks' colours and NetBird's.
- Server connection in Settings: management, signal and the relay through a SOCKS5 or HTTP proxy, or through the built-in ByeDPI against DPI.
- The DNS screen lists the records the server gave this device, the peers' zone and admins' zones, with a filter.
- VPN mode (TUN): every app through BirdSocks over Android's VPN, NetBird's ranges by default, all traffic with an exit node or a domain route; DNS from a resolver inside the proxy; excluded apps; the tile asks for the permission.
- Access check: what NetBird's firewall does with a packet to or from a peer, and which rule decides.
- Packet capture from Logs into a .pcap file.
- Connection: management, signal, relays with their transport, NetBird's DNS servers and this device's details.
- Extra DNS names for the device, and a way out when the server refuses them.
- The email of the SSO sign-in shows beside the account.
- The exit node row checks the internet through the proxy and offers to turn off a node that forwards nothing.

### Fixed
- Stopping and at once starting BirdSocks could crash it: the stop held the main thread while Android waited for the start.
- A management server given as http:// is not reported unreachable before sign-in.
- The Server row opened NetBird Cloud's dashboard for a self-hosted server.
- Domain networks never named the peer that routes them.
- The log level changes without restarting NetBird.
- The events list survives the app's restart; extra DNS names and the sign-in email are kept per account.
- An exit node no longer takes the local network's own addresses.
- A name just added to a domain route goes through it at once.
- Connecting often took 40 s or more: on Android a kernel-WireGuard probe closed the Signal or relay socket a moment later.
- A DNS answer lost on weak Wi-Fi no longer costs 5 s: the daemon asks all the network's resolvers at once.
- A Signal stream left unanswered is redialed after 6 s, not 40; a stuck connection attempt after 10 s, not 20.
- A site the proxy reaches directly falls back to its other addresses when the first does not answer in 0.75 s.
- In VPN mode NetBird lost its servers: Android named BirdSocks' own VPN as the app's network, so the daemon was told the network had changed and was handed the VPN's resolver, which it cannot reach.
- A folded description no longer takes a row's taps: the row acts, the ⓘ or a long press unfolds it.
- The SOCKS5 and DNS proxies stay up while NetBird reconnects or is signed out: a request waits a moment for the engine, then goes straight to the internet.
