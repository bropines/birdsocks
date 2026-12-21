package appctr

import (
	"encoding/json"
	"os"
	"testing"
)

// Use an isolated, logged-out profile. Never open the developer's live state.
func TestMLKEMProfileLive(t *testing.T) {
	lib := os.Getenv("BIRDSOCKS_LIVE_LIB")
	if lib == "" {
		t.Skip("BIRDSOCKS_LIVE_LIB is not set")
	}
	dir := t.TempDir()
	start := func() {
		t.Helper()
		if err := Start(&StartOptions{NativeLibDir: lib, DataDir: dir, SocksPort: 21338, LogLevel: "error"}); err != nil {
			t.Fatal(err)
		}
		if err := WaitReady(10000); err != nil {
			t.Fatal(err)
		}
	}
	defer func() { Stop() }()
	start()
	rpc := func(method string, args map[string]any) map[string]any {
		t.Helper()
		raw, err := json.Marshal(args)
		if err != nil {
			t.Fatal(err)
		}
		v, err := Call(method, string(raw), 5000)
		if err != nil {
			t.Fatal(err)
		}
		var out map[string]any
		if err = json.Unmarshal([]byte(v), &out); err != nil {
			t.Fatal(err)
		}
		return out
	}
	profile := rpc("GetActiveProfile", map[string]any{})["profileName"]
	type flags struct{ ml, strict, rp, permissive, guard bool }
	check := func(want flags) {
		t.Helper()
		v := rpc("GetConfig", map[string]any{"profileName": profile, "username": ""})
		if v["pqMlkemEnabled"] != want.ml || v["pqMlkemStrict"] != want.strict || v["rosenpassEnabled"] != want.rp || v["rosenpassPermissive"] != want.permissive || v["rosenpassGuard"] != want.guard {
			t.Fatalf("unexpected profile state, wanted %+v", want)
		}
	}
	for _, mode := range []flags{{ml: true}, {ml: true, strict: true}, {rp: true, permissive: true}, {rp: true}, {rp: true, guard: true}, {rp: true}, {rp: true, guard: true}, {ml: true}, {}} {
		rpc("SetConfig", map[string]any{"profileName": profile, "username": "", "pqMlkemEnabled": mode.ml, "pqMlkemStrict": mode.strict, "rosenpassEnabled": mode.rp, "rosenpassPermissive": mode.permissive, "rosenpassGuard": mode.guard})
		check(mode)
		Stop()
		start()
		check(mode)
	}
}
