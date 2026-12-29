import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

const bridge = MethodChannel('iranpro/dashboard');
void main() => runApp(const MaterialApp(debugShowCheckedModeBanner:false, home: Dashboard(), color:Color(0x00000000)));
class Dashboard extends StatefulWidget {
 const Dashboard({super.key});
 @override State<Dashboard> createState()=>_DashboardState();
}
class _DashboardState extends State<Dashboard> {
 Map<dynamic,dynamic> data={};
 final globe=GlobalKey();
 static const cyan=Color(0xff6edaff), mint=Color(0xffa0e9c3), pale=Color(0xfff1f7ff), muted=Color(0xff9aaecb);
 Future<void> call(String name,[Object? value]) async { try { await bridge.invokeMethod(name,value); } on PlatformException { return; } on MissingPluginException { return; } }
 @override void initState(){super.initState();bridge.setMethodCallHandler((c) async {if(c.method=='state'&&mounted){setState(()=>data=Map<dynamic,dynamic>.from(c.arguments as Map));} });WidgetsBinding.instance.addPostFrameCallback((_)=>call('ready'));}
 @override void dispose(){bridge.setMethodCallHandler(null);super.dispose();}
 void position(){ final box=globe.currentContext?.findRenderObject();if(box is RenderBox&&box.hasSize){final p=box.localToGlobal(Offset.zero);call('position',{'x':p.dx,'y':p.dy,'w':box.size.width,'h':box.size.height});}}
 Widget label(String s,double size,Color color,{bool bold=false})=>Text(s,style:TextStyle(fontSize:size,color:color,fontWeight:bold?FontWeight.w700:FontWeight.w400),textAlign:TextAlign.center,maxLines:2);
 BoxDecoration card()=>BoxDecoration(color:const Color(0xe7081325),border:Border.all(color:const Color(0xff47709b)),borderRadius:BorderRadius.circular(20));
 @override Widget build(BuildContext context){
  WidgetsBinding.instance.addPostFrameCallback((_)=>position());
  final connected=data['state']=='connected',busy=data['busy']==true;
  final days=data['days']?.toString()??'—',volume=data['volume']?.toString()??'—',ping=data['ping']?.toString()??'—';
  final value=data['percent'] is num?(data['percent'] as num).toDouble().clamp(0.0,1.0).toDouble():0.0;
  return Material(color:Colors.transparent,child:LayoutBuilder(builder:(context,constraints){
   final short=constraints.maxHeight<450;
   return Column(children:[
    Padding(padding:const EdgeInsets.fromLTRB(8,0,8,2),child:Container(decoration:card(),padding:const EdgeInsets.fromLTRB(12,7,12,4),child:Column(children:[
     Row(children:[Expanded(flex:7,child:Column(children:[label(days,21,pale,bold:true),label('روز باقی‌مانده',11,muted)])),Container(width:1,height:49,color:const Color(0xff345779)),Expanded(flex:13,child:Padding(padding:const EdgeInsets.symmetric(horizontal:10),child:Column(children:[label('حجم باقی‌مانده',12,muted),label(volume,22,pale,bold:true),const SizedBox(height:4),TweenAnimationBuilder<double>(tween:Tween(end:value),duration:const Duration(milliseconds:600),builder:(c,v,_)=>LinearProgressIndicator(value:v,backgroundColor:const Color(0xff203d65),color:cyan,minHeight:5,borderRadius:BorderRadius.circular(9)))])))]),
     const Divider(height:8,color:Color(0xff315172)),
     Row(children:[const Expanded(child:Text.rich(TextSpan(text:'IranPro ',style:TextStyle(color:pale,fontWeight:FontWeight.bold,fontSize:15),children:[TextSpan(text:'ONE',style:TextStyle(color:cyan))]),textAlign:TextAlign.center)),Expanded(child:TextButton(onPressed:busy?null:()=>call('refresh'),child:label(busy?'در حال بررسی…':'↻  به‌روزرسانی اشتراک',12,pale,bold:true)))]),
     if((data['notice']??'').toString().isNotEmpty) label(data['notice'].toString(),11,muted),
    ]))),
    Expanded(child:GestureDetector(key:globe,behavior:HitTestBehavior.opaque,onTap:busy?null:()=>call('toggle'),child:const SizedBox.expand())),
    Padding(padding:EdgeInsets.only(bottom:short?3:12,top:4),child:Container(width:255,decoration:card(),padding:const EdgeInsets.symmetric(vertical:10,horizontal:14),child:Row(children:[Expanded(child:label(ping,19,connected?mint:pale,bold:true)),Container(width:1,height:24,color:const Color(0xff345779)),const SizedBox(width:8),Expanded(child:Row(mainAxisAlignment:MainAxisAlignment.center,children:[AnimatedContainer(duration:const Duration(milliseconds:350),width:7,height:7,decoration:BoxDecoration(shape:BoxShape.circle,color:connected?mint:muted)),const SizedBox(width:5),Flexible(child:label('پینگ زنده',13,pale,bold:true))]))]))),
    Padding(padding:const EdgeInsets.fromLTRB(6,0,6,6),child:Container(decoration:card(),padding:const EdgeInsets.symmetric(vertical:4),child:Row(children:[
     for (final item in [(3,Icons.person_outline,'حساب'),(1,Icons.bar_chart,'مصرف'),(5,Icons.shopping_bag_outlined,'خرید'),(7,Icons.layers_outlined,'کانفیگ‌ها'),(0,Icons.home_outlined,'خانه')]) Expanded(child:InkWell(onTap:()=>call('nav',item.$1),borderRadius:BorderRadius.circular(12),child:Container(padding:const EdgeInsets.symmetric(vertical:7),decoration:BoxDecoration(color:item.$1==0?const Color(0xff0a3564):Colors.transparent,borderRadius:BorderRadius.circular(12)),child:Column(mainAxisSize:MainAxisSize.min,children:[Icon(item.$2,color:item.$1==0?cyan:muted,size:22),const SizedBox(height:3),label(item.$3,11,item.$1==0?cyan:muted,bold:true)]))))
    ]))),
   ]);
  }));
 }
}
