package cn.h723.remote;

import android.bluetooth.*;
import android.content.Context;
import android.os.Build;
import java.util.Arrays;
import java.util.concurrent.*;

public final class GattTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static class Session implements AutoCloseable {
        BluetoothDevice device=new BluetoothDevice();
        BluetoothGatt g=device.g;
        BluetoothGattCharacteristic ch=g.service.ch;
        BleUart port=new BleUart(new Context(),device);
        BlockingQueue<String> ended=new LinkedBlockingQueue<>();
        RemoteLink link=new RemoteLink(port,()->System.nanoTime()/1000000,(l,s)->ended.add(s));
        Session(int sdk)throws Exception{
            Build.VERSION.SDK_INT=sdk;
            link.start();
            check(g.open.await(1,TimeUnit.SECONDS));
            port.onConnectionStateChange(g,0,BluetoothProfile.STATE_CONNECTED);
            check(g.discover && !link.connected() && g.writes.isEmpty());
        }
        void enable()throws Exception{
            port.onServicesDiscovered(g,0);
            check(g.notify && g.writes.isEmpty() && !link.connected());
            port.onDescriptorWrite(g,new BluetoothGattDescriptor(),0);
            check(!link.connected() && g.writes.isEmpty());
            port.onDescriptorWrite(g,ch.cccd,0);
            check(g.priority);
        }
        byte[] packet(int mode)throws Exception{
            byte[] data=g.writes.poll(1,TimeUnit.SECONDS);
            check(data!=null && data.length==17 && data[4]==mode && (data[16]&255)==Wire.crc(data));
            return data;
        }
        void echo(byte[] bytes){
            if(Build.VERSION.SDK_INT>=33)port.onCharacteristicChanged(g,ch,bytes);
            else{ch.setValue(bytes);port.onCharacteristicChanged(g,ch);}
        }
        void failed()throws Exception{
            check(ended.poll(1500,TimeUnit.MILLISECONDS)!=null);
            check(!link.connected() && g.closed.await(1,TimeUnit.SECONDS));
            port.onConnectionStateChange(g,0,BluetoothProfile.STATE_CONNECTED);
            port.onDescriptorWrite(g,ch.cccd,0);
            echo(RemoteLinkTest.status((byte)1,Wire.ARMED));
            check(!link.connected() && ended.isEmpty());
        }
        @Override public void close(){link.close();}
    }
    private static void good(int sdk,int props,int expectedType,boolean reject)throws Exception{
        try(Session s=new Session(sdk)){
            s.ch.props=props;
            s.g.reject=reject;
            s.enable();
            s.packet(Wire.STOP);
            check(s.g.descriptor==((props&16)!=0?1:2) && s.g.writeType==expectedType);
            check(sdk>=33 ? s.g.oldApi==0 && s.g.newApi>=2 : s.g.newApi==0 && s.g.oldApi>=2);
            s.port.onCharacteristicWrite(s.g,s.ch,0);
            byte seq=s.packet(Wire.IDLE)[3];
            check(!s.link.feedbackFresh(System.nanoTime()/1000000));
            s.port.onCharacteristicWrite(s.g,s.ch,0);
            byte[] ack=RemoteLinkTest.status(seq,Wire.READY);
            s.port.onCharacteristicChanged(s.g,new BluetoothGattCharacteristic(),ack);
            check(!s.link.feedbackFresh(System.nanoTime()/1000000));
            s.echo(Arrays.copyOfRange(ack,0,4));
            check(!s.link.feedbackFresh(System.nanoTime()/1000000));
            s.echo(Arrays.copyOfRange(ack,4,ack.length));
            check(s.link.state()==Wire.READY);
            s.echo(RemoteLinkTest.status(seq,Wire.ARMED));
            check(s.link.canDrive(System.nanoTime()/1000000));
            long epoch=s.link.epoch();
            s.link.offer(Wire.RATE,50,80,-33,0,epoch);
            byte[] command=s.packet(Wire.RATE);
            check(command[5]==50 && command[6]==80 && command[9]==-33);
            s.link.offer(Wire.STOP,0,0,0,0,epoch);
            check(s.g.writes.isEmpty());
            s.port.onCharacteristicWrite(s.g,s.ch,0);
            s.packet(Wire.STOP);
            s.port.onCharacteristicWrite(s.g,s.ch,0);
            s.port.onConnectionStateChange(s.g,133,BluetoothProfile.STATE_DISCONNECTED);
            s.failed();
        }
    }
    public static void main(String[] args)throws Exception{
        for(int sdk:new int[]{23,30,31,32,33,35}){
            good(sdk,4|16,1,false);
            good(sdk,8|32,2,false);
            good(sdk,4|8|16,2,true);
        }
        for(int fault=0;fault<9;fault++)try(Session s=new Session(35)){
            switch(fault){
                case 0:s.g.service=null;s.port.onServicesDiscovered(s.g,0);break;
                case 1:s.ch.cccd=null;s.port.onServicesDiscovered(s.g,0);break;
                case 2:s.ch.props=16;s.port.onServicesDiscovered(s.g,0);break;
                case 3:s.ch.props=4;s.port.onServicesDiscovered(s.g,0);break;
                case 4:s.port.onServicesDiscovered(s.g,0);s.port.onDescriptorWrite(s.g,s.ch.cccd,5);break;
                case 5:s.enable();s.packet(Wire.STOP);break; // missing write callback
                case 6:s.enable();s.packet(Wire.STOP);s.port.onCharacteristicWrite(s.g,s.ch,133);break;
                case 7:s.link.close();break;
                case 8:s.g.reject=true;s.enable();break;
            }
            s.failed();
            check(s.g.writes.isEmpty());
        }
        System.out.println("PASS HC-08 GATT mock 18 sessions and 9 faults: Android API 23/30/31/32/33/35, CCCD, write types, fragment, timeout, late callback");
    }
}
