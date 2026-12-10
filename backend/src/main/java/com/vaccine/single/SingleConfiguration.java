package com.vaccine.single;

import com.vaccine.security.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@RequiredArgsConstructor
public class SingleConfiguration implements WebMvcConfigurer {
    private final AuthInterceptor auth;
    @Bean public BCryptPasswordEncoder passwordEncoder() {return new BCryptPasswordEncoder();}
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(auth).addPathPatterns("/api/**").excludePathPatterns("/api/auth/login","/api/auth/register","/api/ping","/api/demo-clock");
    }
}
