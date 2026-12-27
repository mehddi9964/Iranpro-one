package ir.pro.iranpro;
import java.util.*;import java.nio.file.*;import java.nio.charset.StandardCharsets;import android.util.Base64;
public class Smoke{public static void main(String[] args)throws Exception{
 String id="7ba5056b-97cf-42d2-8b84-e7bc2f709689";
 String vm="{\"v\":\"2\",\"ps\":\"test\",\"add\":\"example.com\",\"port\":\"443\",\"id\":\""+id+"\",\"aid\":\"0\",\"net\":\"ws\",\"path\":\"/vpn\",\"tls\":\"tls\"}";
 String input="vless://"+id+"@example.com:443?security=tls&type=ws&path=%2Fvpn#VLESS\nvmess://"+java.util.Base64.getEncoder().encodeToString(vm.getBytes(StandardCharsets.UTF_8))+"\ntrojan://test-secret@example.com:443?security=tls#Trojan\nss://YWVzLTI1Ni1nY206dGVzdA@example.com:8388#SS";
 ArrayList<Profiles.Profile> ps=Profiles.parseAll(input);if(ps.size()!=4)throw new AssertionError("Parsed "+ps.size());
 ArrayList<Profiles.Profile> b=Profiles.parseAll(java.util.Base64.getEncoder().encodeToString(input.getBytes(StandardCharsets.UTF_8)));if(b.size()!=4)throw new AssertionError("base64");
 for(int i=-1;i<ps.size();i++){String cfg=Profiles.config(ps,i);Files.write(Paths.get(args[0],"test-"+i+".json"),cfg.getBytes(StandardCharsets.UTF_8));}
 boolean rejected=false;try{Profiles.parse("vless://"+id+"@example.com:443?security=tls&allowInsecure=1");}catch(Exception e){rejected=true;}if(!rejected)throw new AssertionError("insecure TLS not rejected");
 System.out.println("PASS: direct URI, base64 subscription, 4 protocols, manual/auto config, reject insecure TLS");
}}
