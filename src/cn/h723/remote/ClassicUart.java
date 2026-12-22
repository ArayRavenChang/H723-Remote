package cn.h723.remote;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

final class ClassicUart implements Radio {
    private static final UUID SPP=UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private final BluetoothDevice device;
    private BluetoothSocket socket;
    private OutputStream output;
    private boolean closed;
    ClassicUart(BluetoothDevice device){this.device=device;}
    public boolean ble(){return false;}
    public void open(Receiver sink)throws IOException{
        BluetoothSocket s=device.createRfcommSocketToServiceRecord(SPP);
        synchronized(this){
            if(closed){s.close();throw new IOException();}
            socket=s;
        }
        s.connect();
        InputStream in=s.getInputStream();
        output=s.getOutputStream();
        new Thread(()->{
            byte[] buf=new byte[64];
            try{
                int count;
                while((count=in.read(buf))!=-1)sink.receive(buf,count);
            }catch(IOException|SecurityException ignored){}
            sink.failed("HC-04 已断开");
        },"HC04-rx").start();
    }
    public void write(byte[] frame)throws IOException{output.write(frame);}
    public void close(){
        BluetoothSocket s;
        synchronized(this){closed=true;s=socket;socket=null;}
        if(s!=null)try{s.close();}catch(IOException ignored){}
    }
}
