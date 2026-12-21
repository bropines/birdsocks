# Local proxy ports and domain rules

[Русская версия](PROXY_RULES_RU.md)

Open **Settings → Local proxies → Proxy ports and domain rules**. Save the changes and restart BirdSocks. All three fields start empty. Clear a field to disable that feature.

## Example

Enter `8080` for **HTTP CONNECT port**. This proxy supports clients that use the HTTP CONNECT method to open TCP tunnels, including HTTPS clients.

In **Extra SOCKS5 ports**, put one port and mode per line.

```text
1081:direct
1082:netbird
```

All extra listeners use `127.0.0.1`, even when Wi-Fi sharing is enabled. Choose distinct, available ports from 1024 through 65535, excluding the primary SOCKS5 port. You can add up to eight SOCKS5 ports. All proxies use the primary SOCKS5 login and password when both are set. HTTP CONNECT uses Basic authentication.

In **Domain rules**, enter up to 256 names with their modes.

```text
example.org:netbird
public.example.org:direct
test.public.example.org:auto
```

The main SOCKS5 proxy, HTTP CONNECT and any extra `auto` port follow these rules. Each rule covers the name and its subdomains. The longest matching suffix wins. In this example, `docs.example.org` goes through NetBird, `public.example.org` goes directly through the device network and `test.public.example.org` returns to automatic routing.

Send domain names to the proxy so it can select the route. An IP address alone cannot identify the original name. For example, on the same device without authentication, try `curl --proxy socks5h://127.0.0.1:1082 https://example.org` or `curl --proxy http://127.0.0.1:8080 https://example.org`.

## Priority and DNS

1. The kill switch forces NetBird for traffic handled by these proxies, even on a `direct` port. Connections fail if no NetBird route is available. Public destinations generally need an exit node.
2. An extra SOCKS5 port set to `netbird` or `direct` overrides domain rules. The former requires a NetBird route and uses only NetBird DNS for proxy name lookups. The latter uses the device network. Strict DNS and NetBird-owned names still require NetBird DNS.
3. Other ports use the domain rules above. Unmatched names and `auto` use the ordinary route selection. BirdSocks DNS also disables fallback for names matching a `netbird` rule. Applications that resolve names themselves control their own DNS requests.

## Share the primary SOCKS5 proxy

Tap **SOCKS5 QR code** to display a SagerNet-compatible link. A loopback address works only on this device. To share with another device on a trusted network, enable Wi-Fi sharing, restart and choose **Wi-Fi** first. When authentication is set, revealing the code requires confirmation. Anyone who scans it can read the credentials.
