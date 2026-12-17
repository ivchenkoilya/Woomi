package main
import (
    "testing"
    "bytes"
    "net/http/httptest"
    "net/http"
    "github.com/gorilla/websocket"
    "io"
)
func TestFrames(t *testing.T){
    ep,e:=parseEndpoint("00112233-4455-6677-8899-aabbccddeeff|vpn.example.org|vpn.example.org|/path")
    if e!=nil{t.Fatal(e)}
    h,e:=ep.header("8.8.8.8:443",false)
    if e!=nil||!bytes.Equal(h[17:],[]byte{0,1,1,187,1,8,8,8,8}){t.Fatal("IPv4")}
    h,e=ep.header("[2001:db8::1]:53",true)
    if e!=nil||len(h)!=38||h[18]!=2||h[21]!=3{t.Fatal("IPv6")}
    if _,e=ep.header("arbitrary.test:443",false);e==nil{t.Fatal("unexpected DNS")}
    u:=websocket.Upgrader{}
    server:=httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter,r *http.Request){
        ws,err:=u.Upgrade(w,r,nil);if err!=nil{return}
        defer ws.Close()
        for _,chunk:=range [][]byte{{0},{2,78},{79,1,2},{3}}{
            if ws.WriteMessage(websocket.BinaryMessage,chunk)!=nil{return}
        }
    }))
    defer server.Close()
    ws,_,err:=websocket.DefaultDialer.Dial("ws"+server.URL[4:],nil)
    if err!=nil{t.Fatal(err)}
    defer ws.Close()
    s:=&stream{Conn:ws.UnderlyingConn(),ws:ws}
    b:=make([]byte,3)
    if _,e=io.ReadFull(s,b);e!=nil||!bytes.Equal(b,[]byte{1,2,3}){t.Fatal("fragmented reply",e)}
}
