package com.eneik.factory.retrieval;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers the retrieval inspection auth guard on the inspection paths so
 * unauthenticated callers are denied before any run data is read.
 */
@Configuration
public class RetrievalInspectionWebConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RetrievalInspectionAuthGuard())
                .addPathPatterns("/api/retrieval/runs", "/api/retrieval/runs/**");
    }
}
