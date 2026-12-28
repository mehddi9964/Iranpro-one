package iranprobond

import (
 "bytes"
 "context"
 "crypto/x509"
 "encoding/hex"
 "io"
 "net"
 "os"
 "path/filepath"
 "strconv"
 "strings"
 "sync/atomic"
 "testing"
 "time"

 M "github.com/sagernet/sing/common/metadata"
)

func TestNativeRelay(t *testing.T){
 dir:=os.Getenv("IRANPRO_BOND_FIXTURE")
 if dir==""{t.Skip("relay fixture not configured")}
 p,e:=os.ReadFile(filepath.Join(dir,"ports"));if e!=nil{t.Fatal(e)}
 parts:=strings.Fields(string(p));port,e:=strconv.Atoi(parts[0]);if e!=nil{t.Fatal(e)}
 pem,e:=os.ReadFile(filepath.Join(dir,"cert.pem"));if e!=nil{t.Fatal(e)};roots:=x509.NewCertPool();if !roots.AppendCertsFromPEM(pem){t.Fatal("fixture certificate")}
 token,_:=hex.DecodeString(strings.Repeat("01",32))
 var calls [2]atomic.Int64
 var dialers [2]dialFunc
 for i:=range dialers{idx:=i;dialers[i]=func(c context.Context,n string,d M.Socksaddr)(net.Conn,error){
  if d.AddrString()!="relay.test"||d.Port!=uint16(port){t.Errorf("unexpected lane destination %s",d.String())}
  calls[idx].Add(1);return (&net.Dialer{}).DialContext(c,n,net.JoinHostPort("127.0.0.1",strconv.Itoa(port)))
 }}
 ctx,cancel:=context.WithTimeout(context.Background(),30*time.Second);defer cancel()
 flow,stop:=context.WithCancel(context.Background());defer stop()
 stats:=&metrics{}
 lanes,e:=dialPair(ctx,flow,"relay.test",uint16(port),token,M.ParseSocksaddrHostPort("example.test",443),dialers,roots,stats);if e!=nil{t.Fatal(e,stats.lanes)}
 b:=newBondedConn(flow,stop,lanes,&stats.counters,nil);defer b.Close()
 _=b.SetDeadline(time.Now().Add(20*time.Second))
 data:=make([]byte,2*1024*1024);for i:=range data{data[i]=byte(i*31+i/253)}
 written:=make(chan error,1)
 go func(){e:=fullWrite(b,data);if e==nil{e=b.CloseWrite()};written<-e}()
 response,e:=io.ReadAll(b);if e!=nil{t.Fatal(e)};if e=<-written;e!=nil{t.Fatal(e)}
 if !bytes.Equal(response,data){t.Fatalf("stream mismatch %d/%d",len(response),len(data))}
 for i:=range calls{if calls[i].Load()!=1||stats.up[i].Load()==0||stats.down[i].Load()==0{t.Fatal("both lanes not used")}}
 if stats.up[0].Load()+stats.up[1].Load()!=uint64(len(data))||stats.down[0].Load()+stats.down[1].Load()!=uint64(len(data)){t.Fatal("byte counters")}
 t.Log("PASS native direct outbound dialers, WSS 0.2, 2 MiB ordered duplex, both lanes, half-close")
 bad,_:=hex.DecodeString(strings.Repeat("99",32))
 badFlow,badStop:=context.WithCancel(context.Background());defer badStop()
 _,e=dialPair(ctx,badFlow,"relay.test",uint16(port),bad,M.ParseSocksaddrHostPort("example.test",443),dialers,roots,&metrics{})
 if e==nil{t.Fatal("invalid token accepted")}
 t.Log("PASS native invalid relay token denied")
}
func TestReorderRejectsDuplicate(t *testing.T){
 a,b:=net.Pipe();defer a.Close();defer b.Close()
 ch:=make(chan frame,2);ch<-frame{offset:1,data:[]byte{2},lane:0};ch<-frame{offset:1,data:[]byte{3},lane:1}
 if e:=reorder(context.Background(),ch,a);e==nil{t.Fatal("duplicate accepted")}
}
