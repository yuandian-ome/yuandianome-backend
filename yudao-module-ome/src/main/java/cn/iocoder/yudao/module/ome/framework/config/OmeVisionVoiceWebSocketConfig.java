package cn.iocoder.yudao.module.ome.framework.config;

import cn.iocoder.yudao.framework.security.config.AuthorizeRequestsCustomizer;
import cn.iocoder.yudao.module.ome.controller.app.vision.OmeVisionVoiceWebSocketHandler;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceAuthService;
import cn.iocoder.yudao.module.ome.service.vision.OmeVisionVoiceService;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@Configuration
public class OmeVisionVoiceWebSocketConfig implements WebSocketConfigurer {

    @Resource
    private OmeVisionVoiceService voiceService;
    @Resource
    private OmeDeviceAuthService deviceAuthService;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(new OmeVisionVoiceWebSocketHandler(voiceService, deviceAuthService),
                        "/app-api/ome/vision/voice")
                .setAllowedOriginPatterns("*");
    }

    @Bean
    public ServletServerContainerFactoryBean omeVisionWebSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(20 * 1024 * 1024);
        container.setMaxBinaryMessageBufferSize(2 * 1024 * 1024);
        container.setMaxSessionIdleTimeout(0L);
        return container;
    }

    @Bean
    public AuthorizeRequestsCustomizer omeVisionVoiceWebSocketAuthorizeRequestsCustomizer() {
        return new AuthorizeRequestsCustomizer() {
            @Override
            public void customize(AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry registry) {
                registry.requestMatchers(buildAppApi("/ome/vision/voice")).permitAll();
            }
        };
    }
}
