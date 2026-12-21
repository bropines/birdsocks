package appctr

import (
	"context"
	"errors"
	"strings"
	"testing"
	"time"
)

type loginResult chan string

func (h loginResult) OnMessage(reply string) { h <- "reply " + reply }
func (h loginResult) OnEnd(err string)       { h <- "end " + err }

func (h loginResult) next(t *testing.T) string {
	t.Helper()
	select {
	case event := <-h:
		return event
	case <-time.After(3 * time.Second):
		t.Fatal("login callback timed out")
		return ""
	}
}

func TestCancelOnlyOneBrowserLogin(t *testing.T) {
	old, newer := make(loginResult, 2), make(loginResult, 2)
	first := subscribeSSO(old, func(ctx context.Context) (string, error) {
		<-ctx.Done()
		return "stale", ctx.Err()
	})
	release := make(chan struct{})
	second := subscribeSSO(newer, func(ctx context.Context) (string, error) {
		select {
		case <-ctx.Done():
			return "", ctx.Err()
		case <-release:
			return "current", nil
		}
	})
	defer second.Cancel()
	first.Cancel()
	first.Cancel()
	if got := old.next(t); got != "end " {
		t.Fatalf("cancelled login delivered %q", got)
	}
	close(release)
	if got := newer.next(t); got != "reply current" {
		t.Fatalf("new login delivered %q", got)
	}
	if got := newer.next(t); got != "end the daemon closed the stream" {
		t.Fatalf("unexpected end %q", got)
	}
}

func TestBrowserLoginFailure(t *testing.T) {
	result := make(loginResult, 2)
	sub := subscribeSSO(result, func(context.Context) (string, error) { return "", errors.New("denied") })
	defer sub.Cancel()
	if got := result.next(t); !strings.Contains(got, "end WaitSSOLogin: denied") {
		t.Fatalf("unexpected result %q", got)
	}
}
