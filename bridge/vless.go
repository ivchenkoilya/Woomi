package main

import (
    "context"
    "crypto/tls"
    "encoding/binary"
    "encoding/hex"
    "errors"
    "io"
    "net"
    "net/http"
    "strconv"
    "strings"
    "time"

    "github.com/gorilla/websocket"
)

// Minimal VLESS v0, one destination per authenticated TLS WebSocket.
// Only the prevalidated numeric endpoint is dialed. No redirects, local
// name resolution, proxy environment or custom trust settings from feeds.
type endpoint struct {
    id []byte
    server, host, path string
}
var invalid = errors.New("invalid VLESS frame or endpoint")
func parseEndpoint(data string) (*endpoint,error) {
    parts:=strings.Split(data,"|")
    if len(parts)!=4 || parts[1]=="" || parts[2]=="" || !strings.HasPrefix(parts[3],"/") {return nil,invalid}
    id,err:=hex.DecodeString(strings.ReplaceAll(parts[0],"-",""))
    if err!=nil || len(id)!=16 {return nil,invalid}
    return &endpoint{id,parts[1],parts[2],parts[3]},nil
}

func (ep *endpoint) header(dst string,udp bool) ([]byte,error) {
    host,port,err:=net.SplitHostPort(dst)
    if err!=nil{return nil,invalid}
    ip:=net.ParseIP(host)
    p,err:=strconv.ParseUint(port,10,16)
    if ip==nil || err!=nil || p==0{return nil,invalid}
    head:=append([]byte{0},ep.id...)
    cmd:=byte(1)
    if udp{cmd=2}
    head=append(head,0,cmd,byte(p>>8),byte(p))
    if v4:=ip.To4();v4!=nil{return append(append(head,1),v4...),nil}
    return append(append(head,3),ip.To16()...),nil
}

type stream struct {
    net.Conn
    ws *websocket.Conn
    part io.Reader
    ready bool
}
func (ep *endpoint) open(ctx context.Context,dial func(context.Context,string,string)(net.Conn,error),target string,udp bool)(net.Conn,error){
    head,err:=ep.header(target,udp)
    if err!=nil{return nil,err}
    d:=websocket.Dialer{
        NetDialContext:dial, HandshakeTimeout:5*time.Second,
        TLSClientConfig:&tls.Config{ServerName:ep.server,MinVersion:tls.VersionTLS12},
    }
    ws,res,e:=d.DialContext(ctx,"wss://"+ep.host+ep.path,http.Header{})
    if e!=nil{if res!=nil{res.Body.Close()};return nil,e}
    ws.SetReadLimit(8<<20)
    s:=&stream{Conn:ws.UnderlyingConn(),ws:ws}
    if _,e=s.Write(head);e!=nil{s.Close();return nil,e}
    return s,nil
}

func (s *stream) Write(b []byte)(int,error){
    if len(b)==0{return 0,nil}
    s.ws.SetWriteDeadline(time.Now().Add(20*time.Second))
    if e:=s.ws.WriteMessage(websocket.BinaryMessage,b);e!=nil{return 0,e}
    return len(b),nil
}
type payload struct{ s *stream }
func (r payload) Read(p []byte)(int,error){
    s:=r.s
    for {
        if s.part==nil {
            kind,reader,e:=s.ws.NextReader()
            if e!=nil{return 0,e}
            if kind!=websocket.BinaryMessage{return 0,invalid}
            s.part=reader
        }
        n,e:=s.part.Read(p)
        if e!=io.EOF{return n,e}
        s.part=nil
        if n>0{return n,nil}
    }
}
func (s *stream) Read(p []byte)(int,error){
    if len(p)==0{return 0,nil}
    src:=payload{s}
    if !s.ready{
        var head [2]byte
        if _,e:=io.ReadFull(src,head[:]);e!=nil{return 0,e}
        if head[0]!=0{return 0,invalid}
        if _,e:=io.CopyN(io.Discard,src,int64(head[1]));e!=nil{return 0,e}
        s.ready=true
    }
    return src.Read(p)
}

// Standard VLESS UDP framing over the same TLS transport. A failed relay
// closes the flow. There is no direct UDP fallback.
func packets(c,r net.Conn,addRx,addTx func(int64)int64){
    defer r.Close()
    go func(){
        defer c.Close()
        buf:=make([]byte,65536)
        for{
            r.SetReadDeadline(time.Now().Add(45*time.Second))
            if _,e:=io.ReadFull(r,buf[:2]);e!=nil{return}
            n:=int(binary.BigEndian.Uint16(buf))
            if n==0{return}
            if _,e:=io.ReadFull(r,buf[:n]);e!=nil{return}
            sent,e:=c.Write(buf[:n]);addRx(int64(sent));if e!=nil{return}
        }
    }()
    buf:=make([]byte,65537)
    for{
        c.SetReadDeadline(time.Now().Add(45*time.Second))
        n,e:=c.Read(buf[2:]);if e!=nil||n==0{return}
        binary.BigEndian.PutUint16(buf,uint16(n))
        if _,e=r.Write(buf[:n+2]);e!=nil{return}
        addTx(int64(n))
    }
}
