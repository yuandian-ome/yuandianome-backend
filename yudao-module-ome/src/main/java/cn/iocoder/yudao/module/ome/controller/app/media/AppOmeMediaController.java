package cn.iocoder.yudao.module.ome.controller.app.media;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaCallbackReqVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaReplayRespVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaUploadIntentReqVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaUploadIntentRespVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.media.OmeMediaAssetDO;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.media.OmeMediaAssetService;
import cn.iocoder.yudao.module.ome.service.media.OmeReplayVideoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.format.annotation.DateTimeFormat;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.DEVICE_INGEST_UNAUTHORIZED;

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
    private OmeProperties omeProperties;

    @GetMapping("/list")
    @Operation(summary = "获得当前用户可回看的媒体列表（每次开门拍摄的视频，支持时间筛选与分页）")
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
        List<AppOmeMediaReplayRespVO> result = new ArrayList<>();
        Set<Long> coveredSessions = new HashSet<>();
        // 1. 设备每次开门拍摄并上传到回看服务的完整 MP4
        for (AppOmeMediaReplayRespVO vo : replayVideoService.listForUser(userId, parsedHomeId)) {
            vo.setPlayUrl(backendBase + "/app-api/ome/media/replay/" + vo.getVideoId() + "/stream");
            if (vo.getSessionId() != null) {
                coveredSessions.add(vo.getSessionId());
            }
            result.add(vo);
        }
        // 2. 旧的预签名直传事件片段（同一会话已有关门录像时不重复展示）
        for (OmeMediaAssetDO asset : mediaAssetService.getReplayList(userId, parsedHomeId)) {
            if (asset.getSessionId() != null && coveredSessions.contains(asset.getSessionId())) {
                continue;
            }
            result.add(toReplay(asset));
        }
        result.sort(Comparator.comparing(AppOmeMediaReplayRespVO::getCreateTime,
                Comparator.nullsLast(Comparator.<LocalDateTime>reverseOrder())));
        // 时间范围按开门时间筛选（起止日期均包含）
        if (startDate != null || endDate != null) {
            LocalDateTime from = startDate != null ? startDate.atStartOfDay() : null;
            LocalDateTime to = endDate != null ? endDate.plusDays(1).atStartOfDay() : null;
            result = result.stream()
                    .filter(vo -> {
                        LocalDateTime time = vo.getCreateTime();
                        if (time == null) {
                            return false;
                        }
                        return (from == null || !time.isBefore(from)) && (to == null || time.isBefore(to));
                    })
                    .collect(Collectors.toList());
        }
        // 分页：一次只返回 limit 条，点击更多时客户端按 offset 继续取
        if (limit != null && limit > 0) {
            int fromIndex = offset == null || offset < 0 ? 0 : Math.min(offset, result.size());
            int toIndex = Math.min(fromIndex + limit, result.size());
            result = new ArrayList<>(result.subList(fromIndex, toIndex));
        }
        return success(result);
    }

    private AppOmeMediaReplayRespVO toReplay(OmeMediaAssetDO asset) {
        AppOmeMediaReplayRespVO vo = new AppOmeMediaReplayRespVO();
        vo.setId(asset.getId());
        vo.setSessionId(asset.getSessionId());
        vo.setDeviceId(asset.getDeviceId());
        vo.setMediaType(asset.getMediaType());
        vo.setOssKey(asset.getOssKey());
        vo.setMime(asset.getMime());
        vo.setDurationMs(asset.getDurationMs());
        vo.setSize(asset.getSize());
        vo.setStatus(asset.getStatus());
        vo.setCreateTime(asset.getCreateTime());
        String originalName = StrUtil.blankToDefault(FileUtil.getName(asset.getOssKey()), "开门回看.mp4");
        vo.setOriginalName(originalName);
        // 统一通过业务后端的同源流式代理播放，避免真机访问独立回看端口时受限
        String backendBase = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        vo.setPlayUrl(backendBase + "/app-api/ome/media/stream/" + asset.getId());
        return vo;
    }

    @GetMapping("/stream/{id}")
    @Operation(summary = "回看视频流代理（支持 Range，需登录）")
    public void stream(@PathVariable("id") Long id,
                       @RequestHeader(value = "Range", required = false) String range,
                       HttpServletResponse response) throws Exception {
        try {
            mediaAssetService.validateReplayAccess(getLoginUserId(), id);
        } catch (Exception ex) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        proxyFromReplayService("/api/videos/local-" + id + "/play", range, response);
    }

    @GetMapping("/replay/{videoId}/stream")
    @Operation(summary = "开门录像回放代理（支持 Range，需登录）")
    public void replayStream(@PathVariable("videoId") String videoId,
                             @RequestHeader(value = "Range", required = false) String range,
                             HttpServletResponse response) throws Exception {
        boolean allowed = false;
        try {
            allowed = replayVideoService.validateAccess(getLoginUserId(), videoId);
        } catch (Exception ex) {
            allowed = false;
        }
        if (!allowed) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        proxyFromReplayService("/api/videos/" + videoId + "/play", range, response);
    }

    private void proxyFromReplayService(String replayPath, String range,
                                        HttpServletResponse response) throws Exception {
        String replayBaseUrl = StrUtil.removeSuffix(
                StrUtil.blankToDefault(omeProperties.getMedia().getReplayBaseUrl(), "http://127.0.0.1:3000"), "/");
        String target = replayBaseUrl + replayPath;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) URI.create(target).toURL().openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(15000);
            conn.setRequestMethod("GET");
            if (StrUtil.isNotBlank(range)) {
                conn.setRequestProperty("Range", range);
            }
            int status = conn.getResponseCode();
            response.setStatus(status);
            Set<String> headers = Set.of("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges");
            for (String name : headers) {
                String value = conn.getHeaderField(name);
                if (value != null) {
                    response.setHeader(name, value);
                }
            }
            if (status >= 400) {
                return;
            }
            try (InputStream in = conn.getInputStream(); OutputStream out = response.getOutputStream()) {
                byte[] buffer = new byte[64 * 1024];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    out.write(buffer, 0, len);
                }
                out.flush();
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    @GetMapping("/keyframe/{id}")
    @Operation(summary = "待确认物品抓拍图代理（需登录）")
    public void keyframe(@PathVariable("id") Long id, HttpServletResponse response) throws Exception {
        OmeMediaAssetDO asset;
        try {
            asset = mediaAssetService.validateKeyframeAccess(getLoginUserId(), id);
        } catch (Exception ex) {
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
        checkSecret(secret);
        return success(mediaAssetService.createUploadIntent(reqVO));
    }

    @PostMapping("/callback")
    @PermitAll
    @Operation(summary = "上传完成回调，按 session_id + checksum 幂等")
    public CommonResult<Boolean> callback(
            @RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
            @Valid @RequestBody AppOmeMediaCallbackReqVO reqVO) {
        checkSecret(secret);
        mediaAssetService.callback(reqVO);
        return success(true);
    }

    private void checkSecret(String secret) {
        if (secret == null || !secret.equals(omeProperties.getDevice().getIngestSecret())) {
            throw exception(DEVICE_INGEST_UNAUTHORIZED);
        }
    }
}
