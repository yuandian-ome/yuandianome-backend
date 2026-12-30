package cn.iocoder.yudao.module.ome.service.media;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.infra.controller.admin.file.vo.file.FilePresignedUrlRespVO;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaCallbackReqVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaUploadIntentReqVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaUploadIntentRespVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.media.OmeMediaAssetDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.media.OmeMediaAssetMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.session.OmeFridgeSessionMapper;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceService;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import cn.iocoder.yudao.module.ome.enums.OmeEventTopicConstants;
import cn.iocoder.yudao.module.ome.enums.OmeSessionStatusEnum;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.event.OmeDomainEventPublisher;
import cn.iocoder.yudao.module.ome.service.pipeline.OmeVisionPipelineService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.DEVICE_NOT_EXISTS;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.MEDIA_CHECKSUM_REQUIRED;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.MEDIA_DEVICE_MISMATCH;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.MEDIA_NOT_EXISTS;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.MEDIA_PRESIGN_FAILED;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.MEDIA_TYPE_UNSUPPORTED;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.SESSION_NOT_EXISTS;

@Service
@Validated
@Slf4j
public class OmeMediaAssetServiceImpl implements OmeMediaAssetService {

    private static final Set<String> ALLOWED_MEDIA_TYPES = Set.of("event_clip", "keyframe", "package_photo");

    @Resource
    private OmeFridgeSessionMapper sessionMapper;
    @Resource
    private OmeMediaAssetMapper mediaAssetMapper;
    @Resource
    private FileService fileService;
    @Resource
    private OmeProperties omeProperties;
    @Resource
    private OmeDomainEventPublisher eventPublisher;
    @Resource
    private OmeVisionPipelineService visionPipelineService;
    @Resource
    private OmeDeviceService deviceService;
    @Resource
    private OmeHomeService homeService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AppOmeMediaUploadIntentRespVO createUploadIntent(AppOmeMediaUploadIntentReqVO reqVO) {
        if (StrUtil.isBlank(reqVO.getChecksum())) {
            throw exception(MEDIA_CHECKSUM_REQUIRED);
        }
        OmeFridgeSessionDO session = sessionMapper.selectBySessionNo(reqVO.getSessionNo());
        if (session == null) {
            throw exception(SESSION_NOT_EXISTS);
        }
        if (!ALLOWED_MEDIA_TYPES.contains(reqVO.getMediaType())) {
            throw exception(MEDIA_TYPE_UNSUPPORTED);
        }
        validateDeviceSession(reqVO.getDeviceId(), session);
        OmeMediaAssetDO exists = mediaAssetMapper.selectBySessionIdAndChecksum(session.getId(), reqVO.getChecksum());
        if (exists != null) {
            return toResp(exists, exists.getOssKey(), exists.getOssKey());
        }
        String filename = StrUtil.blankToDefault(reqVO.getFilename(), reqVO.getChecksum());
        String directory = omeProperties.getMedia().getRawPrefix() + "/" + reqVO.getDeviceId() + "/" + session.getSessionNo();
        FilePresignedUrlRespVO presign;
        try {
            presign = fileService.presignPutUrl(filename, directory);
        } catch (Exception ex) {
            log.error("[createUploadIntent][sessionNo({}) 预签名失败]", reqVO.getSessionNo(), ex);
            throw exception(MEDIA_PRESIGN_FAILED);
        }
        if (presign == null || StrUtil.isBlank(presign.getUploadUrl())) {
            throw exception(MEDIA_PRESIGN_FAILED);
        }
        String ossKey = StrUtil.blankToDefault(presign.getPath(), directory + "/" + filename);
        String uploadUrl = presign.getUploadUrl();
        String visitUrl = StrUtil.blankToDefault(presign.getUrl(), uploadUrl);
        OmeMediaAssetDO asset = OmeMediaAssetDO.builder()
                .sessionId(session.getId())
                .deviceId(reqVO.getDeviceId())
                .mediaType(reqVO.getMediaType())
                .ossKey(ossKey)
                .mime(reqVO.getMime())
                .durationMs(reqVO.getDurationMs())
                .size(reqVO.getSize())
                .checksum(reqVO.getChecksum())
                .status("intent")
                .expiresAt(LocalDateTime.now().plusSeconds(omeProperties.getMedia().getPresignExpireSeconds()))
                .build();
        mediaAssetMapper.insert(asset);
        OmeFridgeSessionDO update = new OmeFridgeSessionDO();
        update.setId(session.getId());
        update.setStatus(OmeSessionStatusEnum.UPLOADING.getStatus());
        sessionMapper.updateById(update);
        return toResp(asset, uploadUrl, visitUrl);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void callback(AppOmeMediaCallbackReqVO reqVO) {
        OmeFridgeSessionDO session = sessionMapper.selectBySessionNo(reqVO.getSessionNo());
        if (session == null) {
            throw exception(SESSION_NOT_EXISTS);
        }
        validateDeviceSession(reqVO.getDeviceId(), session);
        OmeMediaAssetDO asset = mediaAssetMapper.selectBySessionIdAndChecksum(session.getId(), reqVO.getChecksum());
        if (asset == null) {
            throw exception(MEDIA_NOT_EXISTS);
        }
        if (!Objects.equals(asset.getDeviceId(), reqVO.getDeviceId())) {
            throw exception(MEDIA_DEVICE_MISMATCH);
        }
        if (!"uploaded".equals(asset.getStatus())) {
            OmeMediaAssetDO update = new OmeMediaAssetDO();
            update.setId(asset.getId());
            update.setStatus("uploaded");
            mediaAssetMapper.updateById(update);
            eventPublisher.publish(OmeEventTopicConstants.MEDIA_UPLOADED, session.getSessionNo() + ":" + reqVO.getChecksum(), Map.of(
                    "sessionId", session.getId(),
                    "ossKey", asset.getOssKey(),
                    "checksum", reqVO.getChecksum()
            ));
        }
        if (session.getClosedAt() != null) {
            visionPipelineService.processSession(session.getId());
        }
    }

    @Override
    public List<OmeMediaAssetDO> getReplayList(Long userId, Long homeId) {
        List<OmeDeviceDO> devices = deviceService.getDeviceListByUserId(userId);
        if (homeId != null) {
            homeService.validateHomeAccess(userId, homeId);
            devices = devices.stream().filter(device -> homeId.equals(device.getHomeId())).toList();
        }
        if (devices.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> deviceIds = devices.stream().map(OmeDeviceDO::getId).collect(Collectors.toList());
        if (devices.isEmpty()) return Collections.emptyList();
        return mediaAssetMapper.selectList(new cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX<OmeMediaAssetDO>()
                .in(OmeMediaAssetDO::getDeviceId, deviceIds)
                .eq(OmeMediaAssetDO::getMediaType, "event_clip")
                .eq(OmeMediaAssetDO::getStatus, "uploaded")
                .orderByDesc(OmeMediaAssetDO::getId));
    }

    @Override
    public OmeMediaAssetDO validateReplayAccess(Long userId, Long assetId) {
        OmeMediaAssetDO asset = validateMediaAccess(userId, assetId, "event_clip");
        if (!"uploaded".equals(asset.getStatus())) {
            throw exception(MEDIA_NOT_EXISTS);
        }
        return asset;
    }

    @Override
    public OmeMediaAssetDO validateKeyframeAccess(Long userId, Long assetId) {
        return validateMediaAccess(userId, assetId, "keyframe");
    }

    @Override
    public List<OmeMediaAssetDO> getVisionFrames(Long sessionId) {
        return mediaAssetMapper.selectVisionFramesBySessionId(sessionId);
    }

    /**
     * 上传意图与完成回调必须由会话所属设备发起，且设备仍为已绑定状态。
     */
    private void validateDeviceSession(Long deviceId, OmeFridgeSessionDO session) {
        if (deviceId == null || !Objects.equals(session.getDeviceId(), deviceId)) {
            throw exception(MEDIA_DEVICE_MISMATCH);
        }
        OmeDeviceDO device = deviceService.getDevice(deviceId);
        if (device == null || !"bound".equals(device.getStatus())) {
            throw exception(DEVICE_NOT_EXISTS);
        }
        if (session.getHomeId() != null && !Objects.equals(session.getHomeId(), device.getHomeId())) {
            throw exception(MEDIA_DEVICE_MISMATCH);
        }
    }

    private OmeMediaAssetDO validateMediaAccess(Long userId, Long assetId, String mediaType) {
        OmeMediaAssetDO asset = mediaAssetMapper.selectById(assetId);
        if (asset == null || !mediaType.equals(asset.getMediaType())) {
            throw exception(MEDIA_NOT_EXISTS);
        }
        List<OmeDeviceDO> devices = deviceService.getDeviceListByUserId(userId);
        boolean owned = devices.stream().anyMatch(device -> device.getId().equals(asset.getDeviceId()));
        if (!owned) {
            throw exception(MEDIA_NOT_EXISTS);
        }
        return asset;
    }

    private AppOmeMediaUploadIntentRespVO toResp(OmeMediaAssetDO asset, String uploadUrl, String visitUrl) {
        AppOmeMediaUploadIntentRespVO respVO = new AppOmeMediaUploadIntentRespVO();
        respVO.setAssetId(asset.getId());
        respVO.setOssKey(asset.getOssKey());
        respVO.setUploadUrl(uploadUrl);
        respVO.setVisitUrl(visitUrl);
        respVO.setExpireSeconds(omeProperties.getMedia().getPresignExpireSeconds());
        return respVO;
    }

    @Override
    public List<OmeMediaAssetDO> getReplayList(Long userId, Long homeId, int offset, int limit) {
        List<OmeDeviceDO> devices = deviceService.getDeviceListByUserId(userId);
        if (homeId != null) {
            homeService.validateHomeAccess(userId, homeId);
            devices = devices.stream().filter(device -> homeId.equals(device.getHomeId())).toList();
        }
        if (devices.isEmpty()) return Collections.emptyList();
        List<Long> deviceIds = devices.stream().map(OmeDeviceDO::getId).collect(Collectors.toList());
        return mediaAssetMapper.selectList(new cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX<OmeMediaAssetDO>()
                .in(OmeMediaAssetDO::getDeviceId, deviceIds)
                .eq(OmeMediaAssetDO::getMediaType, "event_clip")
                .eq(OmeMediaAssetDO::getStatus, "uploaded")
                .orderByDesc(OmeMediaAssetDO::getCreateTime)
                .orderByDesc(OmeMediaAssetDO::getId)
                .last("LIMIT " + Math.max(1, Math.min(limit, 200)) + " OFFSET " + Math.max(0, offset)));
    }
}
