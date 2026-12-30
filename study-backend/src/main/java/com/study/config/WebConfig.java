package com.study.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web配置
 */
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final JwtInterceptor jwtInterceptor;
    private final ProductAdminInterceptor productAdminInterceptor;
    private final QuestionAdminInterceptor questionAdminInterceptor;

    /**
     * 跨域配置
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true)
                .maxAge(3600);
    }

    /**
     * 拦截器配置
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(productAdminInterceptor).addPathPatterns("/admin/products/**");
        registry.addInterceptor(questionAdminInterceptor).addPathPatterns("/admin/questions/**");
        registry.addInterceptor(jwtInterceptor)
                .addPathPatterns("/**")
                // 排除不需要token的接口
                .excludePathPatterns(
                        "/users/login",
                        "/users",
                        "/health",
                        "/error",
                        "/admin/products/**",
                        "/product-admin.html",
                        "/admin/questions/**",
                        "/question-image-admin.html"
                );
    }
}
