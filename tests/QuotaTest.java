package ir.pro.iranpro;
public class QuotaTest {
 public static void main(String[]args){
 Profiles.Quota q=new Profiles.Quota();
 q.parse(null); if(q.used()!=-1||q.remaining()!=-1)throw new AssertionError();
 q.parse("upload=17; download=38; total=100; expire=1922222222");
 if(q.used()!=55||q.remaining()!=45||q.expire!=1922222222)throw new AssertionError();
 q.parse("total=50; expire=foo");if(q.remaining()!=0)throw new AssertionError();
 System.out.println("PASS: missing, valid and over-limit quotas");
 }
}
