package cn.h723.remote;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;

/** Build tool only. Never ship this class or the signing key in the app. */
public final class SignRelease {
    public static void main(String[] args)throws Exception{
        char[] password="android".toCharArray();
        KeyStore keys=KeyStore.getInstance(Path.of(args[0]).toFile(),password);
        String alias="androiddebugkey";
        var cert=keys.getCertificate(alias);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        String fingerprint=UpdateInfo.hex(sha.digest(cert.getEncoded()));
        if(!fingerprint.equals("bb3817fa10aa7d91f1dd52d123ead47b8790a974c9ebd265cba469b5f00e212c"))
            throw new SecurityException("Restore the original H723 signing key before publishing updates");
        byte[] apk=Files.readAllBytes(Path.of(args[1]));
        String notes=Files.readString(Path.of(args[2])).trim();
        String content="H723-Remote/1\n"+UpdateInfo.APP+"\n"+args[3]+"\n"+args[4]+"\n"
            +apk.length+"\n"+UpdateInfo.hex(sha.digest(apk))+"\n"+notes+"\n";
        Signature signer=Signature.getInstance("SHA256withRSA");
        signer.initSign((PrivateKey)keys.getKey(alias,password));
        signer.update(content.getBytes(StandardCharsets.UTF_8));
        byte[] info=(content+UpdateInfo.hex(signer.sign())+"\n").getBytes(StandardCharsets.UTF_8);
        UpdateInfo.verify(info,cert.getPublicKey());
        Files.write(Path.of(args[5]),info);
    }
}
