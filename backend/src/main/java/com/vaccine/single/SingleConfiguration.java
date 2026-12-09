package com.vaccine.single;

import com.vaccine.security.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
@RequiredArgsConstructor
public class SingleConfiguration implements WebMvcConfigurer {
    private final AuthInterceptor auth;
    @Bean public BCryptPasswordEncoder passwordEncoder() {return new BCryptPasswordEncoder();}
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(auth).addPathPatterns("/api/**").excludePathPatterns("/api/auth/login","/api/auth/register","/api/ping");
    }
    @Bean public java.time.Clock businessClock() {return java.time.Clock.system(Rules.ZONE);}
}
