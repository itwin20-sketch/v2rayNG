package libv2ray

import (
	"bufio"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func relayFreePort(t *testing.T) int {
	t.Helper()
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()
	return listener.Addr().(*net.TCPAddr).Port
}

func TestRelayLocalVLESSWebSocket(t *testing.T) {
	const testID = "00000000-0000-4000-8000-000000000001"
	const stream = `"streamSettings":{"network":"ws","wsSettings":{"path":"/relay-test"}}`
	httpServer := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		fmt.Fprint(w, "relay-local-vless-ws")
	}))
	defer httpServer.Close()
	target := httpServer.Listener.Addr().(*net.TCPAddr).Port
	remotePort, socksPort := relayFreePort(t), relayFreePort(t)
	server := NewCoreController(relaySmokeCallback{})
	serverConfig := fmt.Sprintf(`{"log":{"loglevel":"error"},"stats":{},"inbounds":[{"listen":"127.0.0.1","port":%d,"protocol":"vless","settings":{"clients":[{"id":%q}],"decryption":"none"},%s}],"outbounds":[{"protocol":"freedom","settings":{"finalRules":[{"action":"allow","network":"tcp","ip":["127.0.0.1/32"],"port":"%d"}]}}]}`, remotePort, testID, stream, target)
	if err := server.StartLoop(serverConfig, 0); err != nil {
		t.Fatal(err)
	}
	defer server.StopLoop()
	client := NewCoreController(relaySmokeCallback{})
	clientConfig := fmt.Sprintf(`{"log":{"loglevel":"error"},"stats":{},"inbounds":[{"listen":"127.0.0.1","port":%d,"protocol":"socks","settings":{"auth":"noauth"}}],"outbounds":[{"protocol":"vless","settings":{"vnext":[{"address":"127.0.0.1","port":%d,"users":[{"id":%q,"encryption":"none"}]}]},%s}]}`, socksPort, remotePort, testID, stream)
	if err := client.StartLoop(clientConfig, 0); err != nil {
		t.Fatal(err)
	}
	defer client.StopLoop()
	conn, err := net.DialTimeout("tcp4", fmt.Sprintf("127.0.0.1:%d", socksPort), 3*time.Second)
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()
	conn.SetDeadline(time.Now().Add(5 * time.Second))
	if _, err = conn.Write([]byte{5, 1, 0}); err != nil {
		t.Fatal(err)
	}
	method := make([]byte, 2)
	if _, err = io.ReadFull(conn, method); err != nil || method[0] != 5 || method[1] != 0 {
		t.Fatalf("SOCKS negotiation: %v %v", method, err)
	}
	if _, err = conn.Write([]byte{5, 1, 0, 1, 127, 0, 0, 1, byte(target >> 8), byte(target)}); err != nil {
		t.Fatal(err)
	}
	reply := make([]byte, 4)
	if _, err = io.ReadFull(conn, reply); err != nil || reply[0] != 5 || reply[1] != 0 {
		t.Fatalf("SOCKS connect: %v %v", reply, err)
	}
	var addrLen int
	switch reply[3] {
	case 1:
		addrLen = 4
	case 4:
		addrLen = 16
	default:
		t.Fatalf("unexpected SOCKS address type: %d", reply[3])
	}
	if _, err = io.ReadFull(conn, make([]byte, addrLen+2)); err != nil {
		t.Fatal(err)
	}
	if _, err = fmt.Fprint(conn, "GET / HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"); err != nil {
		t.Fatal(err)
	}
	response, err := http.ReadResponse(bufio.NewReader(conn), nil)
	if err != nil {
		t.Fatal(err)
	}
	defer response.Body.Close()
	body, err := io.ReadAll(response.Body)
	if err != nil || response.StatusCode != 200 || string(body) != "relay-local-vless-ws" {
		t.Fatalf("local response: %s %q %v", response.Status, body, err)
	}
}
