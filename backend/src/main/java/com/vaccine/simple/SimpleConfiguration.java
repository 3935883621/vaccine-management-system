package com.vaccine.simple;

import com.vaccine.security.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.servlet.config.annotation.*;
import java.time.*;

@Configuration
@org.springframework.scheduling.annotation.EnableScheduling
@RequiredArgsConstructor
public class SimpleConfiguration implements WebMvcConfigurer {
    private final AuthInterceptor auth;
    @Bean public BCryptPasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
    @Bean public DemoClock businessClock() { return new DemoClock(true); }
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(auth).addPathPatterns("/api/**")
            .excludePathPatterns("/api/auth/login", "/api/auth/register", "/api/ping");
    }
}
