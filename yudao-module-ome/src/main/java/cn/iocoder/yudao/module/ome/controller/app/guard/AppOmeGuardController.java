package cn.iocoder.yudao.module.ome.controller.app.guard;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ome.dal.dataobject.guard.OmeAlertEventDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.report.OmeReportDO;
import cn.iocoder.yudao.module.ome.service.guard.OmeGuardService;
import cn.iocoder.yudao.module.ome.service.report.OmeReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

@Tag(name = "用户 App - 守护与报表")
@RestController
@RequestMapping("/ome")
@Validated
public class AppOmeGuardController {

    @Resource
    private OmeGuardService guardService;
    @Resource
    private OmeReportService reportService;

    @GetMapping("/alerts")
    @Operation(summary = "安全/效期/亲情告警")
    public CommonResult<List<OmeAlertEventDO>> alerts(@RequestParam(value = "homeId", required = false) Long homeId,
                                                      @RequestParam(value = "since", required = false)
                                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime since) {
        return success(guardService.listAlerts(getLoginUserId(), homeId, since));
    }

    @GetMapping("/reports")
    @Operation(summary = "饮食报告（周 / 月 / 年 / 自定义时间段）")
    public CommonResult<OmeReportDO> report(@RequestParam(value = "homeId", required = false) Long homeId,
                                            @RequestParam(value = "period", required = false, defaultValue = "week") String period,
                                            @RequestParam(value = "startDate", required = false)
                                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                            @RequestParam(value = "endDate", required = false)
                                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        if ("custom".equalsIgnoreCase(period) || startDate != null || endDate != null) {
            return success(reportService.getCustom(getLoginUserId(), homeId, startDate, endDate));
        }
        return success(reportService.getLatest(getLoginUserId(), homeId, period));
    }

}
