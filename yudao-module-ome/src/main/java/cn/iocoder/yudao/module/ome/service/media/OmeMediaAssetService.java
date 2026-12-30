package cn.iocoder.yudao.module.ome.service.media;

import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaCallbackReqVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaUploadIntentReqVO;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaUploadIntentRespVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.media.OmeMediaAssetDO;

import java.util.List;

public interface OmeMediaAssetService {

    AppOmeMediaUploadIntentRespVO createUploadIntent(AppOmeMediaUploadIntentReqVO reqVO);

    void callback(AppOmeMediaCallbackReqVO reqVO);

    List<OmeMediaAssetDO> getReplayList(Long userId, Long homeId);

    List<OmeMediaAssetDO> getReplayList(Long userId, Long homeId, int offset, int limit);

    /**
     * 校验当前用户是否有权播放指定回看视频
     */
    OmeMediaAssetDO validateReplayAccess(Long userId, Long assetId);

    /**
     * 校验当前用户是否有权查看指定关键帧抓拍图
     */
    OmeMediaAssetDO validateKeyframeAccess(Long userId, Long assetId);

    /**
     * 查询一个会话中由服务端抽帧并保存的 5 张图片资产（按 frame_index / id 顺序）。
     */
    List<OmeMediaAssetDO> getVisionFrames(Long sessionId);
}
