package cn.h723.remote;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;

/** Only active in the foreground while the vehicle link is closed. */
final class AppUpdater {
    private final RemoteActivity ui;
    private final Button badge;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final PackageInfo installed;
    private int generation,announced;
    private boolean active,waitingForPermission;
    private Thread worker;
    private RemoteRelease available;
    private UpdateInfo lastGithub;
    private long nextGithub;
    private AlertDialog progress;

    AppUpdater(RemoteActivity activity,Button button){
        ui=activity;
        badge=button;
        try{installed=ui.getPackageManager().getPackageInfo(ui.getPackageName(),flags());}
        catch(PackageManager.NameNotFoundException ex){throw new IllegalStateException(ex);}
        badge.setOnClickListener(v->{
            if(!active)return;
            if(available!=null)offer(available);
            else check(true,"");
        });
        render();
    }

    private static int flags(){
        return Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
    }
    private static byte[] certificate(PackageInfo pkg)throws GeneralSecurityException{
        android.content.pm.Signature[] signatures;
        if(Build.VERSION.SDK_INT>=28)signatures=pkg.signingInfo==null?null:pkg.signingInfo.getApkContentsSigners();
        else signatures=pkg.signatures;
        if(signatures==null || signatures.length!=1)throw new GeneralSecurityException();
        return signatures[0].toByteArray();
    }
    private PublicKey verificationKey()throws GeneralSecurityException{
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(new ByteArrayInputStream(certificate(installed))).getPublicKey();
    }
    private void verifyArchive(File file,UpdateInfo info)throws GeneralSecurityException{
        PackageInfo pkg=ui.getPackageManager().getPackageArchiveInfo(file.getPath(),flags());
        if(pkg==null || !installed.packageName.equals(pkg.packageName) || pkg.versionCode!=info.code ||
           !info.name.equals(pkg.versionName) || !info.newerThan(installed.versionCode) ||
           !MessageDigest.isEqual(certificate(installed),certificate(pkg)))throw new GeneralSecurityException();
    }

    private void render(){
        badge.setEnabled(worker==null);
        badge.setText(worker!=null?"检查中":available==null?"v"+installed.versionName+" ↻":"更新 "+available.info.name);
        badge.setTextColor(available==null?ConsoleStyle.MUTED:ConsoleStyle.GOLD);
        badge.setContentDescription("当前版本 "+installed.versionName+"，点击检查更新");
    }

    private final Runnable poll=new Runnable(){
        @Override public void run(){
            if(!active)return;
            if(ui.hasWindowFocus() && worker==null)check(false,"");
            main.postDelayed(this,60000);
        }
    };

    void enabled(boolean enabled){
        if(active==enabled)return;
        active=enabled;
        badge.setVisibility(active?View.VISIBLE:View.GONE);
        if(!active){
            main.removeCallbacks(poll);
            cancel();
            return;
        }
        render();
        if(waitingForPermission){
            waitingForPermission=false;
            if(canInstall())install();
            else toast("未允许安装。可稍后点击版本号重试。");
        }
        main.postDelayed(poll,1200);
    }

    private void cancel(){
        generation++;
        if(worker!=null)worker.interrupt();
        worker=null;
        if(progress!=null)progress.dismiss();
        progress=null;
        render();
    }
    private void toast(String text){Toast.makeText(ui,text,Toast.LENGTH_LONG).show();}

    private void check(boolean manual,String address){
        if(!active || worker!=null)return;
        final int token=++generation;
        worker=new Thread(()->{
            String problem=null;
            LocalUpdate lan=null;
            UpdateInfo github=null;
            boolean checkWeb=address.isEmpty() && (manual || android.os.SystemClock.elapsedRealtime()>=nextGithub);
            try{
                PublicKey key=verificationKey();
                try{lan=LocalUpdate.find(key,address);}
                catch(IOException|RuntimeException ex){problem="局域网检查失败。";}
                if(checkWeb){
                    try{github=RemoteRelease.github(key);}
                    catch(IOException|RuntimeException ex){problem="GitHub 暂时无法访问或尚未发布版本。";}
                }else if(address.isEmpty())github=lastGithub;
            }catch(GeneralSecurityException ex){problem="更新签名不匹配，已拒绝。";}
            final RemoteRelease result=RemoteRelease.choose(github,lan);
            final UpdateInfo online=github;
            final String error=problem;
            main.post(()->{
                if(token!=generation || !active)return;
                worker=null;
                if(checkWeb){
                    lastGithub=online;
                    nextGithub=android.os.SystemClock.elapsedRealtime()+(online==null?60000:300000);
                }
                available=result!=null && result.info.newerThan(installed.versionCode)?result:null;
                render();
                if(!ui.hasWindowFocus())return;
                if(available!=null){
                    if(manual || result.info.code>announced)offer(result);
                }else if(manual){
                    if(result!=null && error==null)toast("当前版本 "+installed.versionName+"，没有更高版本。");
                    else if(result!=null)toast(error+"其余来源没有更高版本。");
                    else missing(error);
                }
            });
        },"H723-check");
        render();
        worker.start();
    }

    private void missing(String problem){
        EditText address=new EditText(ui);
        address.setHint("电脑 IPv4 地址（可选）");
        address.setSingleLine();
        address.setInputType(InputType.TYPE_CLASS_PHONE);
        new AlertDialog.Builder(ui).setTitle("检查更新 · "+installed.versionName)
            .setMessage((problem==null?"没有可用的更新来源。":problem)+
                "\n留空重试 GitHub 和局域网。也可以打开「开启手机更新」，输入电脑地址只检查局域网。")
            .setView(address).setNegativeButton("关闭",null)
            .setPositiveButton("重新检查",(d,i)->check(true,address.getText().toString().trim())).show();
    }
    private void offer(RemoteRelease update){
        if(!active || worker!=null)return;
        UpdateInfo info=update.info;
        announced=info.code;
        new AlertDialog.Builder(ui).setTitle("舵轮遥控 "+installed.versionName+" → "+info.name)
            .setMessage((update.local==null?"GitHub Releases":"局域网电脑")+" · "+info.notes+"\n\n安装包 "+((info.size+1023)/1024)+" KB · 安装后保留设置")
            .setNegativeButton("稍后",null)
            .setPositiveButton("下载更新",(d,i)->download(update)).show();
    }

    private void download(RemoteRelease update){
        if(!active || worker!=null)return;
        final int token=++generation;
        progress=new AlertDialog.Builder(ui).setTitle("正在获取 "+update.info.name)
            .setMessage("下载后将核对文件和签名。")
            .setNegativeButton("取消",(d,i)->cancel()).setOnCancelListener(d->cancel()).show();
        worker=new Thread(()->{
            File incoming=null;
            String problem=null;
            try{
                incoming=File.createTempFile("update-",".apk",ui.getCacheDir());
                update.download(incoming);
                verifyArchive(incoming,update.info);
            }catch(GeneralSecurityException ex){problem="应用签名或版本不一致，已拒绝安装。";}
            catch(IOException|RuntimeException ex){problem="下载或校验失败，请检查网络并重新检查版本。";}
            final File file=incoming;
            final String error=problem;
            main.post(()->{
                if(token!=generation || !active){
                    if(file!=null)file.delete();
                    return;
                }
                worker=null;
                progress.dismiss();
                progress=null;
                if(error!=null || file==null || !file.renameTo(UpdateProvider.file(ui))){
                    if(file!=null)file.delete();
                    available=null;
                    toast(error!=null?error:"无法保存安装包，请检查手机存储空间。");
                }else install();
                render();
            });
        },"H723-download");
        worker.start();
    }

    private boolean canInstall(){
        return Build.VERSION.SDK_INT<26 || ui.getPackageManager().canRequestPackageInstalls();
    }

    private void install(){
        if(!active || !UpdateProvider.file(ui).isFile())return;
        try{
            if(!canInstall()){
                new AlertDialog.Builder(ui).setTitle("允许安装更新")
                    .setMessage("请在下一页允许「舵轮遥控」安装应用，然后返回确认更新。")
                    .setNegativeButton("稍后",null)
                    .setPositiveButton("去设置",(d,i)->{
                        if(!active)return;
                        try{
                            waitingForPermission=true;
                            ui.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:"+ui.getPackageName())));
                        }catch(RuntimeException ex){
                            waitingForPermission=false;
                            toast("请在系统设置中允许舵轮遥控安装应用。");
                        }
                    }).show();
                return;
            }
            Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateProvider.URI,UpdateProvider.MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ui.startActivity(intent);
        }catch(RuntimeException ex){toast("无法打开系统安装界面，请检查手机的安装权限。");}
    }
}
