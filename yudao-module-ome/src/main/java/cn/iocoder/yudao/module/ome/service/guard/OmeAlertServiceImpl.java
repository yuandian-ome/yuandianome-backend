package cn.iocoder.yudao.module.ome.service.guard;

import cn.hutool.core.util.IdUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ome.dal.dataobject.guard.OmeAlertEventDO;
import cn.iocoder.yudao.module.ome.dal.mysql.guard.OmeAlertEventMapper;
import cn.iocoder.yudao.module.ome.service.admin.OmeOpsSettingService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceSettingService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class OmeAlertServiceImpl implements OmeAlertService {

    @Resource
    private OmeAlertEventMapper alertEventMapper;
    @Resource
    private OmeOpsSettingService opsSettingService;
    @Resource
    private OmeDeviceSettingService deviceSettingService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OmeAlertEventDO raiseAlert(Long homeId, Long deviceId, String type, String severity,
                                      String detail, Map<String, Object> payload) {
        // 设备设置中的「提醒」开关：关掉对应提醒后不再对这台设备生成告警
        if (deviceId != null && !deviceSettingService.isAlertEnabled(deviceId, type)) {
            return null;
        }
        List<OmeAlertEventDO> existing = alertEventMapper.selectOpenByDeviceIdAndType(deviceId, type);
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        // 夜间静音需同时满足运营总开关与设备端「夜间静音」设置
        boolean nightQuiet = deviceId != null
                ? deviceSettingService.isNightQuietActive(deviceId)
                : opsSettingService.isNightQuietActive();
        boolean broadcastAllowed = deviceId == null
                || deviceSettingService.isBroadcastAllowed(deviceId, type, "critical".equals(severity));
        Map<String, Object> data = payload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(payload);
        // 夜间静音/播报模式关闭时只落库告警、不主动播报，供运营后台与 App 消息拉取
        data.put("nightQuiet", nightQuiet);
        data.put("broadcast", broadcastAllowed);
        // 告警说明文案属于展示信息，随载荷保存，避免单独冗余 detail 列
        if (detail != null) {
            data.putIfAbsent("detail", detail);
        }
        OmeAlertEventDO alert = OmeAlertEventDO.builder()
                .alertNo("AL-" + IdUtil.getSnowflakeNextIdStr())
                .homeId(homeId)
                .deviceId(deviceId)
                .type(type)
                .severity(severity)
                .payloadJson(JsonUtils.toJsonString(data))
                .status("open")
                .build();
        alertEventMapper.insert(alert);
        return alert;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int closeOpenAlerts(Long deviceId, String type) {
        List<OmeAlertEventDO> list = alertEventMapper.selectOpenByDeviceIdAndType(deviceId, type);
        for (OmeAlertEventDO alert : list) {
            OmeAlertEventDO update = new OmeAlertEventDO();
            update.setId(alert.getId());
            update.setStatus("closed");
            update.setClosedAt(java.time.LocalDateTime.now());
            alertEventMapper.updateById(update);
        }
        return list.size();
    }
}
