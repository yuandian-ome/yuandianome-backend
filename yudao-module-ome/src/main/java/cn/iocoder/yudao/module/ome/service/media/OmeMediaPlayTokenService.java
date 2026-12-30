package cn.iocoder.yudao.module.ome.service.media;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 媒体播放/图片短时效票据签名。
 *
 * 小程序里的 video / image 组件无法设置 Authorization 请求头，过去只能把登录 access token
 * 拼进 URL，导致 token 落入 Nginx/代理访问日志。这里改为签发只对单个资源、30 分钟有效的
 * HMAC 票据，URL 中不再出现登录 token。
 */
@Service
@Slf4j
public class OmeMediaPlayTokenService {

    public static final String KIND_ASSET = "a";
    public static final String KIND_VIDEO = "v";
    public static final String KIND_KEYFRAME = "k";

    private static final long PLAY_TOKEN_TTL_MS = 30 * 60 * 1000L;

    @Resource
    private OmeProperties omeProperties;

    private volatile byte[] playTokenKey;

    public record PlayTokenClaim(String kind, String target, Long userId, Long tenantId, long expiresAt) {}

    public String sign(String kind, String target, Long userId) {
        long tenantId = TenantContextHolder.getTenantId() != null ? TenantContextHolder.getTenantId() : 1L;
        long expiresAt = System.currentTimeMillis() + PLAY_TOKEN_TTL_MS;
        String payload = kind + ":" + target + ":" + userId + ":" + tenantId + ":" + expiresAt;
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return encodedPayload + "." + hmacBase64Url(encodedPayload);
    }

    public PlayTokenClaim verify(String playToken) {
        if (StrUtil.isBlank(playToken)) return null;
        int dot = playToken.indexOf('.');
        if (dot <= 0 || dot != playToken.lastIndexOf('.')) return null;
        String encodedPayload = playToken.substring(0, dot);
        String signature = playToken.substring(dot + 1);
        String expected = hmacBase64Url(encodedPayload);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        try {
            String payload = new String(Base64.getUrlDecoder().decode(encodedPayload), StandardCharsets.UTF_8);
            String[] parts = payload.split(":", -1);
            if (parts.length != 5) return null;
            long expiresAt = Long.parseLong(parts[4]);
            if (expiresAt < System.currentTimeMillis()) return null;
            return new PlayTokenClaim(parts[0], parts[1], Long.valueOf(parts[2]), Long.valueOf(parts[3]), expiresAt);
        } catch (Exception ex) {
            return null;
        }
    }

    private String hmacBase64Url(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(resolvePlayTokenKey(), "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("play token sign failed", ex);
        }
    }

    private byte[] resolvePlayTokenKey() {
        byte[] key = playTokenKey;
        if (key != null) return key;
        synchronized (this) {
            if (playTokenKey != null) return playTokenKey;
            OmeProperties.Media media = omeProperties.getMedia();
            String secret = StrUtil.blankToDefault(media.getPlayTokenSecret(),
                    StrUtil.blankToDefault(media.getReplayServiceSecret(),
                            StrUtil.blankToDefault(omeProperties.getDevice().getIngestSecret(), "")));
            try {
                if (StrUtil.isBlank(secret)) {
                    log.warn("[media] 未配置 play-token/replay-service/ingest secret，回退为临时随机播放签名密钥");
                    key = new byte[32];
                    new SecureRandom().nextBytes(key);
                } else {
                    key = MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Exception ex) {
                throw new IllegalStateException("init play token key failed", ex);
            }
            playTokenKey = key;
            return key;
        }
    }
}
