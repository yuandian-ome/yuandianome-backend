package cn.iocoder.yudao.module.ome.job.device;

import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceShadowDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceShadowService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 心跳超时兜底：设备配网成功会先乐观在线，之后每 30 秒心跳续期；
 * 超过配置的时间没有心跳（断电/WiFi 断开等异常）才自动置离线。
 */
@Component
@Slf4j
public class OmeDeviceOnlineWatchdogJob {

    @Resource
    private OmeDeviceShadowService shadowService;
    @Resource
    private OmeProperties omeProperties;
    @Resource
    private OmeDeviceMapper deviceMapper;

    /**
     * 服务重启（例如本地编译重启）后立即执行一次保活/巡检：
     * 编译期间超过心跳超时的调试模拟设备不等下个 30 秒周期，启动完就恢复在线。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        markStaleDevicesOffline();
    }

    @Scheduled(fixedDelayString = "${ome.device.heartbeat-check-interval-ms:30000}")
    public void markStaleDevicesOffline() {
        // 定时线程没有 HTTP 请求的 tenant context；全局巡检需显式忽略租户过滤。
        TenantUtils.executeIgnore(() -> {
            // 调试模式：开发者工具添加的模拟设备没有真实硬件心跳，这里定时为其续期
            renewMockDevicesOnline();
            markStaleDevicesOfflineInternal();
        });
    }

    /**
     * 仅当 ome.debug.mock-device-online.enabled=true（本地/调试环境）时生效：
     * 对序列号以配置前缀开头的已绑定模拟设备写入心跳，避免被心跳超时巡检置为离线。
     */
    private void renewMockDevicesOnline() {
        OmeProperties.MockDeviceOnline mock = omeProperties.getDebug() == null
                ? null : omeProperties.getDebug().getMockDeviceOnline();
        if (mock == null || !Boolean.TRUE.equals(mock.getEnabled())) {
            return;
        }
        String snPrefix = mock.getSnPrefix();
        if (snPrefix == null || snPrefix.isBlank()) {
            return;
        }
        List<OmeDeviceDO> devices = deviceMapper.selectBoundListBySnPrefix(snPrefix.trim());
        for (OmeDeviceDO device : devices) {
            shadowService.markHeartbeat(device.getId(), null, null, null, null, null, null, null,
                    null, null, null, null);
        }
    }

    private void markStaleDevicesOfflineInternal() {
        // 是否超时统一由 shadowService.isOnline 判定，这里只负责把 DB 标记刷成离线
        int timeoutSeconds = shadowService.heartbeatTimeoutSeconds();
        List<OmeDeviceShadowDO> onlineShadows = shadowService.listOnlineShadows();
        List<Long> deviceIds = onlineShadows.stream()
                .map(OmeDeviceShadowDO::getDeviceId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, OmeDeviceDO> devicesById = deviceIds.isEmpty() ? Map.of()
                : deviceMapper.selectBatchIds(deviceIds).stream()
                        .collect(Collectors.toMap(OmeDeviceDO::getId, device -> device, (a, b) -> a));
        for (OmeDeviceShadowDO shadow : onlineShadows) {
            OmeDeviceDO device = devicesById.get(shadow.getDeviceId());
            if (shadowService.isOnline(device, shadow)) {
                continue;
            }
            shadowService.markOffline(shadow.getDeviceId());
            log.warn("[OmeDeviceOnlineWatchdogJob][deviceId({}) lastHeartbeatAt({}) 超过 {} 秒无心跳，置为离线]",
                    shadow.getDeviceId(), shadow.getLastHeartbeatAt(), timeoutSeconds);
        }
    }
}
