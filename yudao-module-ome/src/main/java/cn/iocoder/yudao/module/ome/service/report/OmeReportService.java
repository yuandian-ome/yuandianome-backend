package cn.iocoder.yudao.module.ome.service.report;

import cn.iocoder.yudao.module.ome.dal.dataobject.report.OmeReportDO;

import java.time.LocalDate;

public interface OmeReportService {

    OmeReportDO getLatest(Long userId, Long homeId, String type);

    /** 自定义时间段报告（起止日期均包含，最长 366 天） */
    OmeReportDO getCustom(Long userId, Long homeId, LocalDate startDate, LocalDate endDate);
}
