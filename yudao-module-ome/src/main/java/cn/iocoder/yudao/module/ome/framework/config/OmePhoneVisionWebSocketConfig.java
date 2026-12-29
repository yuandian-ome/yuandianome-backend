package cn.iocoder.yudao.module.ome.framework.config;

import cn.iocoder.yudao.framework.common.biz.system.oauth2.OAuth2TokenCommonApi;
import cn.iocoder.yudao.framework.security.config.AuthorizeRequestsCustomizer;
import cn.iocoder.yudao.module.ome.controller.app.vision.OmePhoneVisionStreamHandler;
import cn.iocoder.yudao.module.ome.service.vision.OmePhoneVisionStreamService;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
public class OmePhoneVisionWebSocketConfig implements WebSocketConfigurer {

    @Resource
    private OmePhoneVisionStreamService streamService;
    @Resource
    private OAuth2TokenCommonApi oauth2TokenCommonApi;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(new OmePhoneVisionStreamHandler(streamService, oauth2TokenCommonApi),
                        "/app-api/ome/phone-vision/ws")
                .setAllowedOriginPatterns("*");
    }

    @Bean
    public AuthorizeRequestsCustomizer omePhoneVisionWebSocketAuthorizeRequestsCustomizer() {
        return new AuthorizeRequestsCustomizer() {
            @Override
            public void customize(AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry registry) {
                registry.requestMatchers(buildAppApi("/ome/phone-vision/ws")).permitAll();
            }
        };
    }
}
