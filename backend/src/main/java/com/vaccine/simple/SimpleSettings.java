package com.vaccine.simple;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.nio.file.*;
import java.util.*;

/** Reuses the existing identity keys without registering the old business components. */
@Component
public class SimpleSettings {
    private final IdentityProtection identity;
    private final Path runtime;
    private final Map<String,Object> institution;
    public SimpleSettings(ObjectMapper json, @Value("${simple.runtime-dir:../.runtime/simple}") String directory,
                          @Value("${simple.identity-dir:../.runtime}") String identityDirectory) throws Exception {
        identity=new IdentityProtection(Path.of(identityDirectory).toAbsolutePath().normalize());
        runtime=Path.of(directory).toAbsolutePath().normalize();Files.createDirectories(runtime);
        Path file=runtime.resolve("fixed-location.json");
        if(!Files.exists(file)) Files.writeString(file,json.writeValueAsString(Map.of("name","虚构演示固定接种服务中心","address","虚构演示路1号固定接种点","phone","010-12345678","max_shift_capacity",10)),StandardOpenOption.CREATE_NEW);
        institution=Collections.unmodifiableMap(json.readValue(Files.readString(file),new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){}));
        for(String field:List.of("name","address"))Input.text(institution,field,150);
        Input.check(Input.text(institution,"phone",30).matches("(?:1[3-9][0-9]{9}|0[1-9][0-9]{1,2}-?[1-9][0-9]{6,7}(?:-[0-9]{1,6})?)"),"固定机构电话格式无效");
        Input.quantity(institution,"max_shift_capacity");
    }
    public Map<String,Object> institution() { return institution; }
    public int capacity() { return ((Number)institution.get("max_shift_capacity")).intValue(); }
    public String location() { return institution.get("name")+" · "+institution.get("address"); }
    public String digest(String type,String document) { return identity.digest(type,document); }
    public String encrypt(String document) { return identity.encrypt(document); }
    public void bootstrap(String password) throws Exception {
        Files.writeString(runtime.resolve("bootstrap-admin.txt"),"账号：admin\n初始密码："+password+"\n请妥善保管。\n",StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING);
    }
}
