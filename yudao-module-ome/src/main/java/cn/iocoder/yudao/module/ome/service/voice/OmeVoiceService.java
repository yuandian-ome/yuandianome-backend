package cn.iocoder.yudao.module.ome.service.voice;

import cn.iocoder.yudao.module.ome.controller.app.voice.vo.AppOmeVoiceTextReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.voice.OmeVoiceInteractionDO;

import java.util.List;

public interface OmeVoiceService {

    OmeVoiceInteractionDO handleText(Long userId, AppOmeVoiceTextReqVO reqVO);

    /** 用户主动询问记录（按账号隔离，最近 N 条；homeId 非空时仅返回该家庭相关对话） */
    List<OmeVoiceInteractionDO> listInteractions(Long userId, Long homeId, Integer limit);
}
