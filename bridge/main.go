// The only outbound address is the selected numeric public endpoint. New sockets
// must be protected by our own Android VpnService, including preflight probes.
package main

// #include "nativeapi.h"
import "C"

import (
    "bytes"
    "context"
    "crypto/tls"
    "encoding/binary"
    "errors"
    "io"
    "net"
    "net/http"
    "strconv"
    "strings"
    "sync"
    "sync/atomic"
    "syscall"
    "time"
    "github.com/xjasonlyu/tun2socks/v2/core"
    "github.com/xjasonlyu/tun2socks/v2/core/adapter"
    "github.com/xjasonlyu/tun2socks/v2/core/device/fdbased"
    ss "github.com/xjasonlyu/tun2socks/v2/transport/shadowsocks/core"
    "github.com/xjasonlyu/tun2socks/v2/transport/socks5"
)

type hub struct {
    ctx context.Context
    stop context.CancelFunc
    addr string
    cipher ss.Cipher
    ws *endpoint
    provider *provider
    rx,tx atomic.Int64
    doh *http.Transport
    shutdown func()
    slots chan struct{}
}

var current atomic.Pointer[hub]
var mu sync.Mutex
var denied=errors.New("protected socket unavailable")
func guard(_, _ string, r syscall.RawConn) error {
    ok:=false
    if err:=r.Control(func(fd uintptr){ok=C.guard_socket(C.int(fd))!=0});err!=nil{return err}
    if !ok{return denied}
    return nil
}

func (h *hub) socket(ctx context.Context,_,_ string)(net.Conn,error){
    d:=net.Dialer{Timeout:4*time.Second,Control:guard}
    return d.DialContext(ctx,"tcp4",h.addr)
}
func (h *hub) dial(ctx context.Context, target string) (net.Conn,error) {
    if h.provider!=nil{return h.provider.dial(h.ctx,"tcp",target)}
    if h.ws!=nil{return h.ws.open(ctx,h.socket,target,false)}
    raw,e:=h.socket(ctx,"","")
    if e!=nil{return nil,e}
    c:=h.cipher.StreamConn(raw)
    c.SetWriteDeadline(time.Now().Add(5*time.Second))
    dst:=socks5.ParseAddrString(target)
    if dst==nil{raw.Close();return nil,denied}
    if _,e=c.Write(dst);e!=nil{raw.Close();return nil,e}
    c.SetWriteDeadline(time.Time{})
    return c,nil
}

// DNS is carried over authenticated HTTPS inside the same encrypted transport.
// This also works when a volunteer server does not offer a UDP relay.
func (h *hub) resolve(q []byte) ([]byte,error) {
    reply,err:=h.query(q,"https://cloudflare-dns.com/dns-query")
    if err!=nil && h.ctx.Err()==nil {return h.query(q,"https://dns.google/dns-query")}
    return reply,err
}
func (h *hub) query(q []byte,url string)([]byte,error) {
    req,_:=http.NewRequestWithContext(h.ctx,"POST",url,bytes.NewReader(q))
    req.Header.Set("Accept","application/dns-message")
    req.Header.Set("Content-Type","application/dns-message")
    c:=http.Client{Transport:h.doh,Timeout:6*time.Second,CheckRedirect:func(*http.Request,[]*http.Request)error{return http.ErrUseLastResponse}}
    res,e:=c.Do(req);if e!=nil{return nil,e}
    defer res.Body.Close()
    if res.StatusCode!=200{return nil,denied}
    b,e:=io.ReadAll(io.LimitReader(res.Body,65536))
    if e!=nil||len(b)<12||len(b)>65535||!bytes.Equal(b[:2],q[:2])||b[2]&128==0{return nil,denied}
    return b,nil
}
func (h *hub) serve(c net.Conn, f func()){
    select{case h.slots<-struct{}{}:default:c.Close();return}
    go func(){
        defer func(){<-h.slots}()
        defer c.Close()
        cancel:=context.AfterFunc(h.ctx,func(){c.Close()});defer cancel()
        if h.ctx.Err()==nil{f()}
    }()
}
func (h *hub) dns(c net.Conn,tcp bool) {
    buf:=make([]byte,65537)
    for {
        c.SetDeadline(time.Now().Add(20*time.Second))
        var n int
        var e error
        if tcp{
            if _,e=io.ReadFull(c,buf[:2]);e!=nil{return}
            n=int(binary.BigEndian.Uint16(buf))
            _,e=io.ReadFull(c,buf[:n])
        }else{n,e=c.Read(buf)}
        if e!=nil||n<12{return}
        h.tx.Add(int64(n))
        answer,e:=h.resolve(buf[:n]);if e!=nil{return}
        if tcp{
            binary.BigEndian.PutUint16(buf,uint16(len(answer)))
            copy(buf[2:],answer)
            answer=buf[:2+len(answer)]
        }
        n,e=c.Write(answer);h.rx.Add(int64(n));if e!=nil{return}
    }
}
type meter struct{w io.Writer;n *atomic.Int64}
func(m meter) Write(p []byte)(int,error){n,e:=m.w.Write(p);m.n.Add(int64(n));return n,e}

func(h *hub) HandleTCP(c adapter.TCPConn){
    h.serve(c,func(){
        id:=c.ID()
        target:=net.JoinHostPort(id.LocalAddress.String(),strconv.Itoa(int(id.LocalPort)))
        if target=="10.116.0.1:53"{h.dns(c,true);return}
        r,e:=h.dial(h.ctx,target);if e!=nil{return}
        defer r.Close()
        cancel:=context.AfterFunc(h.ctx,func(){r.Close()});defer cancel()
        go func(){
            io.Copy(meter{r,&h.tx},c)
            if w,ok:=r.(interface{CloseWrite()error});ok{w.CloseWrite()}
            r.SetReadDeadline(time.Now().Add(30*time.Second))
        }()
        io.Copy(meter{c,&h.rx},r)
    })
}
func(h *hub) HandleUDP(c adapter.UDPConn){
    h.serve(c,func(){
        id:=c.ID()
        target:=net.JoinHostPort(id.LocalAddress.String(),strconv.Itoa(int(id.LocalPort)))
        if target=="10.116.0.1:53"{h.dns(c,false);return}
        if h.provider!=nil{
            r,err:=h.provider.dial(h.ctx,"udp",target)
            if err!=nil{return}
            defer r.Close()
            go func(){
                defer c.Close()
                buf:=make([]byte,65536)
                for{
                    n,e:=r.Read(buf);if e!=nil{return}
                    count,e:=c.Write(buf[:n]);h.rx.Add(int64(count));if e!=nil{return}
                }
            }()
            buf:=make([]byte,65536)
            for{
                c.SetReadDeadline(time.Now().Add(45*time.Second))
                n,e:=c.Read(buf);if e!=nil{return}
                count,e:=r.Write(buf[:n]);h.tx.Add(int64(count));if e!=nil{return}
            }
        }
        if h.ws!=nil{
            r,err:=h.ws.open(h.ctx,h.socket,target,true)
            if err==nil{packets(c,r,h.rx.Add,h.tx.Add)}
            return
        }
        dst:=socks5.ParseAddrString(target);if dst==nil{return}
        addr,e:=net.ResolveUDPAddr("udp4",h.addr);if e!=nil{return}
        lc:=net.ListenConfig{Control:guard}
        raw,e:=lc.ListenPacket(h.ctx,"udp4",":0");if e!=nil{return}
        r:=h.cipher.PacketConn(raw);defer r.Close()
        go func(){
            defer c.Close()
            buf:=make([]byte,65536)
            for{
                r.SetReadDeadline(time.Now().Add(45*time.Second))
                n,src,e:=r.ReadFrom(buf);if e!=nil{return}
                if src.String()!=addr.String()||n<=len(dst)||!bytes.Equal(buf[:len(dst)],dst){continue}
                sent,e:=c.Write(buf[len(dst):n]);h.rx.Add(int64(sent));if e!=nil{return}
            }
        }()
        buf:=make([]byte,65536);copy(buf,dst)
        for{
            c.SetReadDeadline(time.Now().Add(45*time.Second))
            n,e:=c.Read(buf[len(dst):]);if e!=nil{return}
            if _,e=r.WriteTo(buf[:n+len(dst)],addr);e!=nil{return}
            h.tx.Add(int64(n))
        }
    })
}

// fd=-1 checks the complete encrypted TCP and HTTPS path before selecting a relay.
//export OpenRelay
func OpenRelay(fd C.int, data *C.char) C.int {
    args:=strings.SplitN(C.GoString(data),"|",3)
    if len(args)!=3{return -1}
    var ws *endpoint
    var cipher ss.Cipher
    var e error
    var providerConn *provider
    if args[1]=="provider"{
        if registered!=nil{return -1}
        providerConn,e=startProvider(args[0],args[2])
    }else if args[1]=="vless"{ws,e=parseEndpoint(args[2])}else{cipher,e=ss.PickCipher(args[1],nil,args[2])}
    if e!=nil{return -1}
    var ctx context.Context
    var stop context.CancelFunc
    if fd<0{ctx,stop=context.WithTimeout(context.Background(),6500*time.Millisecond)}else{ctx,stop=context.WithCancel(context.Background())}
    if providerConn!=nil{
        cancel:=stop
        stop=func(){cancel();providerConn.instance.Close()}
    }
    h:=&hub{provider:providerConn,ctx:ctx,stop:stop,addr:args[0],ws:ws,cipher:cipher,slots:make(chan struct{},450)}
    h.doh=&http.Transport{TLSClientConfig:&tls.Config{MinVersion:tls.VersionTLS12},DialContext:func(ctx context.Context,_,host string)(net.Conn,error){
        if host=="dns.google:443"{return h.dial(ctx,"8.8.8.8:443")}
        return h.dial(ctx,"1.1.1.1:443")
    },IdleConnTimeout:40*time.Second,MaxIdleConnsPerHost:6}
    if fd<0{
        defer stop();defer h.doh.CloseIdleConnections()
        now:=time.Now()
        reply,err:=h.resolve([]byte{0,0,1,0,0,1,0,0,0,0,0,0,7,'e','x','a','m','p','l','e',3,'c','o','m',0,0,1,0,1})
        if err!=nil||reply[3]&15!=0||binary.BigEndian.Uint16(reply[6:])==0{return -1}
        return C.int(1+time.Since(now).Milliseconds())
    }
    mu.Lock();defer mu.Unlock()
    if current.Load()!=nil{stop();return -1}
    dup,e:=syscall.Dup(int(fd));if e!=nil{stop();return -1}
    dev,e:=fdbased.Open(strconv.Itoa(dup),1400,0)
    if e!=nil{syscall.Close(dup);stop();return -1}
    stack,e:=core.CreateStack(&core.Config{LinkEndpoint:dev,TransportHandler:h})
    if e!=nil{dev.Close();stop();return -1}
    h.shutdown=func(){
        h.stop();h.doh.CloseIdleConnections();dev.Close();stack.Close()
    }
    current.Store(h)
    return 0
}

//export CountBytes
func CountBytes(in C.int) C.longlong {
    h:=current.Load();if h==nil{return 0}
    if in!=0{return C.longlong(h.rx.Load())}
    return C.longlong(h.tx.Load())
}

//export CloseRelay
func CloseRelay(){mu.Lock();defer mu.Unlock();if h:=current.Swap(nil);h!=nil{h.shutdown()}}
var registered=protectOutbound(guard)
func main(){}
