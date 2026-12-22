package cn.h723.remote;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.util.*;

/** Short discovery probes, with a direct address fallback on networks blocking broadcast. */
final class LocalUpdate {
    static final int PORT=37231;
    private static final byte[] PROBE="H723-Remote/1?".getBytes(StandardCharsets.US_ASCII);
    final InetAddress host;
    final UpdateInfo info;
    private LocalUpdate(InetAddress host,UpdateInfo info){this.host=host;this.info=info;}

    static InetAddress parseHost(String value)throws IOException{
        if(!value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IOException("请输入电脑的局域网 IPv4 地址");
        String[] parts=value.split("\\.");
        byte[] raw=new byte[4];
        for(int i=0;i<4;i++){
            int n=Integer.parseInt(parts[i]);
            if(n>255)throw new IOException("IP 地址格式有误");
            raw[i]=(byte)n;
        }
        InetAddress addr=InetAddress.getByAddress(raw);
        if(!addr.isSiteLocalAddress())throw new IOException("只支持局域网地址");
        return addr;
    }

    static LocalUpdate find(PublicKey key,String address)throws IOException,GeneralSecurityException{
        if(!address.isEmpty())return direct(parseHost(address),PORT,key);
        Set<InetAddress> targets=new LinkedHashSet<>();
        Enumeration<NetworkInterface> adapters=NetworkInterface.getNetworkInterfaces();
        while(adapters!=null && adapters.hasMoreElements()){
            NetworkInterface adapter=adapters.nextElement();
            for(InterfaceAddress entry:adapter.getInterfaceAddresses()){
                InetAddress broadcast=entry.getBroadcast();
                if(broadcast!=null && entry.getAddress().isSiteLocalAddress())targets.add(broadcast);
            }
        }
        targets.add(InetAddress.getByAddress(new byte[]{-1,-1,-1,-1}));
        return discover(targets,PORT,key);
    }

    static LocalUpdate discover(Set<InetAddress> targets,int port,PublicKey key)throws IOException{
        LocalUpdate best=null;
        try(DatagramSocket socket=new DatagramSocket()){
            socket.setBroadcast(true);
            socket.setSoTimeout(180);
            byte[] data=new byte[UpdateInfo.MAX_INFO+1];
            for(int attempt=0;attempt<3 && !Thread.currentThread().isInterrupted();attempt++){
                for(InetAddress target:targets){
                    try{socket.send(new DatagramPacket(PROBE,PROBE.length,target,port));}
                    catch(IOException ignored){} // A mobile or VPN interface may have no broadcast route.
                }
                long end=System.nanoTime()+450000000L;
                while(System.nanoTime()<end && !Thread.currentThread().isInterrupted()){
                    DatagramPacket reply=new DatagramPacket(data,data.length);
                    try{socket.receive(reply);}catch(SocketTimeoutException timeout){continue;}
                    InetAddress source=reply.getAddress();
                    if(reply.getPort()!=port || !(source instanceof Inet4Address) ||
                       !(source.isSiteLocalAddress() || (source.isLoopbackAddress() && targets.contains(source))))continue;
                    try{
                        UpdateInfo info=UpdateInfo.verify(Arrays.copyOf(data,reply.getLength()),key);
                        if(best==null || info.code>best.info.code)best=new LocalUpdate(source,info);
                    }catch(IOException|GeneralSecurityException ignored){} // Untrusted subnet traffic.
                }
                if(best!=null)break;
            }
        }
        return best;
    }

    private static Socket request(InetAddress host,int port,String command)throws IOException{
        Socket socket=new Socket();
        try{
            socket.connect(new InetSocketAddress(host,port),2500);
            socket.setSoTimeout(4000);
            socket.getOutputStream().write((command+"\n").getBytes(StandardCharsets.US_ASCII));
            return socket;
        }catch(IOException ex){
            socket.close();
            throw ex;
        }
    }

    static LocalUpdate direct(InetAddress host,int port,PublicKey key)throws IOException,GeneralSecurityException{
        try(Socket socket=request(host,port,"H723-Remote/1?")){
            return new LocalUpdate(host,UpdateInfo.verify(UpdateInfo.readInfo(socket.getInputStream()),key));
        }
    }

    void download(int port,File target)throws IOException,GeneralSecurityException{
        boolean ok=false;
        try{
            try(Socket socket=request(host,port,"H723-Remote/1 "+info.hash);
                FileOutputStream out=new FileOutputStream(target)){
                info.copyVerified(socket.getInputStream(),out);
            }
            ok=true;
        }finally{
            if(!ok)target.delete();
        }
    }
}
