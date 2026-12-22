package cn.h723.remote;

import android.bluetooth.*;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import java.io.IOException;
import java.util.UUID;

/** One HC-08 GATT session. A single worker submits writes, callback threads complete them. */
final class BleUart extends BluetoothGattCallback implements Radio {
    static final UUID SERVICE=UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb");
    static final UUID DATA=UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private enum Phase { NEW, CONNECTING, DISCOVERING, SUBSCRIBING, READY, WRITING, FAILED, CLOSED }
    private Phase phase=Phase.NEW;
    private final Context context;
    private final BluetoothDevice device;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic data;
    private BluetoothGattDescriptor subscription;
    private int writeType;
    private Receiver sink;
    private String reason="HC-08 已断开";

    BleUart(Context context,BluetoothDevice device){
        this.context=context.getApplicationContext();
        this.device=device;
    }
    public boolean ble(){return true;}

    public synchronized void open(Receiver receiver)throws IOException,InterruptedException{
        if(phase!=Phase.NEW)throw new IOException(reason);
        sink=receiver;
        phase=Phase.CONNECTING;
        gatt=device.connectGatt(context,false,this,BluetoothDevice.TRANSPORT_LE);
        if(gatt==null)throw new IOException("无法连接 HC-08，请检查蓝牙权限");
        awaitReady(12000,"HC-08 连接超时，确认模块已上电且未被占用");
    }

    private void awaitReady(int timeout,String message)throws IOException,InterruptedException{
        long end=SystemClock.elapsedRealtime()+timeout;
        while(phase!=Phase.READY){
            if(phase==Phase.CLOSED || phase==Phase.FAILED)throw new IOException(reason);
            long left=end-SystemClock.elapsedRealtime();
            if(left<=0){
                phase=Phase.FAILED;
                reason=message;
                throw new IOException(reason);
            }
            wait(left);
        }
    }

    private void fail(BluetoothGatt source,String message){
        Receiver notify;
        synchronized(this){
            if(source!=gatt || phase==Phase.CLOSED || phase==Phase.FAILED)return;
            notify=phase==Phase.READY?sink:null;
            phase=Phase.FAILED;
            reason=message;
            notifyAll();
        }
        // A blocked open/write reports its own exception on the worker.
        if(notify!=null)notify.failed(message);
    }

    @Override public void onConnectionStateChange(BluetoothGatt source,int status,int state){
        if(status!=BluetoothGatt.GATT_SUCCESS || state==BluetoothProfile.STATE_DISCONNECTED){
            fail(source,"HC-08 连接中断（"+status+"），请重新连接");return;
        }
        if(state!=BluetoothProfile.STATE_CONNECTED)return;
        synchronized(this){
            if(source!=gatt || phase!=Phase.CONNECTING)return;
            phase=Phase.DISCOVERING;
        }
        try{if(source.discoverServices())return;}catch(RuntimeException ignored){}
        fail(source,"无法读取 HC-08 服务");
    }

    @Override public void onServicesDiscovered(BluetoothGatt source,int status){
        synchronized(this){if(source!=gatt || phase!=Phase.DISCOVERING)return;}
        if(status!=BluetoothGatt.GATT_SUCCESS){fail(source,"HC-08 服务发现失败（"+status+"）");return;}
        try{
            BluetoothGattService service=source.getService(SERVICE);
            BluetoothGattCharacteristic ch=service==null?null:service.getCharacteristic(DATA);
            if(ch==null){fail(source,"未找到 HC-08 透传服务 FFE0 / FFE1，请核对模块");return;}
            int props=ch.getProperties();
            boolean noResponse=(props & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)!=0;
            boolean notifications=(props & BluetoothGattCharacteristic.PROPERTY_NOTIFY)!=0;
            BluetoothGattDescriptor descriptor=ch.getDescriptor(CCCD);
            if(!noResponse && (props & BluetoothGattCharacteristic.PROPERTY_WRITE)==0){
                fail(source,"HC-08 的 FFE1 不支持写入");return;
            }
            if(descriptor==null || (!notifications && (props & BluetoothGattCharacteristic.PROPERTY_INDICATE)==0)){
                fail(source,"HC-08 缺少回信通道，请检查 FFE1 和 2902");return;
            }
            synchronized(this){
                if(source!=gatt || phase!=Phase.DISCOVERING)return;
                phase=Phase.SUBSCRIBING;
                data=ch;
                subscription=descriptor;
                writeType=noResponse?BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE:
                                      BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
            }
            byte[] value=notifications?BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE:
                                       BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
            if(source.setCharacteristicNotification(ch,true)){
                if(Build.VERSION.SDK_INT>=33){
                    if(source.writeDescriptor(descriptor,value)==BluetoothStatusCodes.SUCCESS)return;
                }else if(descriptor.setValue(value) && source.writeDescriptor(descriptor))return;
            }
        }catch(RuntimeException ignored){}
        fail(source,"HC-08 通知订阅失败，请检查附近设备权限");
    }

    @Override public void onDescriptorWrite(BluetoothGatt source,BluetoothGattDescriptor descriptor,int status){
        synchronized(this){
            if(source!=gatt || phase!=Phase.SUBSCRIBING || descriptor!=subscription)return;
            if(status==BluetoothGatt.GATT_SUCCESS){
                try{source.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);}
                catch(RuntimeException ignored){} // optional hint, not a readiness condition
                phase=Phase.READY;
                notifyAll();
                return;
            }
        }
        fail(source,"HC-08 未开启回信（"+status+"）");
    }

    @Override public void onCharacteristicChanged(BluetoothGatt source,BluetoothGattCharacteristic ch){
        // Pre-33 stacks deliver a mutable cached value. Consume synchronously.
        onCharacteristicChanged(source,ch,ch.getValue());
    }
    @Override public void onCharacteristicChanged(BluetoothGatt source,BluetoothGattCharacteristic ch,byte[] bytes){
        Receiver receiver;
        synchronized(this){
            if(source!=gatt || ch!=data || (phase!=Phase.READY && phase!=Phase.WRITING))return;
            receiver=sink;
        }
        if(bytes!=null && bytes.length>0)receiver.receive(bytes,bytes.length);
    }

    private boolean submit(byte[] frame,int type){
        if(Build.VERSION.SDK_INT>=33)
            return gatt.writeCharacteristic(data,frame,type)==BluetoothStatusCodes.SUCCESS;
        data.setWriteType(type);
        return data.setValue(frame) && gatt.writeCharacteristic(data);
    }

    public synchronized void write(byte[] frame)throws IOException,InterruptedException{
        if(phase!=Phase.READY)throw new IOException(reason);
        // One 17-byte command fits even the default ATT MTU. Never queue chunks.
        if(frame.length!=17)throw new IOException("控制帧长度错误");
        phase=Phase.WRITING;
        if(!submit(frame,writeType)){
            // Only retry an operation rejected before submission, never a timed out motion.
            if(writeType!=BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE ||
               (data.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE)==0 ||
               !submit(frame,BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT))
                throw new IOException("HC-08 写入被拒绝，请重新连接");
            writeType=BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        }
        awaitReady(200,"HC-08 写入超时，已停止发送");
    }

    @Override public void onCharacteristicWrite(BluetoothGatt source,BluetoothGattCharacteristic ch,int status){
        synchronized(this){
            if(source!=gatt || ch!=data || phase!=Phase.WRITING)return;
            if(status==BluetoothGatt.GATT_SUCCESS){
                phase=Phase.READY;
                notifyAll();
                return;
            }
        }
        fail(source,"HC-08 写入失败（"+status+"）");
    }

    public void close(){
        BluetoothGatt current;
        synchronized(this){
            current=gatt;
            phase=Phase.CLOSED;
            gatt=null;
            sink=null;
            notifyAll();
        }
        if(current!=null){
            try{current.disconnect();}catch(RuntimeException ignored){}
            try{current.close();}catch(RuntimeException ignored){}
        }
    }
}
