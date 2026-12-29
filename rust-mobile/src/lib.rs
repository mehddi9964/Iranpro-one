use jni::{JNIEnv, objects::{JClass,JIntArray,JFloatArray,JLongArray}, sys::{jint,jintArray,jfloat,jlong,jboolean,jlongArray}};
use std::f64::consts::PI;

fn channel(p:i32,shift:u32)->f64 { ((p as u32 >> shift)&255) as f64 }
fn clamp(x:f64)->u32 { x.clamp(0.0,255.0) as u32 }
fn sample(t:&[i32],w:usize,h:usize,u:f64,v:f64)->i32 {
    let x=((u*w as f64) as usize).min(w-1);
    let y=((v*h as f64) as usize).min(h-1); t[y*w+x]
}
fn project(day:&[i32],w:usize,h:usize,night:&[i32],nw:usize,nh:usize,basis:[f32;9],sun:f32,size:usize)->Vec<i32>{
    let mut out=vec![0;size*size]; let sun=sun.clamp(0.,1.) as f64;
    let [cx,cy,cz,rx,ry,rz,nx,ny,nz]=basis.map(|x|x as f64);
    for yy in 0..size {for xx in 0..size {
        let x=(xx as f64+0.5)*2./size as f64-1.;
        let y=1.-(yy as f64+0.5)*2./size as f64;
        let rr=x*x+y*y;if rr>1. {continue;}
        let z=(1.-rr).sqrt(); let vx=x*rx+y*nx+z*cx;let vy=x*ry+y*ny+z*cy;let vz=x*rz+y*nz+z*cz;
        let u=0.5+vx.atan2(vz)/(2.*PI);let v=0.5-vy.clamp(-1.,1.).asin()/PI;
        let d=sample(day,w,h,u,v);let n=sample(night,nw,nh,u,v);
        let red=channel(d,16);let green=channel(d,8);let blue=channel(d,0);
        let light=channel(n,16).max(channel(n,8)).max(channel(n,0))/255.;
        let i=0.27+0.73*z.powf(0.4);let l=red*0.28+green*0.48+blue*0.24;
        let glow=light.powf(1.3)*195.;let rim=(1.-z).powi(3)*35.;
        let cr=clamp((l*0.44+red*0.12+glow*0.92+rim*0.16)*i) as f64;
        let cg=clamp((l*0.75+green*0.18+glow*0.72+rim*0.7)*i) as f64;
        let cb=clamp((l*0.98+blue*0.40+glow*0.38+rim+17.)*i) as f64;
        let dr=(red*0.88+l*0.12+rim*0.16)*i;let dg=(green*0.90+l*0.10+rim*0.6)*i;let db=(blue*0.96+rim+12.)*i;
        out[yy*size+xx]=(0xff000000|clamp(cr*(1.-sun)+dr*sun)<<16|clamp(cg*(1.-sun)+dg*sun)<<8|clamp(cb*(1.-sun)+db*sun)) as i32;
    }}
    out
}
fn solar(day:i32,minute:i32,offset:i32)->i32{
    let hour=minute as f64/60.;let g=2.*PI/365.*(day as f64-1.+(hour-12.)/24.);
    let eq=229.18*(0.000075+0.001868*g.cos()-0.032077*g.sin()-0.014615*(2.*g).cos()-0.040849*(2.*g).sin());
    let dec=0.006918-0.399912*g.cos()+0.070257*g.sin()-0.006758*(2.*g).cos()+0.000907*(2.*g).sin()-0.002697*(3.*g).cos()+0.00148*(3.*g).sin();
    let ha=((hour*60.+eq+4.*51.389-offset as f64)/4.-180.).to_radians();
    let lat=35.6892_f64.to_radians();let el=(lat.sin()*dec.sin()+lat.cos()*dec.cos()*ha.cos()).clamp(-1.,1.).asin().to_degrees();
    let f=((el+6.)/12.).clamp(0.,1.);(16.*f*f*(3.-2.*f)).round() as i32
}
fn delay(ok:bool,interactive:bool,misses:i32,elapsed:i64)->i64{
    let interval:i64=if ok {if interactive {5000}else{30000}}else if interactive {if misses<=2{2500}else{5000}}else if misses<=2{5000}else{15000};
    (interval.saturating_sub(elapsed.max(0))).max(250)
}
#[no_mangle] pub extern "system" fn Java_ir_pro_iranpro_RustEngine_solarNative(_:JNIEnv,_:JClass,day:jint,minute:jint,offset:jint)->jint {solar(day,minute,offset)}
#[no_mangle] pub extern "system" fn Java_ir_pro_iranpro_RustEngine_delayNative(_:JNIEnv,_:JClass,ok:jboolean,interactive:jboolean,misses:jint,elapsed:jlong)->jlong {delay(ok!=0,interactive!=0,misses,elapsed)}
#[no_mangle] pub extern "system" fn Java_ir_pro_iranpro_RustEngine_projectNative(env:JNIEnv,_:JClass,day:JIntArray,w:jint,h:jint,night:JIntArray,nw:jint,nh:jint,basis:JFloatArray,sun:jfloat)->jintArray{
    let run=||->jni::errors::Result<jintArray>{
        let valid=|a:i32,b:i32|a>0&&b>0&&(a as i64*b as i64)<=8_388_608;
        if !valid(w,h)||!valid(nw,nh)||!sun.is_finite()||env.get_array_length(&basis)?!=9||env.get_array_length(&day)?!=w*h||env.get_array_length(&night)?!=nw*nh {return Ok(std::ptr::null_mut());}
        let mut d=vec![0;(w*h) as usize];let mut n=vec![0;(nw*nh) as usize];let mut b=[0.;9];
        env.get_int_array_region(&day,0,&mut d)?;env.get_int_array_region(&night,0,&mut n)?;env.get_float_array_region(&basis,0,&mut b)?;
        if b.iter().any(|x|!x.is_finite()){return Ok(std::ptr::null_mut());}
        let out=project(&d,w as usize,h as usize,&n,nw as usize,nh as usize,b,sun,640);
        let arr=env.new_int_array(out.len() as i32)?;env.set_int_array_region(&arr,0,&out)?;Ok(arr.into_raw())
    };
    run().unwrap_or(std::ptr::null_mut())
}
#[cfg(test)] mod tests {
 use super::*;
 #[test] fn earth_and_policy(){
  let b=[0.,0.,1.,1.,0.,0.,0.,1.,0.];
  let p=project(&[0xff113355_u32 as i32],1,1,&[0xff000000_u32 as i32],1,1,b,1.,16);
  assert_eq!(p[0],0);assert_eq!((p[8*16+8] as u32)>>24,255);
  assert_eq!(solar(15,720,210),16);assert_eq!(solar(15,0,210),0);
  assert_eq!(delay(true,true,0,250),4750);assert_eq!(delay(false,false,3,2000),13000);
 }
}

#[no_mangle] pub extern "system" fn Java_ir_pro_iranpro_RustEngine_smartNative(env:JNIEnv,_:JClass,state:JLongArray,mode:jint,now:jlong,latency:jlong,bps:jlong,failures:jlong,healthy:jint,limit:jint)->jlongArray {
    let run=||->jni::errors::Result<jlongArray>{
        if env.get_array_length(&state)?!=6{return Ok(std::ptr::null_mut());}
        let mut prev=[0i64;6];env.get_long_array_region(&state,0,&mut prev)?;
        let result=iranpro_core::step(iranpro_core::State::from_wire(prev),iranpro_core::Mode::from_wire(mode),iranpro_core::Sample{now_ms:now,latency_ms:latency,bytes_per_sec:bps,failures,healthy:healthy as i64,limit:limit as i64}).wire();
        let arr=env.new_long_array(6)?;env.set_long_array_region(&arr,0,&result)?;Ok(arr.into_raw())
    };run().unwrap_or(std::ptr::null_mut())
}
