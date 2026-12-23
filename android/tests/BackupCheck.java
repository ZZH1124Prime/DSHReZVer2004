package io.github.dshrezver2004.phone;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
class BackupCheck {
 static void must(boolean b){if(!b)throw new AssertionError();}
 static PortableConfig read(byte[] a,String s)throws Exception{return PortableConfig.open(new ByteArrayInputStream(a),s.toCharArray());}
 static void reject(byte[] a,String s)throws Exception{try{read(a,s);throw new AssertionError();}catch(IOException|java.security.GeneralSecurityException ok){}}
 public static void main(String[] args)throws Exception{
  String pass=UUID.randomUUID().toString()+"合成",key=UUID.randomUUID().toString(),addr="https://qa.home.arpa";
  PortableConfig c=new PortableConfig(addr,Blue.MODELS[1],key);
  byte[] a=c.seal(pass.toCharArray()),b=c.seal(pass.toCharArray());
  must(!Arrays.equals(a,b));String raw=new String(a,StandardCharsets.ISO_8859_1);
  must(!raw.contains(key)&&!raw.contains(addr));
  PortableConfig v=read(a,pass);must(v.model.equals(c.model)&&v.suggestedAddress.equals(addr)&&v.phoneKey.equals(key));
  Blue.Provider profile=new Blue.Provider();profile.name="我的服务";profile.modelName="移动";profile.protocol=Blue.ANTHROPIC;profile.baseUrl=Blue.MESSAGES;
  PortableConfig v2=read(new PortableConfig(addr,"custom/test",key,profile).seal(pass.toCharArray()),pass);
  must(v2.provider.name.equals("我的服务")&&v2.model.equals("custom/test")&&v2.provider.endpoint().equals(Blue.MESSAGES+"/v1/messages"));
  byte[] clean=new PortableConfig(addr,Blue.MODELS[0],"").seal(pass.toCharArray());
  must(read(clean,pass).phoneKey.isEmpty()&&clean.length==a.length);
  reject(a,UUID.randomUUID().toString());reject(new byte[2049],pass);reject(Arrays.copyOf(a,100),pass);
  a[a.length-1]^=1;reject(a,pass);
  try{new PortableConfig("https://qa.home.arpa/?secret=x",Blue.MODELS[1],key);throw new AssertionError();}catch(IOException ok){}
  try{new PortableConfig(addr,"override",key);throw new AssertionError();}catch(IOException ok){}
  System.out.println("PASS: export/import, no-key opt-out, random salt and nonce, no plaintext, wrong password, tamper, size/truncation, restricted address and model.");
 }
}
