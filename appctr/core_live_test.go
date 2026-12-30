package appctr

import (
	"encoding/json"
	"os"
	"strconv"
	"strings"
	"testing"
	"time"
)

// TestDaemonLive runs a real daemon: BIRDSOCKS_LIVE_LIB is a directory holding
// a libnetbird.so built for this host. With BIRDSOCKS_LIVE_SETUP_KEY it also
// logs in (to BIRDSOCKS_LIVE_MGMT, NetBird Cloud by default) and brings the
// tunnel up; BIRDSOCKS_LIVE_HOLD=<seconds> then keeps it running, its SOCKS5
// proxy on 127.0.0.1:21081 (BIRDSOCKS_LIVE_SOCKS), for checks from outside.
func TestDaemonLive(t *testing.T) {
	lib := os.Getenv("BIRDSOCKS_LIVE_LIB")
	if lib == "" {
		t.Skip("BIRDSOCKS_LIVE_LIB is not set")
	}
	// BIRDSOCKS_LIVE_DIR keeps the state between runs: the same peer key,
	// as the app restarting its daemon.
	dir := os.Getenv("BIRDSOCKS_LIVE_DIR")
	if dir == "" {
		dir = t.TempDir()
	} else if err := os.MkdirAll(dir, 0o700); err != nil {
		t.Fatal(err)
	}
	if err := SetDNSServers(dir, "1.1.1.1\n"); err != nil {
		t.Fatal(err)
	}
	port := 21081 // 21080 is often an adb forward to a phone's proxy
	if p, err := strconv.Atoi(os.Getenv("BIRDSOCKS_LIVE_SOCKS")); err == nil {
		port = p
	}
	opts := &StartOptions{NativeLibDir: lib, DataDir: dir, SocksPort: port, LogLevel: "debug", Env: os.Getenv("BIRDSOCKS_LIVE_ENV")}
	// BIRDSOCKS_LIVE_DNS=host:port serves the DNS proxy there.
	opts.DNSProxy = os.Getenv("BIRDSOCKS_LIVE_DNS")
	if err := Start(opts); err != nil {
		t.Fatal(err)
	}
	defer Stop()
	if err := WaitReady(10000); err != nil {
		t.Fatal(err)
	}
	// A fresh daemon without a WireGuard backend must never report an active
	// route or a successful connectivity check via the host network.
	if os.Getenv("BIRDSOCKS_LIVE_DIR") == "" {
		for _, action := range []string{"exit_route", "exit_probe"} {
			raw, err := Inspect(action, "")
			var route struct {
				Available         *bool
				IPv4, IPv6, Probe string
			}
			if err != nil || json.Unmarshal([]byte(raw), &route) != nil || route.Available == nil ||
				*route.Available || route.IPv4 != "" || route.IPv6 != "" || route.Probe != "" {
				t.Fatalf("%s: unexpected offline route, error %v", action, err)
			}
		}
	}
	for _, m := range []string{"GetFeatures", "ListProfiles", "GetActiveProfile", "GetConfig"} {
		out, err := Call(m, `{"username":"android"}`, 5000)
		t.Logf("%s: %s %v", m, out, err)
	}
	statuses := make(chan string, 16)
	sub, err := Subscribe("SubscribeStatus", `{"getFullPeerStatus":true}`, handler{statuses})
	if err != nil {
		t.Fatal(err)
	}
	defer sub.Cancel()
	select {
	case s := <-statuses:
		t.Logf("first status: %.300s", s)
	case <-time.After(5 * time.Second):
		t.Fatal("no status")
	}
	key := os.Getenv("BIRDSOCKS_LIVE_SETUP_KEY")
	if key == "" {
		out, err := Call("Login", `{"hostname":"birdsocks-live","username":"android"}`, 30000)
		t.Logf("SSO login: %s %v", out, err)
		return
	}
	mgmt := ""
	if u := os.Getenv("BIRDSOCKS_LIVE_MGMT"); u != "" {
		mgmt = `,"managementUrl":"` + u + `"`
	}
	out, err := Call("Login", `{"setupKey":"`+key+`","hostname":"birdsocks-live"`+mgmt+`}`, 30000)
	t.Logf("login: %s %v", out, err)
	upAt := time.Now()
	out, err = Call("Up", `{"async":true}`, 60000)
	t.Logf("up: %s %v", out, err)
	deadline := time.After(90 * time.Second)
	for {
		select {
		case s := <-statuses:
			if strings.Contains(s, `"status":"Connected"`) {
				t.Logf("connected %.1fs after Up: %.300s", time.Since(upAt).Seconds(), s)
				if hold, _ := strconv.Atoi(os.Getenv("BIRDSOCKS_LIVE_HOLD")); hold > 0 {
					t.Logf("holding %ds", hold)
					time.Sleep(time.Duration(hold) * time.Second)
				}
				return
			}
		case <-deadline:
			t.Fatal("not connected")
		}
	}
}

type handler struct{ ch chan string }

func (h handler) OnMessage(json string) {
	select {
	case h.ch <- json:
	default:
	}
}
func (h handler) OnEnd(err string) { h.ch <- "END " + err }
