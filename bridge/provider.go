package main

import (
 "context"
 "encoding/json"
 "errors"
 "net"
 "strconv"
 "syscall"

 xr "github.com/xtls/xray-core/core"
 xn "github.com/xtls/xray-core/common/net"
 "github.com/xtls/xray-core/transport/internet"
 _ "github.com/xtls/xray-core/app/dispatcher"
 _ "github.com/xtls/xray-core/app/log"
 _ "github.com/xtls/xray-core/app/proxyman/inbound"
 _ "github.com/xtls/xray-core/app/proxyman/outbound"
 _ "github.com/xtls/xray-core/proxy/vless/outbound"
 _ "github.com/xtls/xray-core/proxy/hysteria"
 _ "github.com/xtls/xray-core/transport/internet/hysteria"
 _ "github.com/xtls/xray-core/proxy/shadowsocks_2022"
 _ "github.com/xtls/xray-core/proxy/trojan"
 _ "github.com/xtls/xray-core/proxy/vmess/outbound"
 _ "github.com/xtls/xray-core/transport/internet/grpc"
 _ "github.com/xtls/xray-core/transport/internet/httpupgrade"
 _ "github.com/xtls/xray-core/transport/internet/reality"
 _ "github.com/xtls/xray-core/transport/internet/splithttp"
 _ "github.com/xtls/xray-core/transport/internet/tcp"
 _ "github.com/xtls/xray-core/transport/internet/tls"
 _ "github.com/xtls/xray-core/transport/internet/udp"
 _ "github.com/xtls/xray-core/transport/internet/websocket"
 _ "github.com/xtls/xray-core/main/json"
)

type provider struct{ instance *xr.Instance }
type fields struct{ Protocol, Secret, Network, Security, Flow, Sni, Key, Sid, Fp, Host, Path, Service, Mode, Cipher string; Alpn []string }
type object = map[string]any

func protectOutbound(fn func(string,string,syscall.RawConn)error) error {
 return internet.RegisterDialerController(fn)
}

// Only locally constructed, single-outbound configurations reach the core.
// A provider cannot inject routing rules, local listeners, logging or file paths.
func startProvider(addr, data string) (*provider,error) {
 var p fields
 host,port,e:=net.SplitHostPort(addr)
 invalid:=errors.New("invalid subscription entry")
 if e!=nil || net.ParseIP(host)==nil || json.Unmarshal([]byte(data),&p)!=nil{return nil,invalid}
 n,err:=strconv.Atoi(port)
 if err!=nil || n<1 || n>65535 || p.Secret=="" || p.Sni=="" {return nil,invalid}
 server:=object{"address":host,"port":n}
 settings:=object{}
 switch p.Protocol{
 case "vless","vmess":
    user:=object{"id":p.Secret}
    if p.Protocol=="vless"{user["flow"]=p.Flow;user["encryption"]="none"}else{if p.Cipher=="" {p.Cipher="auto"};user["security"]=p.Cipher}
    server["users"]=[]object{user}
    settings["vnext"]=[]object{server}
 case "hysteria":
    if p.Network!="hysteria" || p.Security!="tls" {return nil,invalid}
    server["version"]=2
    settings=server
 case "shadowsocks":
    if p.Network!="tcp" || p.Security!="none" {return nil,invalid}
    server["method"]=p.Cipher
    server["password"]=p.Secret
    settings=server
 case "trojan":
    server["password"]=p.Secret
    settings["servers"]=[]object{server}
 default:return nil,invalid
 }
 stream:=object{"network":p.Network,"security":p.Security}
 switch p.Security {
 case "tls":
    tls:=object{"serverName":p.Sni,"fingerprint":p.Fp}
    if len(p.Alpn)>0 {tls["alpn"]=p.Alpn}
    stream["tlsSettings"]=tls
 case "none":
    if p.Protocol!="shadowsocks" && p.Protocol!="vmess" {return nil,invalid}
 case "reality":
    if p.Key==""||p.Protocol!="vless"{return nil,invalid}
    stream["realitySettings"]=object{"serverName":p.Sni,"fingerprint":p.Fp,"publicKey":p.Key,"shortId":p.Sid}
 default:return nil,invalid
 }
 switch p.Network {
 case "hysteria":
    if p.Protocol!="hysteria" {return nil,invalid}
    stream["hysteriaSettings"]=object{"version":2,"auth":p.Secret}
 case "tcp":
 case "ws","xhttp","httpupgrade":
    opt:=object{"host":p.Host,"path":p.Path}
    if p.Network=="xhttp" && p.Mode!=""{opt["mode"]=p.Mode}
    stream[p.Network+"Settings"]=opt
 case "grpc":
    stream["grpcSettings"]=object{"serviceName":p.Service,"multiMode":p.Mode=="multi"}
 default:return nil,invalid
 }
 out:=object{"protocol":p.Protocol,"settings":settings,"streamSettings":stream}
 cfg,_:=json.Marshal(object{"log":object{"loglevel":"none"},"outbounds":[]object{out}})
 instance,e:=xr.StartInstance("json",cfg)
 if e!=nil{return nil,e}
 return &provider{instance},nil
}

func (p *provider) dial(ctx context.Context,network,target string)(net.Conn,error){
 dest,e:=xn.ParseDestination(network+":"+target)
 if e!=nil{return nil,e}
 return xr.Dial(ctx,p.instance,dest)
}
