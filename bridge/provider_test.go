package main
import("testing"; "encoding/json";"encoding/base64")
func TestProviderConfig(t *testing.T) {
 f:=fields{Protocol:"vless",Network:"tcp",Security:"reality",Flow:"xtls-rprx-vision",Secret:"00112233-4455-4677-8899-aabbccddeeff",Key:base64.RawURLEncoding.EncodeToString([]byte("12345678901234567890123456789012")),Sid:"aa",Sni:"example.org",Fp:"chrome"}
 for _,network:=range []string{"tcp","ws","grpc","xhttp","httpupgrade"}{
    if network!="tcp"{f.Network=network;f.Security="tls";f.Flow="";f.Path="/";f.Host=f.Sni}
    data,_:=json.Marshal(f)
    p,e:=startProvider("192.0.2.1:443",string(data))
    if e!=nil{t.Fatal(network,e)}
    p.instance.Close()
 }
 if _,e:=startProvider("127.0.0.1:443","{}");e==nil{t.Fatal("untyped configuration")}
}

func TestExtraProfiles(t *testing.T){
 for _,f:=range []fields{
    {Protocol:"hysteria",Network:"hysteria",Security:"tls",Sni:"example.org",Secret:"test"},
    {Protocol:"shadowsocks",Network:"tcp",Security:"none",Sni:"example.org",Cipher:"2022-blake3-aes-128-gcm",Secret:base64.StdEncoding.EncodeToString([]byte("0123456789abcdef"))},
    {Protocol:"vmess",Network:"ws",Security:"none",Sni:"example.org",Path:"/",Secret:"00112233-4455-4677-8899-aabbccddeeff"},
    {Protocol:"trojan",Network:"grpc",Security:"tls",Sni:"example.org",Secret:"test",Alpn:[]string{"h2"}},
 }{
    data,_:=json.Marshal(f)
    p,e:=startProvider("192.0.2.1:443",string(data))
    if e!=nil{t.Fatal(f.Protocol,e)}
    p.instance.Close()
 }
}
