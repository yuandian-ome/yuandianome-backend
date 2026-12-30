package cn.iocoder.yudao.module.ome.controller.app.media;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaCallbackReqVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaReplayPageRespVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaReplayRespVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaUploadIntentReqVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaUploadIntentRespVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.media.OmeMediaAssetDO;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceAuthService;
import cn.iocoder.yudao.module.ome.service.media.OmeMediaAssetService;
import cn.iocoder.yudao.module.ome.service.media.OmeMediaPlayTokenService;
import cn.iocoder.yudao.module.ome.service.media.OmeMediaReplayService;
import cn.iocoder.yudao.module.ome.service.media.OmeReplayVideoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import org.springframework.format.annotation.DateTimeFormat;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

@Tag(name = "设备 - 媒体直传")
@RestController
@RequestMapping("/ome/media")
@Validated
public class AppOmeMediaController {

    @Resource
    private OmeMediaAssetService mediaAssetService;
    @Resource
    private OmeReplayVideoService replayVideoService;
    @Resource
    private OmeMediaPlayTokenService playTokenService;
    @Resource
    private OmeMediaReplayService mediaReplayService;
    @Resource
    private OmeProperties omeProperties;
    @Resource
    private OmeDeviceAuthService deviceAuthService;

    @GetMapping("/list")
    @Operation(summary = "获得当前用户可回看的媒体列表（兼容旧版 offset/limit，内部使用游标分页）")
    public CommonResult<List<AppOmeMediaReplayRespVO>> getReplayList(
            @RequestParam(value = "homeId", required = false) String homeId,
            @RequestParam(value = "startDate", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(value = "endDate", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(value = "offset", required = false) Integer offset,
            @RequestParam(value = "limit", required = false) Integer limit) {
        Long parsedHomeId = StrUtil.isNumeric(homeId) ? Long.valueOf(homeId) : null;
        Long userId = getLoginUserId();
        String backendBase = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        LocalDateTime from = startDate != null ? startDate.atStartOfDay() : null;
        LocalDateTime to = endDate != null ? endDate.plusDays(1).atStartOfDay() : null;
        return success(mediaReplayService.listOffset(userId, parsedHomeId, from, to,
                offset == null ? 0 : offset, limit == null ? 20 : limit, backendBase));
    }

    @GetMapping("/list-page")
    @Operation(summary = "获得当前用户可回看的媒体分页（keyset 游标，避免翻页漂移与扫描上限）")
    public CommonResult<AppOmeMediaReplayPageRespVO> getReplayPage(
            @RequestParam(value = "homeId", required = false) String homeId,
            @RequestParam(value = "startDate", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(value = "endDate", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "limit", required = false) Integer limit) {
        Long parsedHomeId = StrUtil.isNumeric(homeId) ? Long.valueOf(homeId) : null;
        Long userId = getLoginUserId();
        String backendBase = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        LocalDateTime from = startDate != null ? startDate.atStartOfDay() : null;
        LocalDateTime to = endDate != null ? endDate.plusDays(1).atStartOfDay() : null;
        OmeMediaReplayService.ReplayPage page = mediaReplayService.listPage(userId, parsedHomeId, from, to,
                cursor, limit == null ? 20 : limit, backendBase);
        AppOmeMediaReplayPageRespVO respVO = new AppOmeMediaReplayPageRespVO();
        respVO.setItems(page.items());
        respVO.setNextCursor(page.nextCursor());
        respVO.setHasMore(page.hasMore());
        return success(respVO);
    }

    @GetMapping("/stream/{id}")
    @PermitAll
    @Operation(summary = "回看视频流代理（支持 Range，登录或短时效播放票据）")
    public ResponseEntity<StreamingResponseBody> stream(
            @PathVariable("id") Long id,
            @RequestParam(value = "playToken", required = false) String playToken,
            @RequestHeader(value = "Range", required = false) String range) throws Exception {
        if (!authorizeAssetStream(id, playToken)) {
            return ResponseEntity.notFound().build();
        }
        return proxyFromReplayService("/api/videos/local-" + id + "/play", range);
    }

    @GetMapping("/replay/{videoId}/stream")
    @PermitAll
    @Operation(summary = "开门录像回放代理（支持 Range，登录或短时效播放票据）")
    public ResponseEntity<StreamingResponseBody> replayStream(
            @PathVariable("videoId") String videoId,
            @RequestParam(value = "playToken", required = false) String playToken,
            @RequestHeader(value = "Range", required = false) String range) throws Exception {
        if (!authorizeVideoStream(videoId, playToken)) {
            return ResponseEntity.notFound().build();
        }
        return proxyFromReplayService("/api/videos/" + videoId + "/play", range);
    }

    private boolean authorizeAssetStream(Long id, String playToken) {
        Long loginUserId = getLoginUserId();
        if (loginUserId != null) {
            try {
                mediaAssetService.validateReplayAccess(loginUserId, id);
                return true;
            } catch (Exception ex) {
                return false;
            }
        }
        OmeMediaPlayTokenService.PlayTokenClaim claim = playTokenService.verify(playToken);
        if (claim == null || !OmeMediaPlayTokenService.KIND_ASSET.equals(claim.kind())
                || !String.valueOf(id).equals(claim.target())) {
            return false;
        }
        return withPlayTokenTenant(claim, () -> {
            try {
                mediaAssetService.validateReplayAccess(claim.userId(), id);
                return true;
            } catch (Exception ex) {
                return false;
            }
        });
    }

    private boolean authorizeVideoStream(String videoId, String playToken) {
        Long loginUserId = getLoginUserId();
        if (loginUserId != null) {
            try {
                return replayVideoService.validateAccess(loginUserId, videoId);
            } catch (Exception ex) {
                return false;
            }
        }
        OmeMediaPlayTokenService.PlayTokenClaim claim = playTokenService.verify(playToken);
        if (claim == null || !OmeMediaPlayTokenService.KIND_VIDEO.equals(claim.kind())
                || !videoId.equals(claim.target())) {
            return false;
        }
        return withPlayTokenTenant(claim, () -> {
            try {
                return replayVideoService.validateAccess(claim.userId(), videoId);
            } catch (Exception ex) {
                return false;
            }
        });
    }

    private OmeMediaAssetDO authorizeKeyframe(Long id, String playToken) {
        Long loginUserId = getLoginUserId();
        if (loginUserId != null) {
            try {
                return mediaAssetService.validateKeyframeAccess(loginUserId, id);
            } catch (Exception ex) {
                return null;
            }
        }
        OmeMediaPlayTokenService.PlayTokenClaim claim = playTokenService.verify(playToken);
        if (claim == null || !OmeMediaPlayTokenService.KIND_KEYFRAME.equals(claim.kind())
                || !String.valueOf(id).equals(claim.target())) {
            return null;
        }
        return withPlayTokenTenant(claim, () -> {
            try {
                return mediaAssetService.validateKeyframeAccess(claim.userId(), id);
            } catch (Exception ex) {
                return null;
            }
        });
    }

    /**
     * 媒体流地址由小程序原生 video/image 直接加载，无法携带租户请求头；
     * 使用播放票据中的租户编号恢复租户上下文，并临时关闭租户忽略，保证查询仍按租户隔离。
     */
    private <T> T withPlayTokenTenant(OmeMediaPlayTokenService.PlayTokenClaim claim,
                                      java.util.function.Supplier<T> action) {
        Long previousTenant = TenantContextHolder.getTenantId();
        boolean previousIgnore = TenantContextHolder.isIgnore();
        TenantContextHolder.setTenantId(claim.tenantId());
        TenantContextHolder.setIgnore(false);
        try {
            return action.get();
        } finally {
            if (previousTenant != null) {
                TenantContextHolder.setTenantId(previousTenant);
            } else {
                TenantContextHolder.clear();
            }
            TenantContextHolder.setIgnore(previousIgnore);
        }
    }

    private ResponseEntity<StreamingResponseBody> proxyFromReplayService(String replayPath, String range)
            throws Exception {
        String replayBaseUrl = StrUtil.removeSuffix(
                StrUtil.blankToDefault(omeProperties.getMedia().getReplayBaseUrl(), "http://127.0.0.1:3000"), "/");
        HttpURLConnection conn = (HttpURLConnection) URI.create(replayBaseUrl + replayPath).toURL().openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(15000);
        conn.setRequestMethod("GET");
        if (StrUtil.isNotBlank(omeProperties.getMedia().getReplayServiceSecret())) {
            conn.setRequestProperty("X-Ome-Replay-Secret", omeProperties.getMedia().getReplayServiceSecret());
        }
        if (StrUtil.isNotBlank(range)) conn.setRequestProperty("Range", range);
        int status = conn.getResponseCode();
        HttpHeaders headers = new HttpHeaders();
        for (String name : List.of("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges",
                "ETag", "Last-Modified", "Cache-Control", "Content-Disposition")) {
            String value = conn.getHeaderField(name);
            if (value != null) headers.add(name, value);
        }
        if (status >= 400) {
            conn.disconnect();
            return ResponseEntity.status(status).headers(headers).build();
        }
        StreamingResponseBody body = output -> {
            try (InputStream in = conn.getInputStream(); OutputStream out = output) {
                byte[] buffer = new byte[64 * 1024];
                int len;
                while ((len = in.read(buffer)) != -1) out.write(buffer, 0, len);
                out.flush();
            } finally {
                conn.disconnect();
            }
        };
        return ResponseEntity.status(status).headers(headers).body(body);
    }

    @GetMapping("/keyframe/{id}")
    @PermitAll
    @Operation(summary = "待确认物品抓拍图代理（登录或短时效播放票据）")
    public void keyframe(@PathVariable("id") Long id,
                         @RequestParam(value = "playToken", required = false) String playToken,
                         HttpServletResponse response) throws Exception {
        OmeMediaAssetDO asset = authorizeKeyframe(id, playToken);
        if (asset == null) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        String replayBaseUrl = StrUtil.removeSuffix(
                StrUtil.blankToDefault(omeProperties.getMedia().getReplayBaseUrl(), "http://127.0.0.1:3000"), "/");
        String target = replayBaseUrl + "/api/keyframes/local-" + asset.getId() + ".jpg";
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) URI.create(target).toURL().openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(15000);
            conn.setRequestMethod("GET");
            if (StrUtil.isNotBlank(omeProperties.getMedia().getReplayServiceSecret())) {
                conn.setRequestProperty("X-Ome-Replay-Secret", omeProperties.getMedia().getReplayServiceSecret());
            }
            int status = conn.getResponseCode();
            if (status >= 400) {
                response.setStatus(404);
                return;
            }
            response.setStatus(200);
            response.setContentType(StrUtil.blankToDefault(asset.getMime(), "image/jpeg"));
            try (InputStream in = conn.getInputStream(); OutputStream out = response.getOutputStream()) {
                in.transferTo(out);
                out.flush();
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    @PostMapping("/upload-intent")
    @PermitAll
    @Operation(summary = "申请短时效预签名上传，媒体不经过业务网关")
    public CommonResult<AppOmeMediaUploadIntentRespVO> uploadIntent(
            @RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
            @Valid @RequestBody AppOmeMediaUploadIntentReqVO reqVO) {
        deviceAuthService.checkDeviceSecretById(reqVO.getDeviceId(), secret);
        return success(mediaAssetService.createUploadIntent(reqVO));
    }

    @PostMapping("/callback")
    @PermitAll
    @Operation(summary = "上传完成回调，按 session_id + checksum 幂等")
    public CommonResult<Boolean> callback(
            @RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
            @Valid @RequestBody AppOmeMediaCallbackReqVO reqVO) {
        deviceAuthService.checkDeviceSecretById(reqVO.getDeviceId(), secret);
        mediaAssetService.callback(reqVO);
        return success(true);
    }
}
