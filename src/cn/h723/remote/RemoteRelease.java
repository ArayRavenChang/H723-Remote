package cn.h723.remote;

import java.io.*;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import javax.net.ssl.HttpsURLConnection;

/** A verified manifest and its matching download source. */
final class RemoteRelease {
    private static final String ROOT="https://github.com/ArayRavenChang/H723-Remote/releases/";
    private static final String INDEX=ROOT+"latest/download/H723-Remote.info";
    final UpdateInfo info;
    final LocalUpdate local;

    private RemoteRelease(UpdateInfo info,LocalUpdate local){
        this.info=info;
        this.local=local;
    }
    static RemoteRelease choose(UpdateInfo github,LocalUpdate lan){
        if(lan!=null && (github==null || lan.info.code>=github.code))return new RemoteRelease(lan.info,lan);
        return github==null?null:new RemoteRelease(github,null);
    }
    static boolean allowed(URL url){
        String host=url.getHost();
        return "https".equals(url.getProtocol()) && url.getUserInfo()==null &&
            (url.getPort()==-1 || url.getPort()==443) &&
            ("github.com".equals(host) || "release-assets.githubusercontent.com".equals(host) ||
             "objects.githubusercontent.com".equals(host) || "github-releases.githubusercontent.com".equals(host));
    }

    interface Connection { HttpsURLConnection open(URL url) throws IOException; }
    private static final Connection HTTPS=url->(HttpsURLConnection)url.openConnection();

    private static HttpsURLConnection get(String path,Connection client,int max)throws IOException{
        URL url=new URL(path);
        for(int hop=0;hop<5;hop++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if(!allowed(url))throw new IOException("更新地址无效");
            HttpsURLConnection c=client.open(url);
            boolean keep=false;
            try{
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(4000);
                c.setReadTimeout(max==UpdateInfo.MAX_INFO?5000:15000);
                c.setUseCaches(false);
                c.setRequestProperty("User-Agent","H723-Remote-Updater");
                c.setRequestProperty("Cache-Control","no-cache");
                c.setRequestProperty("Accept-Encoding","identity");
                int status=c.getResponseCode();
                if(status==200){
                    if(c.getContentLength()>max)throw new IOException("文件过大");
                    keep=true;
                    return c;
                }
                String location=c.getHeaderField("Location");
                if((status!=301 && status!=302 && status!=303 && status!=307 && status!=308) || location==null)
                    throw new IOException("GitHub HTTP "+status);
                url=new URL(url,location);
            }finally{if(!keep)c.disconnect();}
        }
        throw new IOException("跳转次数过多");
    }

    static UpdateInfo github(PublicKey key)throws IOException,GeneralSecurityException{
        return github(key,HTTPS);
    }
    static UpdateInfo github(PublicKey key,Connection client)throws IOException,GeneralSecurityException{
        HttpsURLConnection c=get(INDEX,client,UpdateInfo.MAX_INFO);
        try(InputStream in=c.getInputStream()){
            return UpdateInfo.verify(UpdateInfo.readInfo(in),key);
        }finally{c.disconnect();}
    }
    void download(File dest)throws IOException,GeneralSecurityException{
        if(local!=null)local.download(LocalUpdate.PORT,dest);
        else downloadGithub(dest,HTTPS);
    }
    void downloadGithub(File dest,Connection client)throws IOException,GeneralSecurityException{
        // Pin the release tag even if a newer build is published while the dialog is open.
        String asset=ROOT+"download/v"+info.name+"/H723-Remote.apk";
        HttpsURLConnection c=get(asset,client,info.size);
        boolean ok=false;
        try{
            try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(dest)){
                info.copyVerified(in,out);
            }
            ok=true;
        }finally{
            c.disconnect();
            if(!ok)dest.delete();
        }
    }
}
