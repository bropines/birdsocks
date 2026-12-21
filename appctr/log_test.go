package appctr

import (
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestLogDeltaAndEviction(t *testing.T) {
	m := &LogManager{maxSize: 3}
	for range 4 {
		m.AddLog(LogEntry{Message: "duplicate"})
	}
	var d LogDelta
	if json.Unmarshal([]byte(m.GetLogsJSONSince(0, 3)), &d) != nil || d.First != 2 || d.Last != 4 || len(d.Entries) != 1 || d.Reset {
		t.Fatal(d)
	}
	m.ClearLogs()
	if json.Unmarshal([]byte(m.GetLogsJSONSince(0, 4)), &d) != nil || !d.Reset || len(d.Entries) != 0 {
		t.Fatal(d)
	}
}
func TestLogClearAndLongDaemonRecord(t *testing.T) {
	path := filepath.Join(t.TempDir(), "birdsocks.log")
	if err := SetLogFile(path); err != nil {
		t.Fatal(err)
	}
	defer SetLogFile("")
	defer ClearLogs()
	LogAndroid("INFO", "CORE", "marker")
	if err := os.WriteFile(path+".1", []byte("marker"), 0600); err != nil {
		t.Fatal(err)
	}
	pipeDaemonLog(strings.NewReader(strings.Repeat("x", 1<<20+1) + "\nafter-marker-line\n"))
	if err := ClearLogsWhere("NETBIRD", true); err != nil {
		t.Fatal(err)
	}
	data, err := os.ReadFile(path)
	if err != nil || !strings.Contains(string(data), "after-marker-line") || strings.Contains(string(data), "CORE") {
		t.Fatal("incorrect selective clear")
	}
	if err := ClearLogs(); err != nil {
		t.Fatal(err)
	}
	if data, err := os.ReadFile(path); err != nil || len(data) > 0 {
		t.Fatal("mirror not cleared")
	}
	if _, err := os.Stat(path + ".1"); !os.IsNotExist(err) {
		t.Fatal("rotation not cleared")
	}
}
