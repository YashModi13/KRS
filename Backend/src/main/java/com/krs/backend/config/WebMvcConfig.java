package com.krs.backend.config;

import com.krs.backend.websocket.RealtimeEventInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final RealtimeEventInterceptor realtimeEventInterceptor;

    public WebMvcConfig(RealtimeEventInterceptor realtimeEventInterceptor) {
        this.realtimeEventInterceptor = realtimeEventInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(realtimeEventInterceptor).addPathPatterns("/api/**");
    }
}
