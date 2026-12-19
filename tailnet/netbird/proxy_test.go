//go:build netbird

package netbird

import (
	"context"
	"crypto/rand"
	"net"
	"testing"
	"time"

	socks5 "github.com/things-go/go-socks5"
	"golang.org/x/net/proxy"
)

// Another app on the phone can reach the loopback port, so the proxy only serves a client that
// knows the node's password.
func TestLocalProxyRequiresNodePassword(t *testing.T) {
	node := &Node{platform: nopPlatform{}, proxyPassword: rand.Text()}
	target, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer target.Close()
	dialed := make(chan struct{}, 3)
	server := node.socksServer(socks5.WithDial(func(context.Context, string, string) (net.Conn, error) {
		dialed <- struct{}{}
		return net.Dial("tcp", target.Addr().String())
	}))
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()
	go server.Serve(listener)
	for _, tc := range []struct {
		name    string
		auth    *proxy.Auth
		allowed bool
	}{
		{"anonymous", nil, false},
		{"wrong password", &proxy.Auth{User: "rexpocket", Password: "incorrect"}, false},
		{"app credentials", &proxy.Auth{User: "rexpocket", Password: node.ProxyPassword()}, true},
	} {
		t.Run(tc.name, func(t *testing.T) {
			dialer, err := proxy.SOCKS5("tcp", listener.Addr().String(), tc.auth, &net.Dialer{Timeout: time.Second})
			if err != nil {
				t.Fatal(err)
			}
			ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
			defer cancel()
			conn, err := dialer.(proxy.ContextDialer).DialContext(ctx, "tcp", "100.64.0.7:22")
			if conn != nil {
				conn.Close()
			}
			if (err == nil) != tc.allowed {
				t.Fatalf("dial returned %v, allowed=%v", err, tc.allowed)
			}
			select {
			case <-dialed:
				if !tc.allowed {
					t.Fatal("unauthorized connection reached dialer")
				}
			default:
				if tc.allowed {
					t.Fatal("authenticated connection missed dialer")
				}
			}
		})
	}
}
