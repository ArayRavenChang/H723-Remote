package cn.h723.remote;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.provider.Settings;
import android.widget.ArrayAdapter;
import java.util.*;

/** No background discovery or automatic connection. Only the user selects a device. */
final class BluetoothPicker {
    interface Listener {
        void chosen(BluetoothDevice device,boolean ble);
        void problem(String text);
    }
    private static final int BLE_PERMISSION=41,CLASSIC_PERMISSION=42;
    private static final ParcelUuid SEARCH=ParcelUuid.fromString("0000fff0-0000-1000-8000-00805f9b34fb");
    private final Activity ui;
    private final Listener listener;
    private final Handler main=new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private BluetoothLeScanner scanner;
    private ScanCallback scan;
    private final Runnable timeout=()->endScan("搜索结束");

    BluetoothPicker(Activity ui,Listener listener){this.ui=ui;this.listener=listener;}
    void show(){
        dismiss();
        dialog=new AlertDialog.Builder(ui).setTitle("连接车上的蓝牙模块")
            .setItems(new String[]{"HC-08   ·   搜索低功耗蓝牙","HC-04   ·   已配对的经典蓝牙"},
                (d,i)->request(i==0))
            .setNeutralButton("蓝牙设置",(d,i)->settings(Settings.ACTION_BLUETOOTH_SETTINGS))
            .setNegativeButton("取消",null).show();
    }
    private void settings(String action){
        try{ui.startActivity(new Intent(action));}
        catch(RuntimeException ex){listener.problem("请打开系统设置检查蓝牙和权限。");}
    }
    private String[] permissions(boolean ble){
        if(Build.VERSION.SDK_INT>=31)return ble?
            new String[]{Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_SCAN}:
            new String[]{Manifest.permission.BLUETOOTH_CONNECT};
        return ble?new String[]{Manifest.permission.ACCESS_FINE_LOCATION}:new String[0];
    }
    private boolean allowed(boolean ble){
        for(String p:permissions(ble))if(ui.checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)return false;
        return true;
    }
    private void request(boolean ble){
        if(allowed(ble))select(ble);
        else ui.requestPermissions(permissions(ble),ble?BLE_PERMISSION:CLASSIC_PERMISSION);
    }
    void permissionResult(int code){
        if(ui.isFinishing() || ui.isDestroyed() || (code!=BLE_PERMISSION && code!=CLASSIC_PERMISSION))return;
        boolean ble=code==BLE_PERMISSION;
        if(allowed(ble))select(ble);
        else listener.problem(Build.VERSION.SDK_INT>=31?"请允许「附近的设备」后重试。":"此安卓版本搜索 HC-08 需要定位权限。");
    }
    private void select(boolean ble){
        try{
            BluetoothManager manager=(BluetoothManager)ui.getSystemService(Activity.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
            if(adapter==null){listener.problem("这台设备没有蓝牙适配器。");return;}
            if(!adapter.isEnabled()){
                explain("请先打开手机蓝牙。",Settings.ACTION_BLUETOOTH_SETTINGS);return;
            }
            if(!ble){classic(adapter);return;}
            if(Build.VERSION.SDK_INT<31){
                LocationManager location=(LocationManager)ui.getSystemService(Activity.LOCATION_SERVICE);
                if(location!=null && (Build.VERSION.SDK_INT>=28?!location.isLocationEnabled():
                   Settings.Secure.getInt(ui.getContentResolver(),Settings.Secure.LOCATION_MODE,0)==0)){
                    explain("此安卓版本搜索 BLE 设备需要打开系统定位。",Settings.ACTION_LOCATION_SOURCE_SETTINGS);
                    return;
                }
            }
            discover(adapter);
        }catch(RuntimeException ex){
            dismiss();
            listener.problem("无法使用蓝牙，请检查权限和蓝牙开关。");
        }
    }
    private void explain(String message,String action){
        dialog=new AlertDialog.Builder(ui).setMessage(message)
            .setPositiveButton("系统设置",(d,i)->settings(action)).setNegativeButton("取消",null).show();
    }

    private void classic(BluetoothAdapter adapter){
        ArrayList<BluetoothDevice> devices=new ArrayList<>();
        for(BluetoothDevice d:adapter.getBondedDevices())if(d.getType()!=BluetoothDevice.DEVICE_TYPE_LE)devices.add(d);
        Collections.sort(devices,(a,b)->String.valueOf(a.getName()).compareToIgnoreCase(String.valueOf(b.getName())));
        String[] names=new String[devices.size()];
        for(int i=0;i<names.length;i++){
            BluetoothDevice d=devices.get(i);
            names[i]=String.valueOf(d.getName())+"\n"+d.getAddress();
        }
        AlertDialog.Builder builder=new AlertDialog.Builder(ui).setTitle("已配对的经典蓝牙");
        if(names.length>0)builder.setItems(names,(d,i)->listener.chosen(devices.get(i),false));
        else builder.setMessage("请先在系统蓝牙设置中与 HC-04 配对。");
        dialog=builder.setPositiveButton("蓝牙设置",(d,i)->settings(Settings.ACTION_BLUETOOTH_SETTINGS))
            .setNegativeButton("取消",null).show();
    }
    private void discover(BluetoothAdapter adapter){
        stopScan();
        scanner=adapter.getBluetoothLeScanner();
        if(scanner==null){listener.problem("当前设备无法扫描低功耗蓝牙。");return;}
        ArrayList<BluetoothDevice> devices=new ArrayList<>();
        ArrayAdapter<String> rows=new ArrayAdapter<>(ui,android.R.layout.simple_list_item_1);
        Set<String> added=new HashSet<>();
        Map<String,ScanResult> other=new LinkedHashMap<>();
        class Results extends ScanCallback {
            boolean all;
            void list(ScanResult result){
                if(result==null || result.getDevice()==null)return;
                try{
                    BluetoothDevice device=result.getDevice();
                    String address=device.getAddress();
                    if(added.contains(address))return;
                    ScanRecord record=result.getScanRecord();
                    String name=record==null?null:record.getDeviceName();
                    if(name==null)name=device.getName();
                    List<ParcelUuid> services=record==null?null:record.getServiceUuids();
                    boolean possible=(name!=null && name.toUpperCase(Locale.ROOT).replace("-","").replace("_","").contains("HC08")) ||
                        (services!=null && (services.contains(SEARCH) || services.contains(new ParcelUuid(BleUart.SERVICE))));
                    if(!possible && !all){other.put(address,result);return;}
                    added.add(address);
                    devices.add(device);
                    rows.add((name==null?"未命名设备":name)+"   ·   "+address);
                    dialog.setTitle("选择 HC-08  ·  已找到 "+devices.size()+" 台");
                }catch(SecurityException ex){endScan("扫描权限已撤销");}
            }
            public void onScanResult(int type,ScanResult result){main.post(()->{if(scan==this)list(result);});}
            public void onBatchScanResults(List<ScanResult> batch){main.post(()->{if(scan==this)for(ScanResult r:batch)list(r);});}
            public void onScanFailed(int code){
                main.post(()->{if(scan==this)endScan("扫描失败（"+code+"），请稍后重试");});
            }
            void reveal(){
                all=true;
                for(ScanResult r:other.values())list(r);
                other.clear();
            }
        }
        Results callback=new Results();
        scan=callback;
        AlertDialog picker=new AlertDialog.Builder(ui).setTitle("搜索 HC-08  ·  12 秒")
            .setAdapter(rows,(d,i)->{
                stopScan();
                if(allowed(true))listener.chosen(devices.get(i),true);
                else listener.problem("蓝牙权限已撤销，请重新授权。");
            })
            .setPositiveButton("重新扫描",(d,i)->select(true))
            .setNeutralButton("显示全部",null).setNegativeButton("取消",null).create();
        dialog=picker;
        picker.setOnDismissListener(d->{if(scan==callback)stopScan();});
        picker.show();
        picker.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            callback.reveal();v.setEnabled(false);
        });
        scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),callback);
        main.postDelayed(timeout,12000);
    }
    private void endScan(String message){
        stopScan();
        if(dialog!=null && dialog.isShowing())dialog.setTitle(message+" · 未找到可点「显示全部」");
    }
    private void stopScan(){
        main.removeCallbacks(timeout);
        ScanCallback current=scan;
        scan=null;
        if(scanner!=null && current!=null)try{scanner.stopScan(current);}catch(RuntimeException ignored){}
        scanner=null;
    }
    void dismiss(){
        stopScan();
        if(dialog!=null)dialog.dismiss();
        dialog=null;
    }
}
