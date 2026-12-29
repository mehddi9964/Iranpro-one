//! IranPro adaptive connection controller, independent of the platform/data plane.
//! Inputs are measurements, not inferred application categories.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct State {
    pub cap: i64,
    pub baseline: i64,
    pub srtt: i64,
    pub jitter: i64,
    pub good: i64,
    pub changed_ms: i64,
}
impl State {
    pub fn from_wire(v: [i64; 6]) -> Self {
        Self {cap:v[0].clamp(0,5),baseline:v[1].clamp(0,60_000),
            srtt:v[2].clamp(0,60_000),jitter:v[3].clamp(0,60_000),
            good:v[4].clamp(0,12),changed_ms:v[5].max(0)}
    }
    pub fn wire(self) -> [i64; 6] { [self.cap,self.baseline,self.srtt,self.jitter,self.good,self.changed_ms] }
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Mode { Auto, Latency, Turbo, Manual }
impl Mode {
    pub fn from_wire(n:i32)->Self { match n {1=>Self::Latency,2=>Self::Turbo,3=>Self::Manual,_=>Self::Auto} }
}
pub struct Sample {
    pub now_ms: i64, pub latency_ms: i64, pub bytes_per_sec: i64,
    pub failures: i64, pub healthy: i64, pub limit: i64,
}
/// Chooses a lane cap for future flows. Existing TCP sessions are not interrupted.
/// Two-path bonding remains the minimum; the transport handles single-proxy fallback.
pub fn step(mut s:State, m:Mode, x:Sample)->State {
    let now=x.now_ms.max(0);
    if now<s.changed_ms { s=State::default(); }
    let limit=x.limit.clamp(2,5);
    let available=x.healthy.clamp(2,limit);
    let prior=s.cap.clamp(2,limit);
    let measured=x.latency_ms>0 && x.latency_ms<=60_000;
    if measured {
        let v=x.latency_ms;
        if s.baseline==0 {s.baseline=v;s.srtt=v;}
        let delta=(v-s.srtt).abs();
        s.jitter=(s.jitter*3+delta)/4;
        s.srtt=(s.srtt*3+v)/4;
        // A slowly rising baseline adapts to a network change without following short queue spikes.
        s.baseline=v.min(s.baseline.saturating_add((s.baseline/64).max(1)));
    }
    let congested=!measured || x.failures>0 ||
        (s.baseline>0 && s.srtt>s.baseline+(s.baseline/3).max(40)) || s.jitter>60;
    let active=x.bytes_per_sec.max(0)>=512*1024;
    s.good=if !congested { (s.good+1).min(12) } else {0};
    let cooldown=now.saturating_sub(s.changed_ms)>=15_000;
    let mut desired=prior;
    match m {
        Mode::Manual=>desired=limit,
        Mode::Latency=>desired=2,
        Mode::Turbo=>desired=if congested {2} else {available},
        Mode::Auto=>{
            if congested {desired=2;}
            else if prior>available {desired=available;}
            else if cooldown && s.good>=2 && active {desired=(prior+1).min(available);}
            else if cooldown && s.good>=3 && !active {desired=2;}
        }
    }
    if desired!=s.cap {s.changed_ms=now;}
    s.cap=desired;
    s
}
#[cfg(test)] mod tests {
    use super::*;
    fn sample(t:i64,ms:i64,bps:i64,healthy:i64,failures:i64)->Sample {Sample{now_ms:t,latency_ms:ms,bytes_per_sec:bps,healthy,limit:5,failures}}
    #[test]fn auto_ramps_and_reduces() {
        let mut s=State::default();
        for t in (0..=70_000).step_by(5_000) {s=step(s,Mode::Auto,sample(t,100,2_000_000,5,0));}
        assert_eq!(s.cap,5);
        s=step(s,Mode::Auto,sample(75_000,400,2_000_000,5,1));assert_eq!(s.cap,2);
        for t in (80_000..=100_000).step_by(5_000) {s=step(s,Mode::Auto,sample(t,100,0,5,0));}
        assert_eq!(s.cap,2);
    }
    #[test]fn manual_latency_and_healthy_limits(){
        let s=State::default();
        assert_eq!(step(s,Mode::Manual,sample(0,-1,0,1,1)).cap,5);
        assert_eq!(step(s,Mode::Latency,sample(0,50,5_000_000,5,0)).cap,2);
        assert_eq!(step(s,Mode::Turbo,sample(0,50,5_000_000,3,0)).cap,3);
        assert_eq!(step(s,Mode::Turbo,sample(0,-1,5_000_000,5,0)).cap,2);
    }
    #[test]fn malformed_inputs_are_bounded(){
        let s=State::from_wire([i64::MAX,i64::MAX,i64::MAX,i64::MAX,i64::MAX,i64::MAX]);
        let x=Sample{now_ms:0,latency_ms:i64::MIN,bytes_per_sec:i64::MAX,failures:1,healthy:i64::MAX,limit:i64::MIN};
        assert_eq!(step(s,Mode::Auto,x).cap,2);
    }
}
