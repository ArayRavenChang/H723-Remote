package cn.h723.remote;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.Arrays;

public final class UpdateTest {
    interface Attempt {void run()throws Exception;}
    static void reject(Attempt attempt)throws Exception{
        try{attempt.run();}catch(GeneralSecurityException|IOException expected){return;}
        throw new AssertionError("Invalid update accepted");
    }
    public static void main(String[] args)throws Exception{
        KeyStore keys=KeyStore.getInstance(Path.of(args[0]).toFile(),"android".toCharArray());
        PublicKey key=keys.getCertificate("androiddebugkey").getPublicKey();
        byte[] data=Files.readAllBytes(Path.of(args[1]));
        byte[] apk=Files.readAllBytes(Path.of(args[2]));
        UpdateInfo info=UpdateInfo.verify(UpdateInfo.readInfo(new ByteArrayInputStream(data)),key);
        if(!info.newerThan(info.code-1) || info.newerThan(info.code) || info.newerThan(info.code+1))
            throw new AssertionError("Upgrade selection");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        info.copyVerified(new ByteArrayInputStream(apk),out);
        if(!Arrays.equals(apk,out.toByteArray()))throw new AssertionError("APK changed");
        reject(()->UpdateInfo.verify(Arrays.copyOf(data,data.length-1),key));
        byte[] other=data.clone();
        other[0]='X';
        reject(()->UpdateInfo.verify(other,key));
        byte[] forged=data.clone();
        forged[data.length-516]^=1;
        reject(()->UpdateInfo.verify(forged,key));
        reject(()->UpdateInfo.readInfo(new ByteArrayInputStream(new byte[UpdateInfo.MAX_INFO+1])));
        reject(()->info.copyVerified(new ByteArrayInputStream(apk,0,apk.length-1),OutputStream.nullOutputStream()));
        reject(()->info.copyVerified(new ByteArrayInputStream(Arrays.copyOf(apk,apk.length+1)),OutputStream.nullOutputStream()));
        apk[apk.length/2]^=1;
        reject(()->info.copyVerified(new ByteArrayInputStream(apk),OutputStream.nullOutputStream()));
        System.out.println("Update "+info.name+" ("+info.code+"): signed index, upgrade only, tamper, truncation and size bounds passed");
    }
}
