package cn.h723.remote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;

/** Signed by the same key as the installed app. No download URL is trusted from a peer. */
final class UpdateInfo {
    static final int MAX_INFO=2048, MAX_APK=16*1024*1024;
    static final String APP="cn.h723.remote";
    final int code,size;
    final String name,hash,notes;

    private UpdateInfo(int code,String name,int size,String hash,String notes){
        this.code=code;
        this.name=name;
        this.size=size;
        this.hash=hash;
        this.notes=notes;
    }
    boolean newerThan(long installed){return code>installed;}

    static String hex(byte[] bytes){
        final char[] digits="0123456789abcdef".toCharArray();
        StringBuilder text=new StringBuilder(bytes.length*2);
        for(byte b:bytes)text.append(digits[(b&255)>>>4]).append(digits[b&15]);
        return text.toString();
    }

    static UpdateInfo verify(byte[] data,PublicKey key) throws GeneralSecurityException,IOException {
        if(data.length>MAX_INFO)throw new IOException("更新信息过长");
        String[] f=new String(data,StandardCharsets.UTF_8).split("\n",-1);
        if(f.length!=9 || !"H723-Remote/1".equals(f[0]) || !APP.equals(f[1]) ||
           !f[2].matches("[1-9][0-9]{0,8}") || !f[3].matches("[0-9]+(\\.[0-9]+){1,3}") ||
           f[3].length()>24 || !f[4].matches("[1-9][0-9]{0,7}") || !f[5].matches("[a-f0-9]{64}") ||
           f[6].isEmpty() || f[6].length()>300 || !f[7].matches("[a-f0-9]{512}") || !f[8].isEmpty())
            throw new IOException("更新信息格式有误");
        byte[] signature=new byte[256];
        for(int i=0;i<signature.length;i++)
            signature[i]=(byte)Integer.parseInt(f[7].substring(i*2,i*2+2),16);
        Signature verifier=Signature.getInstance("SHA256withRSA");
        verifier.initVerify(key);
        verifier.update(data,0,data.length-f[7].length()-1);
        if(!verifier.verify(signature))throw new GeneralSecurityException("更新签名不匹配");
        int size=Integer.parseInt(f[4]);
        if(size>MAX_APK)throw new IOException("安装包过大");
        return new UpdateInfo(Integer.parseInt(f[2]),f[3],size,f[5],f[6]);
    }

    static byte[] readInfo(InputStream in) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] buf=new byte[512];
        for(int n;(n=in.read(buf))!=-1;){
            if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
            if(bytes.size()+n>MAX_INFO)throw new IOException("更新信息过长");
            bytes.write(buf,0,n);
        }
        return bytes.toByteArray();
    }

    void copyVerified(InputStream in,OutputStream out) throws IOException,GeneralSecurityException {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        int count=0;
        byte[] buf=new byte[8192];
        for(int n;(n=in.read(buf))!=-1;){
            if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
            count+=n;
            if(count>size)throw new IOException("安装包大小不符");
            digest.update(buf,0,n);
            out.write(buf,0,n);
        }
        if(count!=size || !hash.equals(hex(digest.digest())))throw new IOException("安装包校验未通过");
    }
}
