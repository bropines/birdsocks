package appctr

import (
	"encoding/json"
	"net"
	"os"
	"testing"
)

// Run against the packaged Linux x86_64 daemon without credentials or a network.
func TestInspectorLive(t *testing.T) {
	dir := os.Getenv("BIRDSOCKS_LIVE_LIB")
	if dir == "" {
		t.Skip("set BIRDSOCKS_LIVE_LIB to the x86_64 JNI directory")
	}
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	port := listener.Addr().(*net.TCPAddr).Port
	listener.Close()
	if err := Start(&StartOptions{NativeLibDir: dir, DataDir: t.TempDir(), SocksHost: "127.0.0.1", SocksPort: port, Env: "NB_BIRDSOCKS_KILL_SWITCH=true"}); err != nil {
		t.Fatal(err)
	}
	defer Stop()
	if err := WaitReady(10000); err != nil {
		t.Fatal(err)
	}
	for _, action := range []string{"check", "restart", "stats"} {
		data, err := Inspect(action, "")
		var s struct{ Healthy, Locked bool }
		if err != nil || json.Unmarshal([]byte(data), &s) != nil || !s.Healthy || !s.Locked {
			t.Fatalf("%s: %s (%v)", action, data, err)
		}
	}
	data, err := Inspect("route", "192.0.2.1")
	var route struct{ Path string }
	if err != nil || json.Unmarshal([]byte(data), &route) != nil || route.Path != "blocked" {
		t.Fatalf("route: %s (%v)", data, err)
	}
	if data, err := Inspect("flows", ""); err != nil || data != "[]" {
		t.Fatalf("flows: %s (%v)", data, err)
	}
}
