package cn.iocoder.yudao.module.ome.controller.admin.ops;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminDeviceUpdateReqVO;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminRegisterReqVO;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminSettingSaveReqVO;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminUserUpdateReqVO;
import cn.iocoder.yudao.module.ome.enums.OmeAdminPermissions;
import cn.iocoder.yudao.module.ome.service.admin.OmeAdminService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceAuthService;
import cn.iocoder.yudao.module.system.controller.admin.auth.vo.AuthLoginRespVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 运营台")
@RestController
@RequestMapping("/ome/admin")
@Validated
public class OmeAdminController {

    @Resource
    private OmeAdminService adminService;
    @Resource
    private OmeDeviceAuthService deviceAuthService;

    @GetMapping("/snapshot")
    @Operation(summary = "获得运营台统计和配置快照")
    @PreAuthorize("@ss.hasAnyPermissions(" + OmeAdminPermissions.PAGE_QUERY_EXPRESSION + ")")
    public CommonResult<Map<String, Object>> getSnapshot() {
        return success(adminService.getSnapshot());
    }

    @GetMapping("/ota/versions")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.OTA_QUERY + "')")
    public CommonResult<Map<String, Object>> getFirmwareVersions() {
        return success(adminService.getFirmwareVersions());
    }

    @GetMapping("/events/page")
    @Operation(summary = "分页查询识别事件")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.EVENT_QUERY + "')")
    public CommonResult<Map<String, Object>> getEventPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getEventPage(pageNo, pageSize, query));
    }

    @GetMapping("/sessions/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.SESSION_QUERY + "')")
    public CommonResult<Map<String, Object>> getSessionPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getSessionPage(pageNo, pageSize, query));
    }

    @GetMapping("/frames/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.SESSION_QUERY + "')")
    public CommonResult<Map<String, Object>> getFramePage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam(required = false) String keyword) {
        return success(adminService.getFramePage(pageNo, pageSize, keyword));
    }

    @GetMapping("/sessions/detail")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.SESSION_QUERY + "')")
    public CommonResult<Map<String, Object>> getSessionDetail(@RequestParam String sessionNo) {
        return success(adminService.getSessionDetail(sessionNo));
    }

    @GetMapping("/pipeline/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.PIPELINE_QUERY + "')")
    public CommonResult<Map<String, Object>> getPipelinePage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getPipelinePage(pageNo, pageSize, query));
    }

    @GetMapping("/pipeline/dlq/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.PIPELINE_QUERY + "')")
    public CommonResult<Map<String, Object>> getDeadPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getDeadPage(pageNo, pageSize, query));
    }

    @GetMapping("/privacy/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.PRIVACY_QUERY + "')")
    public CommonResult<Map<String, Object>> getPrivacyPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getPrivacyPage(pageNo, pageSize, query));
    }

    @GetMapping("/logs/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.LOG_QUERY + "')")
    public CommonResult<Map<String, Object>> getLogsPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getLogsPage(pageNo, pageSize, query));
    }

    @GetMapping("/pending/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.CLARIFICATION_QUERY + "')")
    public CommonResult<Map<String, Object>> getPendingPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getPendingPage(pageNo, pageSize, query));
    }

    @GetMapping("/install/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.SHADOW_QUERY + "')")
    public CommonResult<Map<String, Object>> getInstallPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getInstallPage(pageNo, pageSize, query));
    }

    @GetMapping("/corrections/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.CORRECTION_QUERY + "')")
    public CommonResult<Map<String, Object>> getCorrectionsPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getCorrectionsPage(pageNo, pageSize, query));
    }

    @GetMapping("/beliefs/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.BELIEF_QUERY + "')")
    public CommonResult<Map<String, Object>> getBeliefsPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getBeliefsPage(pageNo, pageSize, query));
    }

    @GetMapping("/voices/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.VOICE_QUERY + "')")
    public CommonResult<Map<String, Object>> getVoicesPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getVoicesPage(pageNo, pageSize, query));
    }

    @GetMapping("/tickets/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.TICKET_QUERY + "')")
    public CommonResult<Map<String, Object>> getTicketsPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getTicketsPage(pageNo, pageSize, query));
    }

    @GetMapping("/alerts/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.ALERT_QUERY + "')")
    public CommonResult<Map<String, Object>> getAlertsPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getAlertsPage(pageNo, pageSize, query));
    }

    @GetMapping("/orders/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.ORDER_QUERY + "')")
    public CommonResult<Map<String, Object>> getOrdersPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getOrdersPage(pageNo, pageSize, query));
    }

    @GetMapping("/quotas/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.QUOTA_QUERY + "')")
    public CommonResult<Map<String, Object>> getQuotasPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getQuotasPage(pageNo, pageSize, query));
    }

    @GetMapping("/users/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.USER_QUERY + "')")
    public CommonResult<Map<String, Object>> getUsersPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getUsersPage(pageNo, pageSize, query));
    }

    @GetMapping("/families/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.HOME_QUERY + "')")
    public CommonResult<Map<String, Object>> getFamiliesPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getFamiliesPage(pageNo, pageSize, query));
    }

    @GetMapping("/subscriptions/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.SUBSCRIPTION_QUERY + "')")
    public CommonResult<Map<String, Object>> getSubscriptionsPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getSubscriptionsPage(pageNo, pageSize, query));
    }

    @GetMapping("/devices/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.DEVICE_QUERY + "')")
    public CommonResult<Map<String, Object>> getDevicesPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getDevicesPage(pageNo, pageSize, query));
    }

    @GetMapping("/shadows/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.SHADOW_QUERY + "')")
    public CommonResult<Map<String, Object>> getShadowsPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getShadowsPage(pageNo, pageSize, query));
    }

    @GetMapping("/ota/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.OTA_QUERY + "')")
    public CommonResult<Map<String, Object>> getOtaPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getOtaPage(pageNo, pageSize, query));
    }

    @GetMapping("/pipeline/stages/page")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.PIPELINE_QUERY + "')")
    public CommonResult<Map<String, Object>> getStagesPage(
            @RequestParam(defaultValue = "1") int pageNo, @RequestParam(defaultValue = "30") int pageSize,
            @RequestParam Map<String, String> query) {
        return success(adminService.getStagesPage(pageNo, pageSize, query));
    }

    @GetMapping("/dashboard")
    @Operation(summary = "获得工作台指标")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.DASHBOARD_QUERY + "')")
    public CommonResult<Map<String, Object>> getDashboard() {
        return success(adminService.getDashboard());
    }

    @GetMapping("/settings")
    @Operation(summary = "获得运营设置")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.SETTING_QUERY + "')")
    public CommonResult<Map<String, Object>> getSettings() {
        return success(adminService.getSettings());
    }

    @PutMapping("/settings")
    @Operation(summary = "更新运营设置")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.SETTING_UPDATE + "')")
    public CommonResult<Boolean> updateSetting(@Valid @RequestBody OmeAdminSettingSaveReqVO reqVO) {
        adminService.updateSetting(reqVO);
        return success(true);
    }

    @PostMapping("/register")
    @PermitAll
    @Operation(summary = "注册运营账号")
    public CommonResult<AuthLoginRespVO> register(@Valid @RequestBody OmeAdminRegisterReqVO reqVO) {
        return success(adminService.register(reqVO));
    }

    @PostMapping("/alerts/{id}/close")
    @Operation(summary = "关闭设备告警")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.ALERT_UPDATE + "')")
    public CommonResult<Boolean> closeAlert(@PathVariable("id") String id) {
        adminService.closeAlert(id);
        return success(true);
    }

    @PostMapping("/clarifications/{id}/urge")
    @Operation(summary = "催办待确认")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.CLARIFICATION_UPDATE + "')")
    public CommonResult<Boolean> urgeClarification(@PathVariable("id") String id) {
        adminService.urgeClarification(id);
        return success(true);
    }

    @PostMapping("/corrections/{id}/review")
    @Operation(summary = "审核纠错回流")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.CORRECTION_UPDATE + "')")
    public CommonResult<Boolean> reviewCorrection(@PathVariable("id") String id) {
        adminService.reviewCorrection(id);
        return success(true);
    }

    @PostMapping("/subscriptions/{id}/remind")
    @Operation(summary = "发送续费提醒")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.SUBSCRIPTION_UPDATE + "')")
    public CommonResult<Boolean> remindSubscription(@PathVariable("id") String id) {
        adminService.remindSubscription(id);
        return success(true);
    }

    @PostMapping("/orders/{id}/verify")
    @Operation(summary = "到货核销")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.ORDER_UPDATE + "')")
    public CommonResult<Boolean> verifyOrder(@PathVariable("id") String id) {
        adminService.verifyOrder(id);
        return success(true);
    }

    @PostMapping("/ota/{version}/push")
    @Operation(summary = "推送固件")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.OTA_UPDATE + "')")
    public CommonResult<Boolean> pushOta(@PathVariable("version") String version) {
        adminService.pushOta(version);
        return success(true);
    }

    @PostMapping("/tickets/{id}/close")
    @Operation(summary = "完成售后工单")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.TICKET_UPDATE + "')")
    public CommonResult<Boolean> closeTicket(@PathVariable("id") String id) {
        adminService.closeTicket(id);
        return success(true);
    }

    @PostMapping("/sessions/{id}/retry")
    @Operation(summary = "补偿开门会话")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.SESSION_UPDATE + "')")
    public CommonResult<Boolean> retrySession(@PathVariable("id") String id) {
        adminService.retrySession(id);
        return success(true);
    }

    @PostMapping("/pipeline/jobs/{id}/retry")
    @Operation(summary = "重试识别任务")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.PIPELINE_UPDATE + "')")
    public CommonResult<Boolean> retryJob(@PathVariable("id") String id) {
        adminService.retryJob(id);
        return success(true);
    }

    @PostMapping("/pipeline/dlq/{id}/requeue")
    @Operation(summary = "死信重新入队")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.PIPELINE_UPDATE + "')")
    public CommonResult<Boolean> requeueDlq(@PathVariable("id") String id) {
        adminService.requeueDlq(id);
        return success(true);
    }

    @PostMapping("/devices/{id}/recheck-install")
    @Operation(summary = "发起安装自检")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.DEVICE_UPDATE + "')")
    public CommonResult<Boolean> recheckInstall(@PathVariable("id") String id) {
        adminService.recheckInstall(id);
        return success(true);
    }

    @PutMapping("/devices/{id}")
    @Operation(summary = "修改设备")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.DEVICE_UPDATE + "')")
    public CommonResult<Boolean> updateDevice(@PathVariable("id") Long id,
                                              @Valid @RequestBody OmeAdminDeviceUpdateReqVO reqVO) {
        adminService.updateDevice(id, reqVO);
        return success(true);
    }

    @PostMapping("/devices/{id}/secret/reset")
    @Operation(summary = "重置设备接入密钥（明文仅本次返回）")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.DEVICE_UPDATE + "')")
    public CommonResult<OmeDeviceAuthService.DeviceSecretResult> resetDeviceSecret(@PathVariable("id") Long id) {
        return success(deviceAuthService.resetDeviceSecret(id));
    }

    @DeleteMapping("/devices/{id}")
    @Operation(summary = "删除设备")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.DEVICE_DELETE + "')")
    public CommonResult<Boolean> deleteDevice(@PathVariable("id") Long id) {
        adminService.deleteDevice(id);
        return success(true);
    }

    @PutMapping("/users/{id}")
    @Operation(summary = "修改用户")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.USER_UPDATE + "')")
    public CommonResult<Boolean> updateUser(@PathVariable("id") Long id,
                                            @Valid @RequestBody OmeAdminUserUpdateReqVO reqVO) {
        adminService.updateUser(id, reqVO);
        return success(true);
    }

    @DeleteMapping("/users/{id}")
    @Operation(summary = "删除用户")
    @PreAuthorize("@ss.hasPermission('" + OmeAdminPermissions.USER_DELETE + "')")
    public CommonResult<Boolean> deleteUser(@PathVariable("id") Long id) {
        adminService.deleteUser(id);
        return success(true);
    }
}
