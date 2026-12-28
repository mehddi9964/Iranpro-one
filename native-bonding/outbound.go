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
 "sort"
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
 Fallback string `json:"fallback,omitempty"`
}
type dialFunc func(context.Context,string,M.Socksaddr)(net.Conn,error)
type metrics struct {
 counters
 active, failures, fallback atomic.Int64
 mu sync.Mutex
 lanes [2]string
 selected [2]string
 pings [2]int64
 tested,total int
}
var latest atomic.Pointer[metrics]
func (s *metrics) set(i int,value string){s.mu.Lock();s.lanes[i]=value;s.mu.Unlock()}
func Status()string{
 s:=latest.Load();if s==nil{return "{}"}
 s.mu.Lock();lanes,tags,pings,tested,total:=s.lanes,s.selected,s.pings,s.tested,s.total;s.mu.Unlock()
 b,_:=json.Marshal(struct{Lanes [2]string `json:"lanes"`; Tags [2]string `json:"tags"`; Pings [2]int64 `json:"pings"`; Tested,Total int; Up,Down [2]uint64; Active,Failures,Fallback int64}{
 lanes,tags,pings,tested,total,[2]uint64{s.up[0].Load(),s.up[1].Load()},[2]uint64{s.down[0].Load(),s.down[1].Load()},s.active.Load(),s.failures.Load(),s.fallback.Load()})
 return string(b)
}
type Outbound struct {
 outbound.Adapter
 manager adapter.OutboundManager
 tags []string
 host string
 port uint16
 token []byte
 candidates []adapter.Outbound
 fallbackTag string
 fallbackOutbound adapter.Outbound
 selection atomic.Pointer[routeSelection]
 scanNow chan struct{}
 firstScan chan struct{}
 firstReady sync.Once
 scanCursor int
 stats *metrics
 ctx context.Context
 cancel context.CancelFunc
 retries atomic.Int64
 permits chan struct{}
}
func RegisterOutbound(registry *outbound.Registry){outbound.Register[Options](registry,Type,NewOutbound)}
var hostRE=regexp.MustCompile(`^[A-Za-z0-9][A-Za-z0-9.-]{0,251}[A-Za-z0-9]$`)
var destRE=regexp.MustCompile(`^[A-Za-z0-9.:-]{1,253}$`)
type routeScore struct{index int;ms int64}
type routeSelection struct{good []routeScore}
func NewOutbound(ctx context.Context,_ adapter.Router,_ log.ContextLogger,tag string,opt Options)(adapter.Outbound,error){
 secret,e:=hex.DecodeString(opt.Token)
 if e!=nil||len(secret)!=32||opt.ServerPort==0||!hostRE.MatchString(opt.Server)||len(opt.Outbounds)<1||len(opt.Outbounds)>200{return nil,errors.New("invalid IranPro Bonding configuration")}
 seen:=map[string]bool{}
 for _,t:=range opt.Outbounds{if t==""||t==tag||seen[t]{return nil,errors.New("invalid Bonding lane tags")};seen[t]=true}
 fallback:=opt.Fallback;if fallback==""{fallback=opt.Outbounds[0]};if fallback==tag{return nil,errors.New("invalid Bonding fallback")}
 deps:=append([]string(nil),opt.Outbounds...);if !seen[fallback]{deps=append(deps,fallback)}
 life,cancel:=context.WithCancel(ctx)
 return &Outbound{Adapter:outbound.NewAdapter(Type,tag,[]string{N.NetworkTCP},deps),manager:service.FromContext[adapter.OutboundManager](ctx),tags:opt.Outbounds,fallbackTag:fallback,host:opt.Server,port:opt.ServerPort,token:secret,stats:&metrics{lanes:[2]string{"probing","probing"},pings:[2]int64{-1,-1},total:len(opt.Outbounds)},ctx:life,cancel:cancel,permits:make(chan struct{},12),scanNow:make(chan struct{},1),firstScan:make(chan struct{})},nil
}
func (o *Outbound) Start(stage adapter.StartStage,scope *adapter.Scope)error{
 switch stage{
 case adapter.StartStateStart:
  for _,tag:=range o.tags{lane,ok:=o.manager.Outbound(tag);if !ok{return errors.New("Bonding candidate not found")};o.candidates=append(o.candidates,lane)}
  fallback,ok:=o.manager.Outbound(o.fallbackTag);if !ok{return errors.New("Bonding fallback not found")};o.fallbackOutbound=fallback
  latest.Store(o.stats);scope.Add(func()error{o.cancel();latest.CompareAndSwap(o.stats,nil);return nil})
 case adapter.StartStateStarted:go o.scanLoop()
 }
 return nil
}
func (o *Outbound) scanLoop(){
 first:=true
 for{
  o.scan()
  if first{o.firstReady.Do(func(){close(o.firstScan)});first=false}
  delay:=time.Minute
  if s:=o.selection.Load();s!=nil&&len(s.good)>=2{delay=5*time.Minute}
  timer:=time.NewTimer(delay)
  select{case <-o.ctx.Done():timer.Stop();return;case <-o.scanNow:timer.Stop();case <-timer.C:}
 }
}
func (o *Outbound) scan(){
 // Probe in small batches; stop once two usable lanes are found. Keep throughput probes off.
 // WSS HTTP Upgrade checks the actual relay path and TLS, then immediately closes without payload.
 const batch=4
 ordering:=make([]int,0,len(o.candidates));seen:=map[int]bool{}
 if prev:=o.selection.Load();prev!=nil{for _,r:=range prev.good{ordering=append(ordering,r.index);seen[r.index]=true}}
 // Inspect at most 24 candidates per scan and rotate through the rest on later scans.
 // This avoids excessive handshakes on large imported subscriptions.
 limit:=min(24,len(o.candidates));visited:=0
 for len(ordering)<limit&&visited<len(o.candidates){i:=o.scanCursor%len(o.candidates);o.scanCursor=(o.scanCursor+1)%len(o.candidates);visited++;if !seen[i]{ordering=append(ordering,i);seen[i]=true}}
 var good []routeScore
 o.stats.mu.Lock();o.stats.tested=0;o.stats.mu.Unlock()
 roots:=adapter.RootPoolFromContext(o.ctx)
 for start:=0;start<len(ordering)&&len(good)<2;start+=batch{
  if o.ctx.Err()!=nil{return}
  end:=min(start+batch,len(ordering));ch:=make(chan routeScore,end-start)
  for _,i:=range ordering[start:end]{go func(){
   ctx,cancel:=context.WithTimeout(o.ctx,5*time.Second);defer cancel()
   began:=time.Now();ws,e:=dialWSS(ctx,o.host,o.port,o.candidates[i].DialContext,roots,func(string){})
   ms:=int64(-1);if e==nil{ms=max(1,time.Since(began).Milliseconds());_ = ws.CloseNow()}
   ch<-routeScore{i,ms}
  }()}
  for range end-start{
   r:=<-ch;o.stats.mu.Lock();o.stats.tested++;o.stats.mu.Unlock()
   if r.ms<0{continue}
   good=append(good,r)
   sort.SliceStable(good,func(i,j int)bool{return good[i].ms<good[j].ms})
   if len(good)>2{good=good[:2]}
   o.selection.Store(&routeSelection{good:append([]routeScore(nil),good...)})
   if len(good)>=2{o.firstReady.Do(func(){close(o.firstScan)})}
  }
 }
 o.selection.Store(&routeSelection{good:append([]routeScore(nil),good...)})
 o.stats.mu.Lock()
 o.stats.selected=[2]string{};o.stats.pings=[2]int64{-1,-1}
 for i,r:=range good{o.stats.selected[i]=o.tags[r.index];o.stats.pings[i]=r.ms;o.stats.lanes[i]="ready"}
 if len(good)==1{o.stats.lanes[1]="only-one"}
 if len(good)==0{o.stats.lanes=[2]string{"unavailable","unavailable"}}
 o.stats.mu.Unlock()
}
func (o *Outbound) ListenPacket(context.Context,M.Socksaddr)(net.PacketConn,error){return nil,errors.New("Bonding supports TCP only")}
func (o *Outbound) DialContext(ctx context.Context,network string,destination M.Socksaddr)(net.Conn,error){
 if N.NetworkName(network)!=N.NetworkTCP{return nil,errors.New("Bonding supports TCP only")}
 fallback:=func()(net.Conn,error){
  o.stats.fallback.Add(1)
  if sel:=o.selection.Load();sel!=nil&&len(sel.good)>0{return o.candidates[sel.good[0].index].DialContext(ctx,network,destination)}
  return o.fallbackOutbound.DialContext(ctx,network,destination)
 }
 if destination.Port!=80&&destination.Port!=443{return fallback()}
 if o.selection.Load()==nil{timer:=time.NewTimer(5500*time.Millisecond);defer timer.Stop();select{case <-o.firstScan:case <-timer.C:case <-ctx.Done():return nil,ctx.Err()}}
 sel:=o.selection.Load();if sel==nil||len(sel.good)<2||time.Now().UnixNano()<o.retries.Load(){return fallback()}
 select{case o.permits<-struct{}{}:default:return fallback()}
 flow,cancel:=context.WithCancel(o.ctx)
 var dialers [2]dialFunc
 for i,r:=range sel.good{dialers[i]=o.candidates[r.index].DialContext}
 roots:=adapter.RootPoolFromContext(o.ctx)
 lanes,e:=dialPair(ctx,flow,o.host,o.port,o.token,destination,dialers,roots,o.stats)
 if e!=nil{cancel();<-o.permits;o.stats.failures.Add(1);o.retries.Store(time.Now().Add(20*time.Second).UnixNano());select{case o.scanNow<-struct{}{}:default:};if ctx.Err()!=nil{return nil,ctx.Err()};return fallback()}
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
func dialWSS(ctx context.Context,host string,port uint16,dial dialFunc,roots *x509.CertPool,set func(string))(*websocket.Conn,error){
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
 if e!=nil{if response!=nil{set(fmt.Sprintf("http-%d",response.StatusCode))}else if ctx.Err()!=nil&&stage.Load().(string)=="route-dial"{set(routeStage(ctx.Err()))}else{set(stage.Load().(string))};return nil,e}
 return ws,nil
}
func openLane(ctx,flow context.Context,host string,port uint16,token []byte,id [16]byte,index int,target string,targetPort uint16,dial dialFunc,roots *x509.CertPool,stats *metrics)(net.Conn,error){
 stats.set(index,"dialing")
 ws,e:=dialWSS(ctx,host,port,dial,roots,func(stage string){stats.set(index,stage)})
 if e!=nil{return nil,e}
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
