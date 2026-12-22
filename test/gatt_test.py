"""JVM fakes for a BLE peripheral. This runs outside app.jar after SDK compilation."""
from pathlib import Path
import subprocess

BT = "android.bluetooth"
STUBS = {
    "android.content.Context": "public class Context { public Context getApplicationContext(){return this;} }",
    "android.os.Build": "public class Build { public static class VERSION {public static int SDK_INT;} }",
    "android.os.SystemClock": "public class SystemClock {public static long elapsedRealtime(){return System.nanoTime()/1000000;}}",
    "BluetoothStatusCodes": "public class BluetoothStatusCodes {public static final int SUCCESS=0;}",
    "BluetoothProfile": "public class BluetoothProfile {public static final int STATE_CONNECTED=2,STATE_DISCONNECTED=0;}",
    "BluetoothDevice": """
public class BluetoothDevice {
    public static final int TRANSPORT_LE=2;
    public final BluetoothGatt g=new BluetoothGatt();
    public BluetoothGatt connectGatt(android.content.Context context,boolean auto,BluetoothGattCallback cb,int type){
        if(auto || type!=TRANSPORT_LE)throw new AssertionError();
        g.callback=cb;
        g.open.countDown();
        return g;
    }
}""",
    "BluetoothGattCallback": """
public class BluetoothGattCallback {
    public void onConnectionStateChange(BluetoothGatt g,int status,int state){}
    public void onServicesDiscovered(BluetoothGatt g,int status){}
    public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){}
    public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){}
    public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] bytes){}
    public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status){}
}""",
    "BluetoothGattService": """
public class BluetoothGattService {
    public BluetoothGattCharacteristic ch=new BluetoothGattCharacteristic();
    public BluetoothGattCharacteristic getCharacteristic(java.util.UUID id){
        if(!id.equals(java.util.UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")))throw new AssertionError();
        return ch;
    }
}""",
    "BluetoothGattCharacteristic": """
public class BluetoothGattCharacteristic {
    public static final int PROPERTY_WRITE_NO_RESPONSE=4,PROPERTY_WRITE=8,PROPERTY_NOTIFY=16,PROPERTY_INDICATE=32,
        WRITE_TYPE_NO_RESPONSE=1,WRITE_TYPE_DEFAULT=2;
    public int props=PROPERTY_WRITE_NO_RESPONSE | PROPERTY_NOTIFY,type;
    public BluetoothGattDescriptor cccd=new BluetoothGattDescriptor();
    public int getProperties(){return props;}
    public BluetoothGattDescriptor getDescriptor(java.util.UUID id){
        if(!id.equals(java.util.UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")))throw new AssertionError();
        return cccd;
    }
    public void setWriteType(int t){type=t;}
    byte[] value;
    public byte[] getValue(){return value;}
    public boolean setValue(byte[] v){value=v;return true;}
}""",
    "BluetoothGattDescriptor": """
public class BluetoothGattDescriptor {
    public static final byte[] ENABLE_NOTIFICATION_VALUE={1,0},ENABLE_INDICATION_VALUE={2,0};
    byte[] value;
    public boolean setValue(byte[] v){value=v;return true;}
}""",
    "BluetoothGatt": """
import java.util.concurrent.*;
public class BluetoothGatt {
    public static final int GATT_SUCCESS=0,CONNECTION_PRIORITY_HIGH=1;
    public BluetoothGattCallback callback;
    public final CountDownLatch open=new CountDownLatch(1),closed=new CountDownLatch(1);
    public final BlockingQueue<byte[]> writes=new LinkedBlockingQueue<>();
    public BluetoothGattService service=new BluetoothGattService();
    public boolean notify,discover,priority,reject;
    public int descriptor,writeType,oldApi,newApi;
    public boolean discoverServices(){return discover=true;}
    public BluetoothGattService getService(java.util.UUID id){
        if(!id.equals(java.util.UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")))throw new AssertionError();
        return service;
    }
    public boolean setCharacteristicNotification(BluetoothGattCharacteristic c,boolean enabled){return notify=enabled;}
    public boolean writeDescriptor(BluetoothGattDescriptor d){oldApi++;descriptor=d.value[0];return true;}
    public int writeDescriptor(BluetoothGattDescriptor d,byte[] v){newApi++;descriptor=v[0];return 0;}
    public boolean requestConnectionPriority(int p){return priority=p==1;}
    private boolean send(int type,byte[] bytes){
        if(!priority || !notify || bytes.length!=17 || descriptor==0)throw new AssertionError();
        if(reject && type==1)return false;
        writeType=type;writes.add(bytes.clone());return true;
    }
    public boolean writeCharacteristic(BluetoothGattCharacteristic c){oldApi++;return send(c.type,c.value);}
    public int writeCharacteristic(BluetoothGattCharacteristic c,byte[] b,int t){newApi++;return send(t,b)?0:201;}
    public void disconnect(){}
    public void close(){closed.countDown();}
}"""
}


def test(java_bin: Path, root: Path, work: Path):
    dest = work / "gatt"
    src = root / "src/cn/h723/remote"
    files = [src / (name+".java") for name in ("Sticks", "Radio", "BlePacer", "BleUart", "Wire", "RemoteLink")]
    files.extend([root / "test/GattTest.java", root / "test/RemoteLinkTest.java"])
    for name, source in STUBS.items():
        pkg, _, cls = name.rpartition(".")
        pkg = pkg or BT
        file = dest / pkg.replace(".", "/") / (cls + ".java")
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text("package "+pkg+";\n"+source, encoding="utf-8")
        files.append(file)
    subprocess.run([java_bin / "javac", "-encoding", "UTF-8", "-d", dest, *files],
                   check=True, timeout=45)
    for name in ("RemoteLinkTest", "GattTest"):
        subprocess.run([java_bin / "java", "-cp", dest, "cn.h723.remote."+name], check=True, timeout=30)
