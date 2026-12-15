package com.vaccine.simple;

import javax.crypto.*;
import javax.crypto.spec.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;

/** Existing AES-GCM and separate HMAC keys are retained at their original paths. */
final class IdentityProtection {
    private final byte[] encryptionKey, digestKey;
    IdentityProtection(Path directory) throws Exception {
        Files.createDirectories(directory);encryptionKey=key(directory.resolve("identity-encryption.key"));digestKey=key(directory.resolve("identity-deduplication.key"));
    }
    private byte[] key(Path file) throws Exception {
        if(!Files.exists(file)){byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);Files.writeString(file,Base64.getEncoder().encodeToString(bytes),StandardOpenOption.CREATE_NEW);}
        byte[] value=Base64.getDecoder().decode(Files.readString(file).trim());if(value.length!=32)throw new IllegalStateException("身份密钥长度无效");return value;
    }
    String digest(String type,String document) {
        try { Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(digestKey,"HmacSHA256"));return HexFormat.of().formatHex(mac.doFinal((type+":"+document).getBytes(StandardCharsets.UTF_8))); }
        catch(Exception e){throw new IllegalStateException("身份摘要失败",e);}
    }
    String encrypt(String document) {
        try { byte[] iv=new byte[12];new SecureRandom().nextBytes(iv);Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(encryptionKey,"AES"),new GCMParameterSpec(128,iv));return Base64.getEncoder().encodeToString(iv)+":"+Base64.getEncoder().encodeToString(cipher.doFinal(document.getBytes(StandardCharsets.UTF_8))); }
        catch(Exception e){throw new IllegalStateException("身份加密失败",e);}
    }
}
