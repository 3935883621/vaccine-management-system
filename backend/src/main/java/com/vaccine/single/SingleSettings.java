package com.vaccine.single;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;

/** One institution, file-backed configuration and distinct encryption/deduplication keys. */
@Component
public class SingleSettings {
    private final ObjectMapper json;
    private final Path directory;
    private final byte[] encryptionKey, identityKey;
    private Map<String,Object> institution;
    public SingleSettings(ObjectMapper json, @Value("${single.runtime-dir:../.runtime}") String directory) throws Exception {
        this.json=json; this.directory=Path.of(directory).toAbsolutePath().normalize();
        Files.createDirectories(this.directory);
        encryptionKey=key("identity-encryption.key"); identityKey=key("identity-deduplication.key");
        Path file=this.directory.resolve("institution.json");
        institution=Files.exists(file)?json.readValue(Files.readString(file),new TypeReference<>(){}):new LinkedHashMap<>(Map.of("name","单机构疫苗接种服务中心","address","待机构配置","phone","待机构配置"));
    }
    private byte[] key(String name) throws Exception {
        Path file=directory.resolve(name);
        if(!Files.exists(file)) { byte[] key=new byte[32]; new SecureRandom().nextBytes(key); Files.writeString(file,Base64.getEncoder().encodeToString(key),StandardOpenOption.CREATE_NEW); }
        return Base64.getDecoder().decode(Files.readString(file).trim());
    }
    public synchronized Map<String,Object> institution() { return Map.copyOf(institution); }
    public synchronized void institution(Map<String,Object> value) throws Exception {
        Map<String,Object> clean=new LinkedHashMap<>();
        for(String field:List.of("name","address","phone")) clean.put(field,Rules.text(value,field,200));
        Rules.check(clean.get("phone").toString().matches("(?:1[3-9][0-9]{9}|0[1-9][0-9]{1,2}-?[1-9][0-9]{6,7}(?:-[0-9]{1,6})?)"),
            "机构联系电话格式无效，请填写11位手机号或带区号的座机号，如13800000000、010-12345678；分机格式为010-12345678-123");
        Path temp=directory.resolve("institution.json.tmp");
        Files.writeString(temp,json.writeValueAsString(clean));
        Files.move(temp,directory.resolve("institution.json"),StandardCopyOption.REPLACE_EXISTING);
        institution=clean;
    }
    public String digest(String type,String document) {
        try { var mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(identityKey,"HmacSHA256")); return HexFormat.of().formatHex(mac.doFinal((type+":"+document).getBytes(StandardCharsets.UTF_8))); }
        catch(Exception e) { throw new IllegalStateException(e); }
    }
    public String encrypt(String document) {
        try { byte[] iv=new byte[12];new SecureRandom().nextBytes(iv);var cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(encryptionKey,"AES"),new GCMParameterSpec(128,iv));return Base64.getEncoder().encodeToString(iv)+":"+Base64.getEncoder().encodeToString(cipher.doFinal(document.getBytes(StandardCharsets.UTF_8))); }
        catch(Exception e) { throw new IllegalStateException(e); }
    }
    public void bootstrapPassword(String password) throws Exception {
        Files.writeString(directory.resolve("bootstrap-admin.txt"),"账号：admin\n初始密码："+password+"\n请妥善保管并通过账号管理修改密码。\n",StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING);
    }
    public void backupAdministratorAccounts(List<Map<String,Object>> accounts) throws Exception {
        Files.writeString(directory.resolve("super-admin-migration-"+UUID.randomUUID()+".json"),
            json.writeValueAsString(Map.of("purpose","唯一超管迁移前账号角色与状态，保留原ID及业务引用", "accounts",accounts)),StandardOpenOption.CREATE_NEW);
    }
    public void reconcileDemoAdministrator(String username) throws Exception {
        Path file=directory.resolve("demo-accounts.json");
        if(!Files.exists(file))return;
        List<Map<String,Object>> original=json.readValue(Files.readString(file).replace("\uFEFF",""),new TypeReference<>(){});
        var admin=original.stream().filter(a->"SUPER_ADMIN".equals(a.get("role"))&&username.equals(a.get("username"))).findFirst();
        var accounts=new ArrayList<Map<String,Object>>();
        for(var a:original)if(!"SUPER_ADMIN".equals(a.get("role")))accounts.add(a);
        if(admin.isPresent())accounts.add(admin.get());
        else if("admin".equals(username)&&Files.exists(directory.resolve("bootstrap-admin.txt"))) {
            var matcher=java.util.regex.Pattern.compile("初始密码：([^\\r\\n]+)").matcher(Files.readString(directory.resolve("bootstrap-admin.txt")));
            if(matcher.find())accounts.add(Map.of("username",username,"password",matcher.group(1),"role","SUPER_ADMIN"));
        }
        if(!original.equals(accounts)) {
            Path temp=directory.resolve("demo-accounts.json.tmp");
            Files.writeString(temp,json.writeValueAsString(accounts));
            Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
