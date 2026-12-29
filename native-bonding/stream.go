// SPDX-License-Identifier: GPL-3.0-or-later
package iranprobond

import (
 "context"
 "encoding/binary"
 "errors"
 "io"
 "net"
 "sync"
 "sync/atomic"
 "time"
)

const chunk = 16384
const window = 2*1024*1024
const fastChunk = 32768
const fastWindow = 8*1024*1024
const ackFrame uint32 = 0xffffffff
const finAck uint32 = 0xfffffffe
const idle = 120*time.Second
const laneReadIdle = 10*time.Minute

type frame struct { offset uint64; data []byte; lane int; control uint32 }
type counters struct { up, down [5]atomic.Uint64 }
type bondedConn struct {
 read, write net.Conn
 readPump, writePump net.Conn
 lanes []net.Conn
 cancel context.CancelFunc
 ctx context.Context
 closeOnce sync.Once
 onClose func()
 stats *counters
 fast bool
}
func newBondedConn(ctx context.Context,cancel context.CancelFunc,lanes []net.Conn,stats *counters,onClose func(),fast bool) *bondedConn {
 r,rp:=net.Pipe();w,wp:=net.Pipe()
 b:=&bondedConn{read:r,write:w,readPump:rp,writePump:wp,lanes:lanes,ctx:ctx,cancel:cancel,stats:stats,onClose:onClose,fast:fast}
 go b.run()
 return b
}
func (b *bondedConn) Read(p []byte)(int,error){return b.read.Read(p)}
func (b *bondedConn) Write(p []byte)(int,error){return b.write.Write(p)}
func (b *bondedConn) CloseWrite()error{return b.write.Close()}
func (b *bondedConn) CloseRead()error{return b.read.Close()}
func (b *bondedConn) LocalAddr()net.Addr{return b.lanes[0].LocalAddr()}
func (b *bondedConn) RemoteAddr()net.Addr{return b.lanes[0].RemoteAddr()}
func (b *bondedConn) SetDeadline(t time.Time)error{_ = b.read.SetReadDeadline(t);return b.write.SetWriteDeadline(t)}
func (b *bondedConn) SetReadDeadline(t time.Time)error{return b.read.SetReadDeadline(t)}
func (b *bondedConn) SetWriteDeadline(t time.Time)error{return b.write.SetWriteDeadline(t)}
func (b *bondedConn) Close()error{
 _ = b.read.Close();_ = b.write.Close();b.finish();return nil
}
func (b *bondedConn) finish(){
 b.closeOnce.Do(func(){
  b.cancel();_ = b.readPump.Close();_ = b.writePump.Close()
  for _,c:=range b.lanes{_ = c.Close()}
  if b.onClose!=nil{b.onClose()}
 })
}
func fullWrite(w io.Writer,p []byte)error{for len(p)>0{n,e:=w.Write(p);if e!=nil{return e};if n<=0||n>len(p){return io.ErrShortWrite};p=p[n:]};return nil}
func writeFrame(c net.Conn,f frame,buffer []byte)error{
 p:=buffer[:12+len(f.data)];binary.BigEndian.PutUint64(p,f.offset);binary.BigEndian.PutUint32(p[8:],uint32(len(f.data)));copy(p[12:],f.data)
 _=c.SetWriteDeadline(time.Now().Add(idle));return fullWrite(c,p)
}
func writeControl(c net.Conn,offset uint64,kind uint32)error{
 var p [12]byte;binary.BigEndian.PutUint64(p[:],offset);binary.BigEndian.PutUint32(p[8:],kind)
 _=c.SetWriteDeadline(time.Now().Add(idle));return fullWrite(c,p[:])
}
func readFrame(c net.Conn,maxChunk int,fast bool)(frame,error){
 var p [12]byte;_ = c.SetReadDeadline(time.Now().Add(laneReadIdle));if _,e:=io.ReadFull(c,p[:]);e!=nil{return frame{},e}
 n:=binary.BigEndian.Uint32(p[8:]);if fast&&(n==ackFrame||n==finAck){return frame{offset:binary.BigEndian.Uint64(p[:]),control:n},nil};if n>uint32(maxChunk){return frame{},errors.New("frame length")}
 f:=frame{offset:binary.BigEndian.Uint64(p[:]),data:make([]byte,int(n))};_,e:=io.ReadFull(c,f.data);return f,e
}
func (b *bondedConn) run(){
 // On a normal half-close preserve EOF on the reader; closing its own pipe
 // before it observes EOF can turn a successful transfer into ErrClosedPipe.
 normal:=false
 defer func(){if normal{b.finish()}else{_ = b.Close()}}()
 frameSize,recvWindow:=chunk,window;if b.fast{frameSize,recvWindow=fastChunk,fastWindow}
 queues:=make([]chan frame,len(b.lanes));for i:=range queues{queues[i]=make(chan frame,8)}
 ready:=make(chan int,len(b.lanes));for i:=range queues{ready<-i}
 // A bounded scheduling lead prevents a blocked writer from allowing fast lanes
 // to run arbitrarily far ahead. This bounds local queued skew, not network RTT.
 var skewMu sync.Mutex;pendingOffsets:=make(map[uint64]int);progress:=make(chan struct{},1)
 locks:=make([]sync.Mutex,len(b.lanes))
 mark:=func(lane int,offset uint64){if !b.fast{return};skewMu.Lock();pendingOffsets[offset]=lane;skewMu.Unlock()}
 ack:=func(lane int,offset uint64)error{skewMu.Lock();v,ok:=pendingOffsets[offset];if ok&&v==lane{delete(pendingOffsets,offset)};skewMu.Unlock();if !ok||v!=lane{return errors.New("invalid ack")};select{case progress<-struct{}{}:default:};return nil}
 waitLead:=func(offset uint64)error{if !b.fast{return nil};for{skewMu.Lock();blocked:=false;for p:=range pendingOffsets{if offset>=p&&offset-p>=uint64(recvWindow/2){blocked=true;break}};skewMu.Unlock();if !blocked{return nil};select{case <-progress:case <-b.ctx.Done():return b.ctx.Err()}}}
 incoming:=make(chan frame,16)
 done:=make(chan error,2+2*len(b.lanes))
 send:=func(q chan frame,f frame)error{select{case q<-f:return nil;case <-b.ctx.Done():return b.ctx.Err()}}
 worker:=func(fn func()error){go func(){done<-fn()}()}
 worker(func()error{
  var offset uint64;buf:=make([]byte,frameSize)
  for{n,e:=b.writePump.Read(buf);if n>0{
   if e:=waitLead(offset);e!=nil{return e};var lane int;select{case lane=<-ready:case <-b.ctx.Done():return b.ctx.Err()};mark(lane,offset)
   if se:=send(queues[lane],frame{offset:offset,data:append([]byte(nil),buf[:n]...)});se!=nil{return se};offset+=uint64(n)
  };if e!=nil{if !errors.Is(e,io.EOF){return e};for _,q:=range queues{if se:=send(q,frame{offset:offset});se!=nil{return se}};return nil}}
 })
 for i:=range b.lanes{
  idx:=i
  worker(func()error{buffer:=make([]byte,12+frameSize);for{select{case <-b.ctx.Done():return b.ctx.Err();case f:=<-queues[idx]:
   locks[idx].Lock();e:=writeFrame(b.lanes[idx],f,buffer);locks[idx].Unlock();if e!=nil{return e};b.stats.up[idx].Add(uint64(len(f.data)));if len(f.data)==0{return nil};select{case ready<-idx:case <-b.ctx.Done():return b.ctx.Err()}
  }}})
  worker(func()error{remoteFin,ownFinAck:=false,false;for{f,e:=readFrame(b.lanes[idx],frameSize,b.fast);if e!=nil{return e};f.lane=idx
   if f.control==ackFrame{if e=ack(idx,f.offset);e!=nil{return e};continue}
   if f.control==finAck{if ownFinAck{return errors.New("duplicate fin ack")};ownFinAck=true;if remoteFin{return nil};continue}
   if remoteFin{return errors.New("data after fin")}
   b.stats.down[idx].Add(uint64(len(f.data)));if e=send(incoming,f);e!=nil{return e}
   if b.fast{kind:=ackFrame;if len(f.data)==0{kind=finAck;remoteFin=true};locks[idx].Lock();e=writeControl(b.lanes[idx],f.offset,kind);locks[idx].Unlock();if e!=nil{return e};if remoteFin&&ownFinAck{return nil}}else if len(f.data)==0{return nil}
  }})
 }
 worker(func()error{return reorderN(b.ctx,incoming,b.readPump,len(b.lanes),recvWindow)})
 for i:=0;i<2+2*len(b.lanes);i++{select{case <-b.ctx.Done():return;case e:=<-done:if e!=nil{return}}}
 normal=true
}
func reorder(ctx context.Context,in chan frame,dest net.Conn)error{return reorderN(ctx,in,dest,2,window)}
func reorderN(ctx context.Context,in chan frame,dest net.Conn,count,recvWindow int)error{
 defer dest.Close()
 pending:=make(map[uint64][]byte);var next,end uint64;ends:=0;size:=0;finished:=make([]bool,count)
 for{select{case <-ctx.Done():return ctx.Err();case f:=<-in:
  n:=uint64(len(f.data))
  if f.lane<0||f.lane>=count||finished[f.lane]||f.offset<next||f.offset-next>uint64(recvWindow)||f.offset+n<f.offset{return errors.New("invalid sequence")}
  if n==0{
   if ends>0&&end!=f.offset{return errors.New("mismatched fin")}
   end=f.offset;ends++;finished[f.lane]=true
  }else{
   if _,exists:=pending[f.offset];exists||size+len(f.data)>recvWindow||ends>0&&f.offset+n>end{return errors.New("receive window")}
   pending[f.offset]=f.data;size+=len(f.data)
   for{p,ok:=pending[next];if !ok{break};delete(pending,next);next+=uint64(len(p));size-=len(p);_ = dest.SetWriteDeadline(time.Now().Add(idle));if e:=fullWrite(dest,p);e!=nil{return e}}
  }
  if ends==count{if end!=next||size!=0{return errors.New("missing data")};return nil}
 }}
}
