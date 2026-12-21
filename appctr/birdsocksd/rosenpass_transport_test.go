package main

import (
	"net"
	"testing"
	"time"

	rp "cunicu.li/go-rosenpass"
)

type exchangeResult chan rp.Key

func (r exchangeResult) HandshakeCompleted(_ rp.PeerID, key rp.Key) {
	r <- key
}

func (r exchangeResult) wait(t *testing.T) rp.Key {
	t.Helper()
	select {
	case key := <-r:
		return key
	case <-time.After(10 * time.Second):
		t.Fatal("Rosenpass exchange timed out")
		return rp.Key{}
	}
}

// Hide the concrete net.UDPConn so the transport must use net.PacketConn.
type overlaySocket struct{ net.PacketConn }

func bindOverlaySocket(t *testing.T) overlaySocket {
	t.Helper()
	conn, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	return overlaySocket{conn}
}

func TestRosenpassPacketConn(t *testing.T) {
	a, aSecret, err := rp.GenerateKeyPair()
	if err != nil {
		t.Fatal(err)
	}
	b, bSecret, err := rp.GenerateKeyPair()
	if err != nil {
		t.Fatal(err)
	}

	for _, test := range []struct {
		name    string
		reverse bool
	}{
		{"initiator", false},
		{"responder", true},
	} {
		t.Run(test.name, func(t *testing.T) {
			left := bindOverlaySocket(t)
			var right overlaySocket
			leftKeys, rightKeys := make(exchangeResult, 4), make(exchangeResult, 4)
			leftPeer := rp.PeerConfig{PublicKey: b}
			rightPeer := rp.PeerConfig{PublicKey: a}
			if test.reverse {
				rightPeer.Endpoint = left.LocalAddr().(*net.UDPAddr)
			} else {
				right = bindOverlaySocket(t)
				rightAddr := *right.LocalAddr().(*net.UDPAddr)
				rightAddr.IP = rightAddr.IP.To16()
				leftPeer.Endpoint = &rightAddr
			}

			leftServer, err := rp.NewPacketConnServer(rp.Config{
				PublicKey: a, SecretKey: aSecret, SynchronousHandlers: true,
				Peers: []rp.PeerConfig{leftPeer}, Handlers: []rp.Handler{leftKeys},
			}, left)
			if err != nil {
				t.Fatal(err)
			}
			defer leftServer.Close()

			rightCfg := rp.Config{
				PublicKey: b, SecretKey: bSecret,
				Peers: []rp.PeerConfig{rightPeer}, Handlers: []rp.Handler{rightKeys},
			}
			var rightServer *rp.Server
			if test.reverse {
				// Interoperate with the built-in UDP transport as well.
				rightCfg.ListenAddrs = []*net.UDPAddr{{IP: net.IPv4(127, 0, 0, 1)}}
				rightServer, err = rp.NewUDPServer(rightCfg)
			} else {
				rightServer, err = rp.NewPacketConnServer(rightCfg, right)
			}
			if err != nil {
				t.Fatal(err)
			}
			defer rightServer.Close()

			initiator, responder := leftServer, rightServer
			if test.reverse {
				initiator, responder = rightServer, leftServer
			}
			if err := responder.Run(); err != nil {
				t.Fatal(err)
			}
			if err := initiator.Run(); err != nil {
				t.Fatal(err)
			}
			if got, want := leftKeys.wait(t), rightKeys.wait(t); got != want || got == (rp.Key{}) {
				t.Fatal("Rosenpass endpoints did not agree on a nonempty key")
			}
		})
	}
}

func TestRosenpassPacketConnOwnership(t *testing.T) {
	if _, err := rp.NewPacketConnServer(rp.Config{}, nil); err == nil {
		t.Fatal("missing packet connection accepted")
	}
	for _, invalid := range []bool{false, true} {
		conn := bindOverlaySocket(t)
		cfg := rp.Config{}
		if invalid {
			cfg.Peers = []rp.PeerConfig{{}}
		}
		srv, err := rp.NewPacketConnServer(cfg, conn)
		if (err != nil) != invalid {
			t.Fatalf("unexpected constructor result: %v", err)
		}
		if srv != nil {
			for range 2 {
				if err := srv.Close(); err != nil {
					t.Fatal(err)
				}
			}
			if err := srv.Run(); err != net.ErrClosed {
				t.Fatalf("run after close: %v", err)
			}
		}
		if err := conn.SetReadDeadline(time.Now()); err == nil {
			t.Fatal("socket still open")
		}
	}
}
