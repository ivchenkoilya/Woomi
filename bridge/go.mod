module woomi.local/bridge

go 1.27.0

require github.com/xtls/xray-core v1.260327.1-0.20261109052709-676eaf66f8f0

// Match tun2socks 2.6.0's UDP forwarder ABI. Xray only supplies user-space outbounds.
replace gvisor.dev/gvisor => gvisor.dev/gvisor v0.0.0-20250523182742-eede7a881b20

require github.com/gorilla/websocket v1.5.3

require github.com/xjasonlyu/tun2socks/v2 v2.6.0

require (
	github.com/google/btree v1.1.3 // indirect
	golang.org/x/crypto v0.38.0 // indirect
	golang.org/x/sys v0.33.0 // indirect
	golang.org/x/time v0.11.0 // indirect
	gvisor.dev/gvisor v0.0.0-20250523182742-eede7a881b20 // indirect
)
