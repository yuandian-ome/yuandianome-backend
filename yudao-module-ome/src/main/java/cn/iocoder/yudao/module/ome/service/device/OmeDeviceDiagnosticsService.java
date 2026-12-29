package cn.iocoder.yudao.module.ome.service.device;

import java.util.Map;

public interface OmeDeviceDiagnosticsService {

    /** 运行设备智能检测并记录结果 */
    Map<String, Object> selfCheck(Long userId, Long deviceId);

    /** 最近一次智能检测结果；没有检测记录时返回 null */
    Map<String, Object> latestSelfCheck(Long userId, Long deviceId);
}
