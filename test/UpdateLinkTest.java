package cn.h723.remote;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.Collections;

/** Run the production Java client against the actual Python server on loopback. */
public final class UpdateLinkTest {
    private static class Response extends javax.net.ssl.HttpsURLConnection {
        private final int status;
        private final String location;
        private final byte[] data;
        Response(URL url,int status,String location,byte[] data){
            super(url);this.status=status;this.location=location;this.data=data;
        }
        public void connect(){}
        public boolean usingProxy(){return false;}
        public void disconnect(){}
        public String getCipherSuite(){return null;}
        public java.security.cert.Certificate[] getLocalCertificates(){return null;}
        public java.security.cert.Certificate[] getServerCertificates(){return null;}
        public int getResponseCode(){return status;}
        public String getHeaderField(String field){return "Location".equals(field)?location:null;}
        public int getContentLength(){return data.length;}
        public InputStream getInputStream(){return new ByteArrayInputStream(data);}
    }
    static void testGithub(PublicKey key,LocalUpdate local,File output,byte[] manifest,byte[] apk)throws Exception{
        String root="https://github.com/ArayRavenChang/H723-Remote/releases/";
        String asset="https://release-assets.githubusercontent.com/sample/download";
        RemoteRelease.Connection mock=url->{
            String path=url.toString();
            if(path.equals(root+"latest/download/H723-Remote.info"))return new Response(url,302,asset,manifest);
            if(path.equals(asset))return new Response(url,200,null,manifest);
            if(path.equals(root+"download/v"+local.info.name+"/H723-Remote.apk"))return new Response(url,200,null,apk);
            throw new AssertionError("Unexpected URL");
        };
        UpdateInfo cloud=RemoteRelease.github(key,mock);
        if(RemoteRelease.choose(cloud,local).local!=local || RemoteRelease.choose(null,local).local!=local)
            throw new AssertionError("LAN fallback");
        RemoteRelease source=RemoteRelease.choose(cloud,null);
        source.downloadGithub(output,mock);
        if(!java.util.Arrays.equals(Files.readAllBytes(output.toPath()),apk))throw new AssertionError("Asset");
        for(String bad:new String[]{"http://github.com/x","https://github.com.example.org/x","https://name@github.com/x",
            "https://github.com:8080/x","https://example.org/x"}){
            if(RemoteRelease.allowed(new URL(bad)))throw new AssertionError("Redirect "+bad);
        }
        UpdateTest.reject(()->RemoteRelease.github(key,u->new Response(u,302,"https://example.org/",manifest)));
        UpdateTest.reject(()->RemoteRelease.github(key,u->new Response(u,302,root,manifest)));
        UpdateTest.reject(()->RemoteRelease.github(key,u->new Response(u,404,null,manifest)));
        UpdateTest.reject(()->source.downloadGithub(output,u->new Response(u,200,null,manifest)));
        if(output.exists())throw new AssertionError("Unverified APK retained");
        System.out.println("PASS GitHub signed release, tag pin, redirect policy, errors and offline LAN fallback");
    }

    public static void main(String[] args)throws Exception{
        KeyStore keys=KeyStore.getInstance(Path.of(args[0]).toFile(),"android".toCharArray());
        PublicKey key=keys.getCertificate("androiddebugkey").getPublicKey();
        int port=Integer.parseInt(args[1]);
        InetAddress loop=InetAddress.getByName("127.0.0.1");
        LocalUpdate found=LocalUpdate.discover(Collections.singleton(loop),port,key);
        LocalUpdate direct=LocalUpdate.direct(loop,port,key);
        if(found==null || found.info.code!=direct.info.code || !found.info.hash.equals(direct.info.hash))
            throw new AssertionError("Discovery and direct address must agree");
        File downloaded=new File(args[2]);
        found.download(port,downloaded);
        if(Files.mismatch(downloaded.toPath(),Path.of(args[3]))!=-1)throw new AssertionError("Bad download");
        testGithub(key,found,downloaded,Files.readAllBytes(Path.of(args[3]).resolveSibling("H723-Remote.info")),
            Files.readAllBytes(Path.of(args[3])));
        if(!LocalUpdate.parseHost("192.168.43.12").isSiteLocalAddress())throw new AssertionError("Private IPv4");
        for(String host:new String[]{"example.org","8.8.8.8","127.0.0.1","192.168.0.301","::1"}){
            try{LocalUpdate.parseHost(host);throw new AssertionError(host);}catch(IOException expected){}
        }
        System.out.println("PASS local discovery, manual address, actual signed APK download and LAN limits");
    }
}
