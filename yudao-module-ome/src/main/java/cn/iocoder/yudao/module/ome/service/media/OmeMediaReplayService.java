package cn.iocoder.yudao.module.ome.service.media;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaReplayRespVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.media.OmeMediaAssetDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.media.OmeMediaAssetMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.session.OmeFridgeSessionMapper;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceService;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 回看列表统一分页：以开门会话 opened_at + id 作为 keyset 游标，
 * 同时合并独立回看服务视频与旧直传对象存储资产，避免 offset 漂移和 2000 条扫描上限。
 */
@Service
@Slf4j
public class OmeMediaReplayService {

    private static final int MAX_PAGE_SIZE = 200;
    private static final int SESSION_BATCH_MIN = 50;
    private static final int SESSION_BATCH_MAX = 200;

    @Resource
    private OmeDeviceService deviceService;
    @Resource
    private OmeHomeService homeService;
    @Resource
    private OmeFridgeSessionMapper sessionMapper;
    @Resource
    private OmeMediaAssetMapper mediaAssetMapper;
    @Resource
    private OmeReplayVideoService replayVideoService;
    @Resource
    private OmeMediaPlayTokenService playTokenService;

    public record ReplayPage(List<AppOmeMediaReplayRespVO> items, String nextCursor, boolean hasMore) {}

    private record Cursor(LocalDateTime openedAt, Long id) {}

    public ReplayPage listPage(Long userId, Long homeId, LocalDateTime from, LocalDateTime to,
                               String cursor, int limit, String backendBase) {
        int pageLimit = Math.min(MAX_PAGE_SIZE, Math.max(1, limit));
        List<Long> deviceIds = resolveDeviceIds(userId, homeId);
        if (deviceIds.isEmpty()) {
            return new ReplayPage(Collections.emptyList(), null, false);
        }
        Cursor decoded = decodeCursor(cursor);
        LocalDateTime cursorOpenedAt = decoded == null ? null : decoded.openedAt();
        Long cursorId = decoded == null ? null : decoded.id();
        int batchSize = Math.min(SESSION_BATCH_MAX, Math.max(SESSION_BATCH_MIN, pageLimit * 4));

        List<AppOmeMediaReplayRespVO> items = new ArrayList<>(pageLimit);
        OmeFridgeSessionDO lastReturned = null;
        boolean hasMore = false;
        while (items.size() <= pageLimit) {
            List<OmeFridgeSessionDO> sessions = sessionMapper.selectReplaySessions(
                    deviceIds, from, to, cursorOpenedAt, cursorId, batchSize);
            if (sessions.isEmpty()) {
                break;
            }
            List<String> sessionNos = new ArrayList<>();
            List<Long> sessionIds = new ArrayList<>();
            for (OmeFridgeSessionDO session : sessions) {
                if (StrUtil.isNotBlank(session.getSessionNo())) {
                    sessionNos.add(session.getSessionNo());
                }
                if (session.getId() != null) {
                    sessionIds.add(session.getId());
                }
            }
            Map<String, Map<String, Object>> videos = replayVideoService.fetchVideosBySessionNos(sessionNos);
            Map<Long, OmeMediaAssetDO> assets = selectAssets(sessionIds, deviceIds);

            for (OmeFridgeSessionDO session : sessions) {
                AppOmeMediaReplayRespVO vo = buildItem(session, videos, assets, userId, backendBase);
                if (vo == null) {
                    continue;
                }
                if (items.size() == pageLimit) {
                    hasMore = true;
                    break;
                }
                items.add(vo);
                lastReturned = session;
            }
            if (hasMore) {
                break;
            }
            OmeFridgeSessionDO last = sessions.get(sessions.size() - 1);
            if (last.getOpenedAt() == null || last.getId() == null) {
                // 数据异常时避免游标不前进导致死循环
                break;
            }
            cursorOpenedAt = last.getOpenedAt();
            cursorId = last.getId();
            if (sessions.size() < batchSize) {
                break;
            }
        }
        if (items.isEmpty()) {
            return new ReplayPage(Collections.emptyList(), null, false);
        }
        String nextCursor = hasMore && lastReturned != null ? encodeCursor(lastReturned) : null;
        return new ReplayPage(items, nextCursor, hasMore);
    }

    /**
     * 兼容旧版小程序的 offset/limit 接口；内部基于游标逐页取数，不再有 2000 条截断上限。
     */
    public List<AppOmeMediaReplayRespVO> listOffset(Long userId, Long homeId, LocalDateTime from, LocalDateTime to,
                                                     int offset, int limit, String backendBase) {
        int needSkip = Math.max(0, offset);
        int needTake = Math.min(MAX_PAGE_SIZE, Math.max(1, limit));
        if (needTake <= 0) {
            return Collections.emptyList();
        }
        List<AppOmeMediaReplayRespVO> result = new ArrayList<>(needTake);
        String cursor = null;
        while (needTake > 0) {
            int pageSize = Math.min(MAX_PAGE_SIZE, Math.max(SESSION_BATCH_MIN, needSkip + needTake));
            ReplayPage page = listPage(userId, homeId, from, to, cursor, pageSize, backendBase);
            List<AppOmeMediaReplayRespVO> pageItems = page.items();
            int index = 0;
            if (needSkip > 0 && !pageItems.isEmpty()) {
                int skipNow = Math.min(needSkip, pageItems.size());
                needSkip -= skipNow;
                index = skipNow;
            }
            for (; index < pageItems.size() && needTake > 0; index++) {
                result.add(pageItems.get(index));
                needTake--;
            }
            if (!page.hasMore() || page.nextCursor() == null) {
                break;
            }
            cursor = page.nextCursor();
        }
        return result;
    }

    private List<Long> resolveDeviceIds(Long userId, Long homeId) {
        List<OmeDeviceDO> devices = deviceService.getDeviceListByUserId(userId);
        if (homeId != null) {
            homeService.validateHomeAccess(userId, homeId);
            devices = devices.stream().filter(device -> homeId.equals(device.getHomeId())).toList();
        }
        return devices.stream()
                .map(OmeDeviceDO::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private Map<Long, OmeMediaAssetDO> selectAssets(List<Long> sessionIds, List<Long> deviceIds) {
        if (sessionIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<OmeMediaAssetDO> list = mediaAssetMapper.selectUploadedEventClipsBySessionIds(sessionIds, deviceIds);
        Map<Long, OmeMediaAssetDO> result = new HashMap<>();
        for (OmeMediaAssetDO asset : list) {
            if (asset.getSessionId() != null) {
                result.putIfAbsent(asset.getSessionId(), asset);
            }
        }
        return result;
    }

    private AppOmeMediaReplayRespVO buildItem(OmeFridgeSessionDO session,
                                             Map<String, Map<String, Object>> videos,
                                             Map<Long, OmeMediaAssetDO> assets,
                                             Long userId, String backendBase) {
        Map<String, Object> video = StrUtil.isBlank(session.getSessionNo())
                ? null : videos.get(session.getSessionNo());
        if (video != null) {
            AppOmeMediaReplayRespVO vo = replayVideoService.toReplayVO(video, session);
            String token = playTokenService.sign(OmeMediaPlayTokenService.KIND_VIDEO,
                    StrUtil.nullToEmpty(vo.getVideoId()), userId);
            vo.setPlayUrl(backendBase + "/app-api/ome/media/replay/" + vo.getVideoId()
                    + "/stream?playToken=" + token);
            return vo;
        }
        OmeMediaAssetDO asset = session.getId() == null ? null : assets.get(session.getId());
        if (asset == null) {
            return null;
        }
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
        vo.setCreateTime(session.getOpenedAt() != null ? session.getOpenedAt() : asset.getCreateTime());
        vo.setOriginalName(StrUtil.blankToDefault(FileUtil.getName(asset.getOssKey()), "开门回看.mp4"));
        // 统一通过业务后端的同源流式代理播放；URL 中只带短时效播放票据，不暴露登录 token
        String token = playTokenService.sign(OmeMediaPlayTokenService.KIND_ASSET,
                String.valueOf(asset.getId()), userId);
        vo.setPlayUrl(backendBase + "/app-api/ome/media/stream/" + asset.getId()
                + "?playToken=" + token);
        return vo;
    }

    private static String encodeCursor(OmeFridgeSessionDO session) {
        String raw = (session.getOpenedAt() == null ? "" : session.getOpenedAt().toString())
                + "|" + session.getId();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static Cursor decodeCursor(String cursor) {
        if (StrUtil.isBlank(cursor)) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8);
            int split = raw.lastIndexOf('|');
            if (split <= 0 || split == raw.length() - 1) {
                return null;
            }
            LocalDateTime openedAt = LocalDateTime.parse(raw.substring(0, split));
            Long id = Long.valueOf(raw.substring(split + 1));
            return new Cursor(openedAt, id);
        } catch (Exception ex) {
            return null;
        }
    }
}
