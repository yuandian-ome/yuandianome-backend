package cn.iocoder.yudao.module.ome.controller.app.vision;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.biz.system.oauth2.OAuth2TokenCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.oauth2.dto.OAuth2AccessTokenCheckRespDTO;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ome.service.vision.OmePhoneVisionStreamService;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.Objects;

/**
 * 手机端实时视频流识别 WebSocket。
 *
 * URL: /app-api/ome/phone-vision/ws?token=...&tenant-id=1&homeId=...
 * 也支持 Authorization 请求头与 tenant-id 请求头。
 *
 * 入站 JSON:
 *   {"type":"frame","image":"<base64 JPEG>"}
 *   {"type":"finish"}
 *   {"type":"ping"}
 * 出站 JSON:
 *   ready / result / error / done / pong
 */
@Slf4j
public class OmePhoneVisionStreamHandler extends TextWebSocketHandler {

    private static final String ATTR = "omePhoneVisionStream";
    private final OmePhoneVisionStreamService streamService;
    private final OAuth2TokenCommonApi oauth2TokenCommonApi;
    private final Gson gson = new Gson();

    public OmePhoneVisionStreamHandler(OmePhoneVisionStreamService streamService,
                                       OAuth2TokenCommonApi oauth2TokenCommonApi) {
        this.streamService = streamService;
        this.oauth2TokenCommonApi = oauth2TokenCommonApi;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Map<String, String> qp = UriComponentsBuilder.fromUri(session.getUri()).build()
                .getQueryParams().toSingleValueMap();
        String token = qp.get("token");
        if (StrUtil.isBlank(token)) {
            String auth = session.getHandshakeHeaders().getFirst("Authorization");
            if (StrUtil.isNotBlank(auth) && auth.startsWith("Bearer ")) {
                token = auth.substring(7).trim();
            }
        }
        String tenantRaw = qp.get("tenant-id");
        if (StrUtil.isBlank(tenantRaw)) {
            tenantRaw = session.getHandshakeHeaders().getFirst("tenant-id");
        }
        if (StrUtil.isBlank(tenantRaw)) {
            tenantRaw = session.getHandshakeHeaders().getFirst("Tenant-Id");
        }
        Long tenantId = OmePhoneVisionStreamService.parseLong(tenantRaw);
        if (tenantId == null) tenantId = 1L;
        Long homeId = OmePhoneVisionStreamService.parseLong(qp.get("homeId"));
        if (StrUtil.isBlank(token)) {
            reject(session, "账号未登录");
            return;
        }
        try {
            TenantContextHolder.setTenantId(tenantId);
            OAuth2AccessTokenCheckRespDTO tokenInfo = oauth2TokenCommonApi.checkAccessToken(token);
            if (tokenInfo == null || tokenInfo.getUserId() == null
                    || !Objects.equals(tokenInfo.getUserType(), UserTypeEnum.MEMBER.getValue())) {
                reject(session, "账号未登录");
                return;
            }
            if (tokenInfo.getTenantId() != null) {
                tenantId = tokenInfo.getTenantId();
                TenantContextHolder.setTenantId(tenantId);
            }
            OmePhoneVisionStreamService.LiveStream live =
                    streamService.open(tenantId, tokenInfo.getUserId(), homeId, session);
            session.getAttributes().put(ATTR, live);
            JsonObject ready = new JsonObject();
            ready.addProperty("type", "ready");
            sendJson(session, ready.toString());
        } catch (Exception ex) {
            log.warn("[phoneVision.ws] open failed: {}", ex.getMessage());
            reject(session, "账号未登录或已过期");
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        OmePhoneVisionStreamService.LiveStream live =
                (OmePhoneVisionStreamService.LiveStream) session.getAttributes().get(ATTR);
        if (live == null) {
            sendError(session, "识别会话未建立");
            return;
        }
        live.touch();
        JsonObject msg;
        try {
            msg = JsonParser.parseString(message.getPayload()).getAsJsonObject();
        } catch (Exception ex) {
            sendError(session, "消息格式错误");
            return;
        }
        String type = msg.has("type") && !msg.get("type").isJsonNull()
                ? msg.get("type").getAsString() : "";
        try {
            TenantContextHolder.setTenantId(live.getTenantId());
            switch (type) {
                case "frame": {
                    String image = null;
                    if (msg.has("image") && !msg.get("image").isJsonNull()) {
                        image = msg.get("image").getAsString();
                    } else if (msg.has("data") && !msg.get("data").isJsonNull()) {
                        image = msg.get("data").getAsString();
                    }
                    if (StrUtil.isBlank(image)) {
                        sendError(session, "画面数据为空");
                        return;
                    }
                    live.submitFrame(image);
                    break;
                }
                case "finish":
                    live.finish();
                    session.close(CloseStatus.NORMAL);
                    break;
                case "ping": {
                    JsonObject pong = new JsonObject();
                    pong.addProperty("type", "pong");
                    sendJson(session, gson.toJson(pong));
                    break;
                }
                default:
                    sendError(session, "未知消息类型: " + type);
            }
        } catch (Exception ex) {
            log.warn("[phoneVision.ws] message {} failed: {}", type, ex.getMessage());
            sendError(session, "识别消息处理失败");
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        OmePhoneVisionStreamService.LiveStream live =
                (OmePhoneVisionStreamService.LiveStream) session.getAttributes().get(ATTR);
        if (live != null) live.close();
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        OmePhoneVisionStreamService.LiveStream live =
                (OmePhoneVisionStreamService.LiveStream) session.getAttributes().get(ATTR);
        if (live != null) live.close();
    }

    private void reject(WebSocketSession session, String reason) {
        sendError(session, reason);
        try {
            session.close(CloseStatus.POLICY_VIOLATION.withReason("rejected"));
        } catch (Exception ignored) {
        }
    }

    private void sendError(WebSocketSession session, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "error");
        o.addProperty("message", message);
        sendJson(session, o.toString());
    }

    private void sendJson(WebSocketSession session, String json) {
        try {
            synchronized (session) {
                if (session.isOpen()) session.sendMessage(new TextMessage(json));
            }
        } catch (Exception ignored) {
        }
    }
}
