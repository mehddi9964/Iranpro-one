use std::{collections::{BTreeMap,HashMap,HashSet},io,net::{IpAddr,SocketAddr},sync::{Arc,atomic::{AtomicU64,Ordering}},time::{Duration,Instant}};
use bytes::{Buf,Bytes,BytesMut};
use futures_util::{SinkExt,StreamExt,stream::{SplitSink,SplitStream}};
use subtle::ConstantTimeEq;
use tokio::{io::{AsyncReadExt,AsyncWriteExt},net::{TcpListener,TcpStream,lookup_host},sync::{Mutex,Notify,Semaphore,OwnedSemaphorePermit,mpsc,oneshot},task::JoinSet,time::{timeout,sleep}};
use tokio_tungstenite::{accept_hdr_async_with_config,WebSocketStream,tungstenite::{Message,protocol::WebSocketConfig,handshake::server::{Request,Response,ErrorResponse}}};

type Ws=WebSocketStream<TcpStream>;
type Sink=Arc<Mutex<SplitSink<Ws,Message>>>;
type Res<T>=Result<T,Box<dyn std::error::Error+Send+Sync>>;
const IDLE:Duration=Duration::from_secs(120);
const FLOW_IDLE:Duration=Duration::from_secs(180);
const STALLED_ACK:Duration=Duration::from_secs(30);
const LANE_READ:Duration=Duration::from_secs(24*3600);
const SEND:Duration=Duration::from_secs(20);
const ACK:u32=0xffffffff;
const FIN_ACK:u32=0xfffffffe;
const PATH:&str="/iranpro-bonding/v2";
fn err(s:&str)->Box<dyn std::error::Error+Send+Sync>{io::Error::new(io::ErrorKind::InvalidData,s).into()}
async fn emit(w:&Sink,msg:Message)->Res<()>{timeout(SEND,async{w.lock().await.send(msg).await}).await??;Ok(())}
async fn packet(w:&Sink,seq:u64,kind:u32,data:&[u8])->Res<()>{
 let mut b=Vec::with_capacity(12+data.len());b.extend_from_slice(&seq.to_be_bytes());b.extend_from_slice(&kind.to_be_bytes());b.extend_from_slice(data);emit(w,Message::Binary(b.into())).await
}
struct Reader{stream:SplitStream<Ws>,sink:Sink,buf:BytesMut}
impl Reader{
 async fn exact(&mut self,n:usize,limit:Duration)->Res<Bytes>{
  let work=async {
   while self.buf.len()<n {
    match self.stream.next().await.ok_or_else(||err("closed"))??{
     Message::Binary(b)=>{if self.buf.len()+b.len()>131072{return Err(err("oversized websocket buffer"));}self.buf.extend_from_slice(&b);}
     Message::Ping(p)=>emit(&self.sink,Message::Pong(p)).await?,
     Message::Pong(_)=>{},
     Message::Close(_)=>return Err(err("closed")),
     _=>return Err(err("binary required"))
    }
   }Ok(self.buf.split_to(n).freeze())
  };
  timeout(limit,work).await?
 }
}
struct Lane{reader:Reader,writer:Sink,_permit:OwnedSemaphorePermit}
#[derive(Clone,PartialEq,Eq)]
struct Hello{host:String,port:u16,count:usize,fast:bool}
struct Pending{hello:Hello,lanes:Vec<Option<Lane>>,created:Instant}
struct State{pending:HashMap<[u8;16],Pending>,active:HashMap<[u8;16],bool>}
struct Server{state:Mutex<State>,token:[u8;32],permits:Arc<Semaphore>,blocked:HashSet<IpAddr>,max:usize,#[cfg(feature="fixture")] fixture:Option<u16>}
impl Server {
 async fn run(self:Arc<Self>,listener:TcpListener)->Res<()>{
  let cleanup=self.clone();tokio::spawn(async move{loop{sleep(Duration::from_secs(1)).await;let mut s=cleanup.state.lock().await;s.pending.retain(|_,p|p.created.elapsed()<Duration::from_secs(12));}});
  loop{let (tcp,_)=listener.accept().await?;let permit=match self.permits.clone().try_acquire_owned(){Ok(p)=>p,Err(_)=>continue};let s=self.clone();
   tokio::spawn(async move{let _=s.handle(tcp,permit).await;});
  }
 }
 async fn handle(self:Arc<Self>,tcp:TcpStream,permit:OwnedSemaphorePermit)->Res<()>{
  tcp.set_nodelay(true)?;
  let cfg=WebSocketConfig::default().max_message_size(Some(65536)).max_frame_size(Some(65536));
  let ws=timeout(Duration::from_secs(8),accept_hdr_async_with_config(tcp,|req:&Request,mut resp:Response|->Result<Response,ErrorResponse>{
   if req.uri().path()!=PATH{let mut e=ErrorResponse::new(Some("Not found".into()));*e.status_mut()=tokio_tungstenite::tungstenite::http::StatusCode::NOT_FOUND;return Err(e);}
   resp.headers_mut().insert("X-IranPro-Bonding","3".parse().unwrap());resp.headers_mut().insert("X-IranPro-Fast","4".parse().unwrap());resp.headers_mut().insert("X-IranPro-Relay","0.6".parse().unwrap());Ok(resp)
  },Some(cfg))).await??;
  let (sink,stream)=ws.split();let writer=Arc::new(Mutex::new(sink));let mut reader=Reader{stream,sink:writer.clone(),buf:BytesMut::new()};
  let parse=async{
   let magic=reader.exact(4,Duration::from_secs(8)).await?;
   if !matches!(&magic[..],b"IPB2"|b"IPB3"|b"IPB4"){return Err(err("protocol"));}
   let token=reader.exact(32,Duration::from_secs(8)).await?;
   if !bool::from(token.as_ref().ct_eq(&self.token)){emit(&writer,Message::Binary(vec![1].into())).await?;return Err(err("auth"));}
   let sid:[u8;16]=reader.exact(16,Duration::from_secs(8)).await?.as_ref().try_into()?;
   let lane=reader.exact(1,Duration::from_secs(8)).await?[0] as usize;
   let count=if &magic[..]==b"IPB2"{2}else{reader.exact(1,Duration::from_secs(8)).await?[0] as usize};
   let n=reader.exact(1,Duration::from_secs(8)).await?[0] as usize;
   if !(2..=5).contains(&count)||lane>=count||n==0||n>253{return Err(err("hello"));}
   let host=String::from_utf8(reader.exact(n,Duration::from_secs(8)).await?.to_vec())?;
   let port=reader.exact(2,Duration::from_secs(8)).await?.get_u16();
   if !matches!(port,80|443)||!host.bytes().all(|c|c.is_ascii_alphanumeric()||matches!(c,b'.'|b':'|b'-')){return Err(err("destination"));}
   Ok((sid,lane,Hello{host,port,count,fast:&magic[..]==b"IPB4"}))
  };
  let (sid,index,hello)=timeout(Duration::from_secs(8),parse).await??;
  let mut lane=Some(Lane{reader,writer:writer.clone(),_permit:permit});
  let complete={
   let mut st=self.state.lock().await;
   if st.active.contains_key(&sid){return Err(err("duplicate session"));}
   if !st.pending.contains_key(&sid){
    let fast_count=st.pending.values().filter(|x|x.hello.fast).count()+st.active.values().filter(|x|**x).count();
    if st.pending.len()+st.active.len()>=self.max||(hello.fast&&fast_count>=4){drop(st);emit(&writer,Message::Binary(vec![2].into())).await?;return Ok(());}
    st.pending.insert(sid,Pending{hello:hello.clone(),lanes:(0..hello.count).map(|_|None).collect(),created:Instant::now()});
   }
   let p=st.pending.get_mut(&sid).unwrap();
   if p.hello!=hello||p.lanes[index].is_some(){return Err(err("lane mismatch"));}
   p.lanes[index]=lane.take();
   if p.lanes.iter().all(Option::is_some){let p=st.pending.remove(&sid).unwrap();st.active.insert(sid,hello.fast);Some(p.lanes.into_iter().map(Option::unwrap).collect::<Vec<_>>())}else{None}
  };
  if let Some(lanes)=complete{
   let result=async{
    let dest=match self.dial(&hello).await{Ok(d)=>d,Err(_)=>{for l in &lanes{let _=emit(&l.writer,Message::Binary(vec![4].into())).await;}return Err(err("destination unavailable"));}};
    for l in &lanes{emit(&l.writer,Message::Binary(vec![0].into())).await?;}
    relay(lanes,dest,hello.fast).await
   }.await;
   self.state.lock().await.active.remove(&sid);result
  }else{Ok(())}
 }
 async fn dial(&self,hello:&Hello)->Res<TcpStream>{
  #[cfg(feature="fixture")]
  if let Some(p)=self.fixture{if hello.host=="example.test"&&hello.port==443{return Ok(TcpStream::connect((std::net::Ipv4Addr::LOCALHOST,p)).await?);}}
  let all:Vec<_>=timeout(Duration::from_secs(5),lookup_host((hello.host.as_str(),hello.port))).await??.collect();
  if all.is_empty()||all.iter().any(|a|!public(a.ip())||self.blocked.contains(&a.ip())){return Err(err("nonpublic destination"));}
  for a in all.into_iter().take(4){if let Ok(Ok(s))=timeout(Duration::from_secs(5),TcpStream::connect(a)).await{s.set_nodelay(true)?;return Ok(s);}}
  Err(err("dial"))
 }
}
fn public(ip:IpAddr)->bool{match ip{
 IpAddr::V4(a)=>{let [x,y,z,_]=a.octets();!(x==0||x==10||x==127||x>=224||(x==100&&(64..=127).contains(&y))||(x==169&&y==254)||(x==172&&(16..=31).contains(&y))||(x==192&&(y==168||y==0&&z<=2||y==88&&z==99))||(x==198&&(y==18||y==19||y==51&&z==100))||(x==203&&y==0&&z==113))},
 IpAddr::V6(a)=>{let s=a.segments();(s[0]&0xe000)==0x2000&&s[0]!=0x2002&&!(s[0]==0x2001&&(s[1]<=0x01ff||s[1]==0xdb8))&&s[0]!=0x3fff}
}}
#[derive(Clone)]struct Frame{seq:u64,data:Bytes}
struct Score{ready:bool,inflight:usize,rtt:f64,jitter:f64,used:usize}
struct Schedule{lanes:Vec<Score>,pending:BTreeMap<u64,(usize,usize,Instant)>,cursor:usize}
struct Scheduler{state:Mutex<Schedule>,wake:Notify,fast:bool}
impl Scheduler{
 fn new(n:usize,fast:bool)->Self{Self{state:Mutex::new(Schedule{lanes:(0..n).map(|_|Score{ready:true,inflight:0,rtt:50.,jitter:0.,used:0}).collect(),pending:BTreeMap::new(),cursor:0}),wake:Notify::new(),fast}}
 async fn choose(&self,seq:u64,len:usize)->Res<usize>{
  timeout(IDLE,async{loop{
   let notified=self.wake.notified();
   {
    let mut s=self.state.lock().await;
    let lead_ok=!self.fast||s.pending.first_key_value().map_or(true,|(&old,_)|seq.saturating_sub(old)<4*1024*1024);
    if lead_ok {
     let n=s.lanes.len();let mut best=None;let mut rank=f64::INFINITY;
     for j in 0..n{let i=(s.cursor+j)%n;let l=&s.lanes[i];
      if !l.ready||(self.fast&&l.inflight+len>1024*1024){continue;}
      // An unused healthy lane is tried first. Thereafter use measured ACK delay and queued bytes.
      let cost=if !self.fast{j as f64}else if l.used==0{-1.}else{(l.rtt+l.jitter*0.5)*(1.+l.inflight as f64/32768.)};
      if cost<rank{rank=cost;best=Some(i);}
     }
     if let Some(i)=best{let l=&mut s.lanes[i];l.ready=false;l.used+=1;if self.fast{l.inflight+=len;s.pending.insert(seq,(i,len,Instant::now()));}s.cursor=(i+1)%n;return Ok(i);}
    }
   }
   notified.await;
  }}).await?
 }
 async fn written(&self,i:usize){self.state.lock().await.lanes[i].ready=true;self.wake.notify_one();}
 async fn stalled(&self)->bool{self.state.lock().await.pending.values().any(|(_,_,t)|t.elapsed()>=STALLED_ACK)}
 async fn ack(&self,i:usize,seq:u64)->Res<()>{
  let mut s=self.state.lock().await;let (lane,len,start)=s.pending.remove(&seq).ok_or_else(||err("unknown ack"))?;if lane!=i{return Err(err("wrong ack lane"));}
  let l=&mut s.lanes[i];l.inflight=l.inflight.saturating_sub(len);let sample=start.elapsed().as_secs_f64()*1000.;l.jitter=l.jitter*0.8+(sample-l.rtt).abs()*0.2;l.rtt=l.rtt*0.8+sample*0.2;self.wake.notify_one();Ok(())
 }
}
type Upload=(usize,Frame,oneshot::Sender<()>);
struct Activity{start:Instant,last:AtomicU64}
impl Activity{
 fn new()->Self{Self{start:Instant::now(),last:AtomicU64::new(0)}}
 fn touch(&self){self.last.store(self.start.elapsed().as_millis() as u64,Ordering::Relaxed);}
 fn idle(&self)->bool{(self.start.elapsed().as_millis() as u64).saturating_sub(self.last.load(Ordering::Relaxed))>=FLOW_IDLE.as_millis() as u64}
}
async fn relay(lanes:Vec<Lane>,dest:TcpStream,fast:bool)->Res<()>{
 let n=lanes.len();let chunk=if fast{32768}else{16384};let window=if fast{8*1024*1024}else{2*1024*1024};
 let activity=Arc::new(Activity::new());let (mut dr,mut dw)=dest.into_split();let scheduler=Arc::new(Scheduler::new(n,fast));let (tx,mut rx)=mpsc::channel::<Upload>(16);
 let mut tasks=JoinSet::<Res<()>>::new();let mut senders=Vec::new();let mut ping_tasks=JoinSet::<()>::new();
 for (i,Lane{mut reader,writer,_permit}) in lanes.into_iter().enumerate(){
  let (q,mut recv)=mpsc::channel::<Frame>(2);senders.push(q);let wr=writer.clone();let sch=scheduler.clone();let act=activity.clone();
  // Permit remains held until the receive task exits; writer owns its own socket half.
  tasks.spawn(async move{while let Some(f)=recv.recv().await{packet(&wr,f.seq,f.data.len() as u32,&f.data).await?;if !f.data.is_empty(){act.touch();}if f.data.is_empty(){return Ok(());}sch.written(i).await;}Err(err("writer closed"))});
  let sch=scheduler.clone();let up=tx.clone();let w=writer.clone();let act=activity.clone();
  tasks.spawn(async move{
   let _permit=_permit;let mut remote_fin=false;let mut own_fin_ack=false;
   loop{
    let mut h=reader.exact(12,LANE_READ).await?;let seq=h.get_u64();let size=h.get_u32();
    if fast&&size==ACK{sch.ack(i,seq).await?;continue;}
    if fast&&size==FIN_ACK{if own_fin_ack{return Err(err("duplicate fin ack"));}own_fin_ack=true;if remote_fin{return Ok(());}continue;}
    if remote_fin||size as usize>chunk{return Err(err("frame length"));}
    let data=reader.exact(size as usize,IDLE).await?;if size>0{act.touch();}let (done,accepted)=oneshot::channel();
    timeout(IDLE,up.send((i,Frame{seq,data},done))).await?.map_err(|_|err("upload closed"))?;
    timeout(IDLE,accepted).await??;
    if fast{packet(&w,seq,if size==0{FIN_ACK}else{ACK},&[]).await?;if size==0{remote_fin=true;if own_fin_ack{return Ok(());}}}else if size==0{return Ok(());}
   }
  });
  ping_tasks.spawn(async move{loop{sleep(Duration::from_secs(20)).await;if emit(&writer,Message::Ping(Bytes::new())).await.is_err(){break;}}});
 }
 drop(tx);
 let sch=scheduler.clone();let act=activity.clone();
 tasks.spawn(async move{
  let mut seq=0u64;let mut buf=vec![0;chunk];
  loop{let size=dr.read(&mut buf).await?;if size>0{act.touch();}
   if size==0{for q in &senders{timeout(IDLE,q.send(Frame{seq,data:Bytes::new()})).await?.map_err(|_|err("lane closed"))?;}return Ok(());}
   let i=sch.choose(seq,size).await?;timeout(IDLE,senders[i].send(Frame{seq,data:Bytes::copy_from_slice(&buf[..size])})).await?.map_err(|_|err("lane closed"))?;seq+=size as u64;
  }
 });
 tasks.spawn(async move{
  let mut pending=BTreeMap::<u64,Bytes>::new();let mut next=0u64;let mut end=None;let mut finished=vec![false;n];let mut bytes=0usize;
  while let Some((i,f,done))=rx.recv().await{
   if finished[i]||f.seq<next||f.seq-next>window as u64{return Err(err("sequence"));}
   if f.data.is_empty(){if end.is_some_and(|x|x!=f.seq){return Err(err("fin mismatch"));}end=Some(f.seq);finished[i]=true;}
   else{
    if pending.contains_key(&f.seq)||bytes+f.data.len()>window||end.is_some_and(|e|f.seq.saturating_add(f.data.len() as u64)>e){return Err(err("window"));}
    bytes+=f.data.len();pending.insert(f.seq,f.data);
    while let Some(b)=pending.remove(&next){next+=b.len() as u64;bytes-=b.len();timeout(IDLE,dw.write_all(&b)).await??;}
   }
   if finished.iter().all(|v|*v){if end!=Some(next)||!pending.is_empty(){return Err(err("missing bytes"));}timeout(IDLE,dw.shutdown()).await??;let _=done.send(());return Ok(());}
   let _=done.send(());
  }Err(err("upload closed"))
 });
 let mut result=Ok(());
 let mut tick=tokio::time::interval(Duration::from_secs(2));
 while !tasks.is_empty(){tokio::select!{
  t=tasks.join_next()=>{match t{Some(Ok(Ok(())))=>{},Some(Ok(Err(e)))=>{result=Err(e);break;},Some(Err(e))=>{result=Err(e.into());break;},None=>break}},
  _=tick.tick()=>{if activity.idle()||scheduler.stalled().await{result=Err(err("flow idle or stalled ACK"));break;}}
 }}
 tasks.abort_all();ping_tasks.abort_all();while tasks.join_next().await.is_some(){}while ping_tasks.join_next().await.is_some(){}result
}
fn args()->Res<(SocketAddr,Server)>{
 let mut argv=std::env::args().skip(1);let mut listen="127.0.0.1".to_string();let mut port=18443;let mut max=16;let mut token_file=None;let mut blocked=HashSet::new();
 #[cfg(feature="fixture")]let mut fixture=None;
 while let Some(k)=argv.next(){let v=argv.next().ok_or_else(||err("missing argument"))?;match k.as_str(){
 "--listen"=>listen=v,"--port"=>port=v.parse()?,"--max-flows"=>max=v.parse()?,"--token-file"=>token_file=Some(v),"--blocked"=>{blocked.insert(v.parse::<IpAddr>()?);},
 #[cfg(feature="fixture")]"--fixture-destination-port"=>fixture=Some(v.parse()?),
 _=>return Err(err("unsupported argument"))
 }}
 let ip:IpAddr=listen.parse()?;if !ip.is_loopback()||!(1..=32).contains(&max){return Err(err("loopback/capacity required"));}
 let raw=std::fs::read_to_string(token_file.ok_or_else(||err("token-file required"))?)?;let raw=raw.trim();if raw.len()!=64||!raw.bytes().all(|c|c.is_ascii_hexdigit()){return Err(err("invalid token"));}
 let mut token=[0;32];for i in 0..32{token[i]=u8::from_str_radix(&raw[i*2..i*2+2],16)?;}
 Ok((SocketAddr::new(ip,port),Server{state:Mutex::new(State{pending:HashMap::new(),active:HashMap::new()}),token,permits:Arc::new(Semaphore::new((max*5+8).min(48))),blocked,max,#[cfg(feature="fixture")]fixture}))
}
#[tokio::main(flavor="multi_thread",worker_threads=2)]
async fn main()->Res<()>{let (address,server)=args()?;let l=TcpListener::bind(address).await?;println!("IranPro Bond Rust 0.6 ready {}",l.local_addr()?);Arc::new(server).run(l).await}
#[cfg(test)]mod tests{
 use super::*;
 #[test]fn safe_addresses(){for s in ["127.0.0.1","169.254.169.254","10.0.0.1","100.64.1.1","192.0.2.1","224.1.1.1","::1","fc00::1","::ffff:8.8.8.8","2001:db8::1"]{assert!(!public(s.parse().unwrap()),"{s}");}for s in ["8.8.8.8","1.1.1.1","2606:4700:4700::1111"]{assert!(public(s.parse().unwrap()));}}
 #[test]fn flow_activity() {let a=Activity{start:Instant::now()-FLOW_IDLE,last:AtomicU64::new(0)};assert!(a.idle());a.touch();assert!(!a.idle());}
 #[tokio::test]async fn all_five_and_ack(){let s=Scheduler::new(5,true);for i in 0..5{assert_eq!(s.choose((i*32768) as u64,32768).await.unwrap(),i);s.written(i).await;}for i in 0..5{s.ack(i,(i*32768) as u64).await.unwrap();}assert!(s.ack(0,0).await.is_err());let i=s.choose(999999,32768).await.unwrap();s.written(i).await;assert!(!s.stalled().await);s.state.lock().await.pending.get_mut(&999999).unwrap().2=Instant::now()-STALLED_ACK;assert!(s.stalled().await);}
}
