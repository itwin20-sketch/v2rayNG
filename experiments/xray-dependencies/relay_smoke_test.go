package libv2ray

import (
	"fmt"
	"testing"
)

type relaySmokeCallback struct{}

func (relaySmokeCallback) Startup() int                 { return 0 }
func (relaySmokeCallback) Shutdown() int                { return 0 }
func (relaySmokeCallback) OnEmitStatus(int, string) int { return 0 }

func TestRelayProfileLifecycle(t *testing.T) {
	vless := `{"vnext":[{"address":"127.0.0.1","port":443,"users":[{"id":"00000000-0000-4000-8000-000000000001","encryption":"none"}]}]}`
	cases := []struct{ name, protocol, settings, stream, mux string }{
		{"VLESS-WS", "vless", vless, `{"network":"ws","wsSettings":{"path":"/relay-test"}}`, "null"},
		{"VLESS-WSS-Fragment-Mux", "vless", vless, `{"network":"ws","security":"tls","tlsSettings":{"serverName":"example.invalid"},"wsSettings":{"path":"/relay-test"},"finalmask":{"tcp":[{"type":"fragment","settings":{"packets":"tlshello","length":"50-100","delay":"10-20","maxSplit":"10"}}]}}`, `{"enabled":true,"concurrency":8,"xudpConcurrency":16,"xudpProxyUDP443":"reject"}`},
		{"VLESS-XHTTP", "vless", vless, `{"network":"xhttp","xhttpSettings":{"path":"/relay-test","mode":"auto"}}`, "null"},
		{"VLESS-Reality", "vless", vless, `{"network":"tcp","security":"reality","realitySettings":{"serverName":"example.invalid","fingerprint":"chrome","publicKey":"CQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","shortId":"0102030405060708","spiderX":"/"}}`, "null"},
		{"Hysteria2-Random-Noise", "hysteria", `{"address":"127.0.0.1","port":443,"version":2}`, `{"network":"hysteria","security":"tls","tlsSettings":{"serverName":"example.invalid","alpn":["h3"]},"hysteriaSettings":{"version":2,"auth":"fixture"},"finalmask":{"udp":[{"type":"noise","settings":{"noise":[{"rand":"10-20","randRange":"0-255","delay":"10-16"}]}}]}}`, "null"},
		{"Hysteria2-Array-Noise", "hysteria", `{"address":"127.0.0.1","port":443,"version":2}`, `{"network":"hysteria","security":"tls","tlsSettings":{"serverName":"example.invalid","alpn":["h3"]},"hysteriaSettings":{"version":2,"auth":"fixture"},"finalmask":{"udp":[{"type":"noise","settings":{"noise":[{"type":"array","packet":[26,43,60],"delay":"10-16"}]}}]}}`, "null"},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			config := fmt.Sprintf(`{"log":{"loglevel":"error"},"stats":{},"outbounds":[{"tag":"proxy","protocol":%q,"settings":%s,"streamSettings":%s,"mux":%s}]}`, c.protocol, c.settings, c.stream, c.mux)
			controller := NewCoreController(relaySmokeCallback{})
			for i := 0; i < 2; i++ {
				if err := controller.StartLoop(config, 0); err != nil {
					t.Fatal(err)
				}
				if !controller.IsRunning {
					t.Fatal("core not running")
				}
				if err := controller.StopLoop(); err != nil {
					t.Fatal(err)
				}
				if controller.IsRunning {
					t.Fatal("core still running")
				}
			}
		})
	}
}
