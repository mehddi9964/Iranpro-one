// SPDX-License-Identifier: GPL-3.0-or-later
package iranprobond

import (
 "context"
 "crypto/rand"
 "crypto/tls"
 "crypto/x509"
 "encoding/binary"
 "encoding/hex"
 "encoding/json"
 "errors"
 "fmt"
 "io"
 "net"
 "net/http"
 "net/netip"
 "net/url"
 "regexp"
 "strconv"
 "sync"
 "sync/atomic"
 "time"

 "github.com/coder/websocket"
 "github.com/sagernet/sing-box/adapter"
 "github.com/sagernet/sing-box/adapter/outbound"
 "github.com/sagernet/sing-box/log"
 M "github.com/sagernet/sing/common/metadata"
 N "github.com/sagernet/sing/common/network"
 "github.com/sagernet/sing/service"
)

const Type = "iranpro-bond"
const path = "/iranpro-bonding/v2"
type Options struct {
 Server string `json:"server"`
 ServerPort uint16 `json:"server_port"`
 Token string `json:"token"`
 Outbounds []string `json:"outbounds"`
}
type dialFunc func(context.Context,string,M.Socksaddr)(net.Conn,error)
type metrics struct {
 counters
 active, failures, fallback atomic.Int64
 mu sync.Mutex
 lanes [2]string
}
var latest atomic.Pointer[metrics]
func (s *metrics) set(i int,value string){s.mu.Lock();s.lanes[i]=value;s.mu.Unlock()}
func Status()string{
 s:=latest.Load();if s==nil{return "{}"}
 s.mu.Lock();lanes:=s.lanes;s.mu.Unlock()
 b,_:=json.Marshal(struct{Lanes [2]string `json:"lanes"`; Up,Down [2]uint64; Active,Failures,Fallback int64}{
 lanes,[2]uint64{s.up[0].Load(),s.up[1].Load()},[2]uint64{s.down[0].Load(),s.down[1].Load()},s.active.Load(),s.failures.Load(),s.fallback.Load()})
 return string(b)
}
type Outbound struct {
 outbound.Adapter
 manager adapter.OutboundManager
 tags []string
 host string
 port uint16
 token []byte
 lanes [2]adapter.Outbound
 stats *metrics
 ctx context.Context
 cancel context.CancelFunc
 retries atomic.Int64
 permits chan struct{}
}
func RegisterOutbound(registry *outbound.Registry){outbound.Register[Options](registry,Type,NewOutbound)}
var hostRE=regexp.MustCompile(`^[A-Za-z0-9][A-Za-z0-9.-]{0,251}[A-Za-z0-9]$`)
var destRE=regexp.MustCompile(`^[A-Za-z0-9.:-]{1,253}$`)
func NewOutbound(ctx context.Context,_ adapter.Router,_ log.ContextLogger,tag string,opt Options)(adapter.Outbound,error){
 secret,e:=hex.DecodeString(opt.Token)
 if e!=nil||len(secret)!=32||opt.ServerPort==0||!hostRE.MatchString(opt.Server)||len(opt.Outbounds)!=2||opt.Outbounds[0]==opt.Outbounds[1]||opt.Outbounds[0]==tag||opt.Outbounds[1]==tag{return nil,errors.New("invalid IranPro Bonding configuration")}
 life,cancel:=context.WithCancel(ctx)
 return &Outbound{Adapter:outbound.NewAdapter(Type,tag,[]string{N.NetworkTCP},opt.Outbounds),manager:service.FromContext[adapter.OutboundManager](ctx),tags:opt.Outbounds,host:opt.Server,port:opt.ServerPort,token:secret,stats:&metrics{lanes:[2]string{"ready","ready"}},ctx:life,cancel:cancel,permits:make(chan struct{},12)},nil
}
func (o *Outbound) Start(stage adapter.StartStage,scope *adapter.Scope)error{
 if stage!=adapter.StartStateStart{return nil}
 for i,tag:=range o.tags{lane,ok:=o.manager.Outbound(tag);if !ok{return errors.New("Bonding lane not found")};o.lanes[i]=lane}
 latest.Store(o.stats);scope.Add(func()error{o.cancel();latest.CompareAndSwap(o.stats,nil);return nil});return nil
}
func (o *Outbound) ListenPacket(context.Context,M.Socksaddr)(net.PacketConn,error){return nil,errors.New("Bonding supports TCP only")}
func (o *Outbound) DialContext(ctx context.Context,network string,destination M.Socksaddr)(net.Conn,error){
 if N.NetworkName(network)!=N.NetworkTCP{return nil,errors.New("Bonding supports TCP only")}
 fallback:=func()(net.Conn,error){o.stats.fallback.Add(1);return o.lanes[0].DialContext(ctx,network,destination)}
 if destination.Port!=80&&destination.Port!=443{return fallback()}
 if time.Now().UnixNano()<o.retries.Load(){return fallback()}
 select{case o.permits<-struct{}{}:default:return fallback()}
 flow,cancel:=context.WithCancel(o.ctx)
 var dialers [2]dialFunc
 for i:=range o.lanes{dialers[i]=o.lanes[i].DialContext}
 // Use the very same Android certificate store as all other sing-box TLS outbounds.
 roots:=adapter.RootPoolFromContext(o.ctx)
 lanes,e:=dialPair(ctx,flow,o.host,o.port,o.token,destination,dialers,roots,o.stats)
 if e!=nil{cancel();<-o.permits;o.stats.failures.Add(1);o.retries.Store(time.Now().Add(20*time.Second).UnixNano());if ctx.Err()!=nil{return nil,ctx.Err()};return fallback()}
 o.stats.active.Add(1)
 return newBondedConn(flow,cancel,lanes,&o.stats.counters,func(){o.stats.active.Add(-1);<-o.permits}),nil
}
type result struct {i int;c net.Conn;e error}
func tlsStage(e error)string{
 var unknown x509.UnknownAuthorityError;var name x509.HostnameError;var invalid x509.CertificateInvalidError
 if errors.As(e,&unknown){return "tls-ca"}
 if errors.As(e,&name){return "tls-host"}
 if errors.As(e,&invalid){return "tls-cert"}
 if errors.Is(e,context.DeadlineExceeded){return "tls-timeout"}
 if errors.Is(e,io.EOF)||errors.Is(e,io.ErrUnexpectedEOF){return "tls-eof"}
 var n net.Error;if errors.As(e,&n)&&n.Timeout(){return "tls-timeout"}
 return "tls-error"
}
func routeStage(e error)string{
 var dns *net.DNSError;if errors.As(e,&dns){return "route-dns"}
 if errors.Is(e,context.Canceled){return "canceled"}
 if errors.Is(e,context.DeadlineExceeded){return "route-timeout"}
 var n net.Error;if errors.As(e,&n)&&n.Timeout(){return "route-timeout"}
 return "route-dial"
}
func dialPair(ctx,flow context.Context,host string,port uint16,token []byte,dest M.Socksaddr,dialers [2]dialFunc,roots *x509.CertPool,stats *metrics)([2]net.Conn,error){
 var lanes [2]net.Conn
 target:=dest.AddrString();if !destRE.MatchString(target){return lanes,errors.New("invalid destination")}
 var id [16]byte;if _,e:=rand.Read(id[:]);e!=nil{return lanes,e}
 handshake,cancel:=context.WithTimeout(ctx,18*time.Second);defer cancel()
 ch:=make(chan result,2)
 for i:=range dialers{idx:=i;go func(){
  // Each underlying outbound receives separate metadata instead of sharing the flow state.
  laneCtx,_:=adapter.ExtendContext(handshake)
  c,e:=openLane(laneCtx,flow,host,port,token,id,idx,target,dest.Port,dialers[idx],roots,stats)
  ch<-result{idx,c,e}
 }()}
 var first error
 for range 2{r:=<-ch;if r.e!=nil{if first==nil{first=r.e};cancel()}else{lanes[r.i]=r.c}}
 if first!=nil{for _,c:=range lanes{if c!=nil{_ = c.Close()}};return [2]net.Conn{},first}
 return lanes,nil
}
func openLane(ctx,flow context.Context,host string,port uint16,token []byte,id [16]byte,index int,target string,targetPort uint16,dial dialFunc,roots *x509.CertPool,stats *metrics)(net.Conn,error){
 stats.set(index,"dialing")
 addr:=net.JoinHostPort(host,strconv.Itoa(int(port)))
 u:=url.URL{Scheme:"wss",Host:addr,Path:path}
 var stage atomic.Value;stage.Store("route-dial")
 cfg:=&tls.Config{ServerName:host,MinVersion:tls.VersionTLS12,RootCAs:roots}
 transport:=&http.Transport{Proxy:nil,ForceAttemptHTTP2:false,DisableKeepAlives:true,
 TLSClientConfig:cfg,
 DialTLSContext:func(c context.Context,network,requested string)(net.Conn,error){
  if requested!=addr{return nil,errors.New("unexpected relay address")}
  connect:=func(target M.Socksaddr)(net.Conn,error){
   // An early VLESS connection must write the TLS ClientHello before its remote dial completes.
   // Preserve the flow's sing-box metadata; do not make a direct network connection.
   cc,_:=adapter.ExtendContext(ctx);cc,cancel:=context.WithTimeout(cc,7*time.Second);defer cancel()
   raw,e:=dial(cc,N.NetworkTCP,target);if e!=nil{stage.Store(routeStage(e));return nil,e}
   tlsConn:=tls.Client(raw,cfg.Clone())
   if e=tlsConn.HandshakeContext(cc);e!=nil{_ = raw.Close();stage.Store(tlsStage(e));return nil,e}
   stage.Store("wss-upgrade");return tlsConn,nil
  }
  connection,e:=connect(M.ParseSocksaddrHostPort(host,port));if e==nil{return connection,nil}
  first:=stage.Load().(string)
  if first=="tls-ca"||first=="tls-host"||first=="tls-cert"||ctx.Err()!=nil{return nil,e}
  // Retry a resolved address through the SAME lane, keeping the original TLS SNI and verification.
  router:=service.FromContext[adapter.DNSRouter](ctx)
  if router==nil{return nil,e}
  resolveCtx,cancel:=context.WithTimeout(ctx,3*time.Second)
  addresses,de:=router.Lookup(resolveCtx,host,adapter.DNSQueryOptions{});cancel()
  if de!=nil||len(addresses)==0{stage.Store(first);return nil,e}
  var ip netip.Addr
  for _,candidate:=range addresses{if candidate.IsValid()&&candidate.Is4(){ip=candidate;break}}
  if !ip.IsValid(){ip=addresses[0]}
  if !ip.IsValid(){return nil,e}
  return connect(M.SocksaddrFrom(ip,port))
 }}
 defer transport.CloseIdleConnections()
 client:=&http.Client{Transport:transport,CheckRedirect:func(*http.Request,[]*http.Request)error{return http.ErrUseLastResponse}}
 ws,response,e:=websocket.Dial(ctx,u.String(),&websocket.DialOptions{HTTPClient:client,CompressionMode:websocket.CompressionDisabled})
 if e!=nil{if response!=nil{stats.set(index,fmt.Sprintf("http-%d",response.StatusCode))}else if ctx.Err()!=nil&&stage.Load().(string)=="route-dial"{stats.set(index,routeStage(ctx.Err()))}else{stats.set(index,stage.Load().(string))};return nil,e}
 ws.SetReadLimit(65536)
 conn:=websocket.NetConn(flow,ws,websocket.MessageBinary)
 ok:=false;defer func(){if !ok{_ = ws.CloseNow()}}()
 deadline,_:=ctx.Deadline();_ = conn.SetDeadline(deadline)
 stop:=context.AfterFunc(ctx,func(){_ = ws.CloseNow()});defer stop()
 hello:=make([]byte,0,56+len(target));hello=append(hello,[]byte("IPB2")...);hello=append(hello,token...);hello=append(hello,id[:]...);hello=append(hello,byte(index),byte(len(target)));hello=append(hello,[]byte(target)...);hello=binary.BigEndian.AppendUint16(hello,targetPort)
 if e=fullWrite(conn,hello);e!=nil{stats.set(index,"relay-io");return nil,e}
 var ack [1]byte;if _,e=io.ReadFull(conn,ack[:]);e!=nil{stats.set(index,"relay-timeout");return nil,e}
 if ack[0]!=0{stats.set(index,fmt.Sprintf("relay-%d",ack[0]));return nil,errors.New("relay rejected")}
 if !stop(){return nil,errors.New("handshake canceled")}
 _ = conn.SetDeadline(time.Time{});ok=true;stats.set(index,"connected");return conn,nil
}
