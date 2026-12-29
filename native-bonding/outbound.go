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
 MaxPaths int `json:"max_paths,omitempty"`
 SmartPing bool `json:"smart_ping,omitempty"`
}
type dialFunc func(context.Context,string,M.Socksaddr)(net.Conn,error)
type metrics struct {
 counters
 active, failures, fallback atomic.Int64
 mu sync.Mutex
 lanes [5]string
 selected [5]string
 pings [5]int64
 tested,total int
 healthy,v3Healthy,activeMax,fastHealthy int
 flowCounts [6]int
 activePaths,fastActive atomic.Int64
 desired atomic.Int32
 maxPaths int
 scanNow chan struct{}
}
var latest atomic.Pointer[metrics]
func (s *metrics) set(i int,value string){s.mu.Lock();s.lanes[i]=value;s.mu.Unlock()}
// SetPaths only changes new flows; existing sessions remain untouched.
func SetPaths(n int32){if s:=latest.Load();s!=nil{s.desired.Store(int32(max(2,min(s.maxPaths,int(n)))))}}
func Refresh(){if s:=latest.Load();s!=nil{select{case s.scanNow<-struct{}{}:default:}}}
func Status()string{
 s:=latest.Load();if s==nil{return "{}"}
 s.mu.Lock();lanes,tags,pings,tested,total,healthy,v3Healthy,activeMax,fastHealthy:=s.lanes,s.selected,s.pings,s.tested,s.total,s.healthy,s.v3Healthy,s.activeMax,s.fastHealthy;s.mu.Unlock()
 b,_:=json.Marshal(struct{Lanes [5]string `json:"lanes"`; Tags [5]string `json:"tags"`; Pings [5]int64 `json:"pings"`; Tested,Total,Healthy,V3Healthy,ActiveMax,FastHealthy int; DesiredPaths int32; Up,Down [5]uint64; Active,Failures,Fallback,ActivePaths,FastActive int64}{
 lanes,tags,pings,tested,total,healthy,v3Healthy,activeMax,fastHealthy,s.desired.Load(),[5]uint64{s.up[0].Load(),s.up[1].Load(),s.up[2].Load(),s.up[3].Load(),s.up[4].Load()},[5]uint64{s.down[0].Load(),s.down[1].Load(),s.down[2].Load(),s.down[3].Load(),s.down[4].Load()},s.active.Load(),s.failures.Load(),s.fallback.Load(),s.activePaths.Load(),s.fastActive.Load()})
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
 maxPaths int
 laneMu sync.Mutex
 lanesInUse int
 fastFlows int
}
func RegisterOutbound(registry *outbound.Registry){outbound.Register[Options](registry,Type,NewOutbound)}
var hostRE=regexp.MustCompile(`^[A-Za-z0-9][A-Za-z0-9.-]{0,251}[A-Za-z0-9]$`)
var destRE=regexp.MustCompile(`^[A-Za-z0-9.:-]{1,253}$`)
type routeScore struct{index int;ms int64;v3,fast bool}
type routeSelection struct{good []routeScore}
func v3Count(good []routeScore)int{n:=0;for _,r:=range good{if r.v3{n++}};return n}
func fastCount(good []routeScore)int{n:=0;for _,r:=range good{if r.fast{n++}};return n}
func enough(good []routeScore,want int)bool{if want==2{return len(good)>=2};return v3Count(good)>=want}
func chosen(good []routeScore,want int)[]routeScore{
 if want>2{v:=make([]routeScore,0,len(good));for _,r:=range good{if r.v3{v=append(v,r)}};if len(v)>=3{return v[:min(len(v),want)]}}
 out:=append([]routeScore(nil),good...);sort.SliceStable(out,func(i,j int)bool{return out[i].ms<out[j].ms});return out[:min(2,len(out))]
}
func NewOutbound(ctx context.Context,_ adapter.Router,_ log.ContextLogger,tag string,opt Options)(adapter.Outbound,error){
 secret,e:=hex.DecodeString(opt.Token)
 if e!=nil||len(secret)!=32||opt.ServerPort==0||!hostRE.MatchString(opt.Server)||len(opt.Outbounds)<1||len(opt.Outbounds)>200{return nil,errors.New("invalid IranPro Bonding configuration")}
 seen:=map[string]bool{}
 for _,t:=range opt.Outbounds{if t==""||t==tag||seen[t]{return nil,errors.New("invalid Bonding lane tags")};seen[t]=true}
 fallback:=opt.Fallback;if fallback==""{fallback=opt.Outbounds[0]};if fallback==tag{return nil,errors.New("invalid Bonding fallback")}
 deps:=append([]string(nil),opt.Outbounds...);if !seen[fallback]{deps=append(deps,fallback)}
 if opt.MaxPaths==0{opt.MaxPaths=2};if opt.MaxPaths<2||opt.MaxPaths>5{return nil,errors.New("invalid max paths")}
 life,cancel:=context.WithCancel(ctx)
 scan:=make(chan struct{},1)
 stats:=&metrics{lanes:[5]string{"probing","probing"},pings:[5]int64{-1,-1,-1,-1,-1},total:len(opt.Outbounds),maxPaths:opt.MaxPaths,scanNow:scan}
 stats.desired.Store(int32(opt.MaxPaths));if opt.SmartPing{stats.desired.Store(2)}
 return &Outbound{Adapter:outbound.NewAdapter(Type,tag,[]string{N.NetworkTCP},deps),manager:service.FromContext[adapter.OutboundManager](ctx),tags:opt.Outbounds,fallbackTag:fallback,host:opt.Server,port:opt.ServerPort,token:secret,stats:stats,ctx:life,cancel:cancel,maxPaths:opt.MaxPaths,permits:make(chan struct{},12),scanNow:scan,firstScan:make(chan struct{})},nil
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
  if s:=o.selection.Load();s!=nil&&(enough(s.good,o.maxPaths)||(len(s.good)>=2&&v3Count(s.good)==0)){delay=5*time.Minute}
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
 for start:=0;start<len(ordering)&&!enough(good,o.maxPaths);start+=batch{
  if o.ctx.Err()!=nil{return}
  end:=min(start+batch,len(ordering));ch:=make(chan routeScore,end-start)
  for _,i:=range ordering[start:end]{go func(){
   ctx,cancel:=context.WithTimeout(o.ctx,5*time.Second);defer cancel()
   began:=time.Now();ws,v3,fast,e:=dialWSS(ctx,o.host,o.port,o.candidates[i].DialContext,roots,func(string){})
   ms:=int64(-1);if e==nil{ms=max(1,time.Since(began).Milliseconds());_ = ws.CloseNow()}
   ch<-routeScore{i,ms,v3,fast}
  }()}
  for range end-start{
   r:=<-ch;o.stats.mu.Lock();o.stats.tested++;o.stats.mu.Unlock()
   if r.ms<0{continue}
   good=append(good,r)
   sort.SliceStable(good,func(i,j int)bool{if good[i].fast!=good[j].fast{return good[i].fast};if o.maxPaths>2&&good[i].v3!=good[j].v3{return good[i].v3};return good[i].ms<good[j].ms})
   if len(good)>o.maxPaths{good=good[:o.maxPaths]}
   o.selection.Store(&routeSelection{good:append([]routeScore(nil),good...)})
   if len(good)>=2{o.firstReady.Do(func(){close(o.firstScan)})}
  }
 }
 o.selection.Store(&routeSelection{good:append([]routeScore(nil),good...)})
 o.stats.mu.Lock()
 o.stats.healthy=len(good);o.stats.v3Healthy=v3Count(good);o.stats.fastHealthy=fastCount(good);o.stats.selected=[5]string{};o.stats.pings=[5]int64{-1,-1,-1,-1,-1};o.stats.lanes=[5]string{}
 for i,r:=range good{o.stats.selected[i]=o.tags[r.index];o.stats.pings[i]=r.ms;o.stats.lanes[i]="ready"}
 if len(good)==1{o.stats.lanes[1]="only-one"}
 if len(good)==0{o.stats.lanes=[5]string{"unavailable","unavailable"}}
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
 if s:=o.selection.Load();s==nil||len(s.good)<2{timer:=time.NewTimer(5500*time.Millisecond);defer timer.Stop();select{case <-o.firstScan:case <-timer.C:case <-ctx.Done():return nil,ctx.Err()}}
 sel:=o.selection.Load();if sel==nil||len(sel.good)<2||time.Now().UnixNano()<o.retries.Load(){return fallback()}
 select{case o.permits<-struct{}{}:default:return fallback()}
 flow,cancel:=context.WithCancel(o.ctx)
 want:=max(2,min(o.maxPaths,int(o.stats.desired.Load())));routes:=chosen(sel.good,want);count:=len(routes);fast:=fastCount(routes)==count
 // Cap live lane sockets across all flows; reduce the number of paths under load.
 o.laneMu.Lock();if o.fastFlows>=4{fast=false};budget:=24;if fast{budget=40};count=min(count,budget-o.lanesInUse);if count<2{o.laneMu.Unlock();cancel();<-o.permits;return fallback()};o.lanesInUse+=count;if fast{o.fastFlows++};o.laneMu.Unlock()
 release:=func(){o.laneMu.Lock();o.lanesInUse-=count;if fast{o.fastFlows--};o.laneMu.Unlock();<-o.permits}
 dialers:=make([]dialFunc,count)
 for i,r:=range routes[:count]{dialers[i]=o.candidates[r.index].DialContext}
 roots:=adapter.RootPoolFromContext(o.ctx)
 began:=time.Now();lanes,e:=dialLanes(ctx,flow,o.host,o.port,o.token,destination,dialers,roots,o.stats,fast)
 // A busy or older relay can reject fast mode. Retry the compatible protocol once
 // for a quick rejection, rather than dropping the whole connection.
 if e!=nil&&fast&&ctx.Err()==nil&&time.Since(began)<4*time.Second{
  o.laneMu.Lock();o.fastFlows--;fast=false;o.laneMu.Unlock()
  lanes,e=dialLanes(ctx,flow,o.host,o.port,o.token,destination,dialers,roots,o.stats,false)
 }
 if e!=nil{cancel();release();o.stats.failures.Add(1);o.retries.Store(time.Now().Add(20*time.Second).UnixNano());select{case o.scanNow<-struct{}{}:default:};if ctx.Err()!=nil{return nil,ctx.Err()};return fallback()}
 o.stats.active.Add(1);o.stats.activePaths.Add(int64(count));if fast{o.stats.fastActive.Add(1)};o.stats.mu.Lock();o.stats.flowCounts[count]++;o.stats.activeMax=max(o.stats.activeMax,count);o.stats.mu.Unlock()
 return newBondedConn(flow,cancel,lanes,&o.stats.counters,func(){o.stats.active.Add(-1);o.stats.activePaths.Add(-int64(count));if fast{o.stats.fastActive.Add(-1)};o.stats.mu.Lock();o.stats.flowCounts[count]--;for n:=5;n>=0;n--{if n==0||o.stats.flowCounts[n]>0{o.stats.activeMax=n;break}};o.stats.mu.Unlock();release()},fast),nil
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
func dialLanes(ctx,flow context.Context,host string,port uint16,token []byte,dest M.Socksaddr,dialers []dialFunc,roots *x509.CertPool,stats *metrics,fast bool)([]net.Conn,error){
 lanes:=make([]net.Conn,len(dialers))
 target:=dest.AddrString();if !destRE.MatchString(target){return lanes,errors.New("invalid destination")}
 var id [16]byte;if _,e:=rand.Read(id[:]);e!=nil{return lanes,e}
 handshake,cancel:=context.WithTimeout(ctx,18*time.Second);defer cancel()
 ch:=make(chan result,len(dialers))
 for i:=range dialers{idx:=i;go func(){
  // Each underlying outbound receives separate metadata instead of sharing the flow state.
  laneCtx,_:=adapter.ExtendContext(handshake)
  c,e:=openLane(laneCtx,flow,host,port,token,id,idx,len(dialers),fast,target,dest.Port,dialers[idx],roots,stats)
  ch<-result{idx,c,e}
 }()}
 var first error
 for range len(dialers){r:=<-ch;if r.e!=nil{if first==nil{first=r.e};cancel()}else{lanes[r.i]=r.c}}
 if first!=nil{for _,c:=range lanes{if c!=nil{_ = c.Close()}};return nil,first}
 return lanes,nil
}
func dialWSS(ctx context.Context,host string,port uint16,dial dialFunc,roots *x509.CertPool,set func(string))(*websocket.Conn,bool,bool,error){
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
 if e!=nil{if response!=nil{set(fmt.Sprintf("http-%d",response.StatusCode))}else if ctx.Err()!=nil&&stage.Load().(string)=="route-dial"{set(routeStage(ctx.Err()))}else{set(stage.Load().(string))};return nil,false,false,e}
 return ws,response!=nil&&response.Header.Get("X-IranPro-Bonding")=="3",response!=nil&&response.Header.Get("X-IranPro-Fast")=="4",nil
}
func openLane(ctx,flow context.Context,host string,port uint16,token []byte,id [16]byte,index,count int,fast bool,target string,targetPort uint16,dial dialFunc,roots *x509.CertPool,stats *metrics)(net.Conn,error){
 stats.set(index,"dialing")
 ws,_,fastOK,e:=dialWSS(ctx,host,port,dial,roots,func(stage string){stats.set(index,stage)})
 if e!=nil{return nil,e}
 if fast&&!fastOK{_ = ws.CloseNow();return nil,errors.New("fast protocol not advertised by relay")}
 ws.SetReadLimit(65536)
 conn:=websocket.NetConn(flow,ws,websocket.MessageBinary)
 ok:=false;defer func(){if !ok{_ = ws.CloseNow()}}()
 deadline,_:=ctx.Deadline();_ = conn.SetDeadline(deadline)
 stop:=context.AfterFunc(ctx,func(){_ = ws.CloseNow()});defer stop()
 hello:=make([]byte,0,56+len(target));if fast{hello=append(hello,[]byte("IPB4")...)}else if count>2{hello=append(hello,[]byte("IPB3")...)}else{hello=append(hello,[]byte("IPB2")...)};hello=append(hello,token...);hello=append(hello,id[:]...);hello=append(hello,byte(index));if fast||count>2{hello=append(hello,byte(count))};hello=append(hello,byte(len(target)));hello=append(hello,[]byte(target)...);hello=binary.BigEndian.AppendUint16(hello,targetPort)
 if e=fullWrite(conn,hello);e!=nil{stats.set(index,"relay-io");return nil,e}
 var ack [1]byte;if _,e=io.ReadFull(conn,ack[:]);e!=nil{stats.set(index,"relay-timeout");return nil,e}
 if ack[0]!=0{stats.set(index,fmt.Sprintf("relay-%d",ack[0]));return nil,errors.New("relay rejected")}
 if !stop(){return nil,errors.New("handshake canceled")}
 _ = conn.SetDeadline(time.Time{});ok=true;stats.set(index,"connected");return conn,nil
}
