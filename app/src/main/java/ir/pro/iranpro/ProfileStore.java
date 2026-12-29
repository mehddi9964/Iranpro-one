package ir.pro.iranpro;
import android.content.Context;
import android.util.Base64;
import android.security.keystore.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.SecretKey;
import java.security.KeyStore;
import java.nio.charset.StandardCharsets;
import org.json.*;
import java.util.*;

final class ProfileStore {
 static final String KEY="IranProProfileKey";
 private static SecretKey key()throws Exception{
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  if(ks.containsAlias(KEY))return (SecretKey)ks.getKey(KEY,null);
  KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");gen.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());return gen.generateKey();
 }
 static void save(Context c,ArrayList<Profiles.Profile> list,String source,int selected,Profiles.Quota q)throws Exception{
  JSONArray arr=new JSONArray();for(Profiles.Profile p:list)arr.put(Profiles.obj("label",p.label,"type",p.type,"host",p.host,"port",p.port,"outbound",p.outbound));
  JSONObject root=Profiles.obj("profiles",arr,"source",source,"selected",selected,"upload",q.upload,"download",q.download,"total",q.total,"expire",q.expire,"updated",q.updated);
  saveBook(c,root);
 }
 static synchronized void saveBook(Context c,JSONObject root)throws Exception{
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());byte[] ct=cipher.doFinal(root.toString().getBytes(StandardCharsets.UTF_8));
  if(!c.getSharedPreferences("secure",0).edit().putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).putString("data",Base64.encodeToString(ct,Base64.NO_WRAP)).commit())throw new IllegalStateException("Save failed");
 }
 static synchronized JSONObject load(Context c)throws Exception{
  String data=c.getSharedPreferences("secure",0).getString("data",null);if(data==null)return null;String iv=c.getSharedPreferences("secure",0).getString("iv","");
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(iv,Base64.DEFAULT)));return new JSONObject(new String(cipher.doFinal(Base64.decode(data,Base64.DEFAULT)),StandardCharsets.UTF_8));
 }
 static void saveBond(Context c,String account,JSONObject config)throws Exception{
  android.content.SharedPreferences prefs=c.getSharedPreferences("bond-secure",0);
  if(config==null){if(!prefs.edit().remove(account+"-iv").remove(account+"-data").commit())throw new IllegalStateException("Save failed");return;}
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());byte[] ct=cipher.doFinal(config.toString().getBytes(StandardCharsets.UTF_8));
  if(!prefs.edit().putString(account+"-iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).putString(account+"-data",Base64.encodeToString(ct,Base64.NO_WRAP)).commit())throw new IllegalStateException("Save failed");
 }
 static JSONObject loadBond(Context c,String account)throws Exception{
  android.content.SharedPreferences prefs=c.getSharedPreferences("bond-secure",0);String data=prefs.getString(account+"-data",null);
  if(data==null)return null;String iv=prefs.getString(account+"-iv","");
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(iv,Base64.DEFAULT)));return new JSONObject(new String(cipher.doFinal(Base64.decode(data,Base64.DEFAULT)),StandardCharsets.UTF_8));
 }
 static void clear(Context c){c.getSharedPreferences("secure",0).edit().clear().apply();}
}

