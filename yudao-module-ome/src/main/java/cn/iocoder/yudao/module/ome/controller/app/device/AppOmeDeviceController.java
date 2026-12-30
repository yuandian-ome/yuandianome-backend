package cn.iocoder.yudao.module.ome.controller.app.device;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.ome.controller.admin.device.vo.OmeDeviceRespVO;
import cn.iocoder.yudao.module.ome.controller.app.device.vo.AppOmeDeviceEventReqVO;
import cn.iocoder.yudao.module.ome.controller.app.device.vo.AppOmeDeviceSaveReqVO;
import cn.iocoder.yudao.module.ome.controller.app.device.vo.AppOmeDeviceSettingSaveReqVO;
import cn.iocoder.yudao.module.ome.controller.app.device.vo.AppOmeInstallCheckReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceSettingDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceReleaseDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceShadowDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeInstallCheckDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceAuthService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceDisplayUtils;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceReleaseService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceDiagnosticsService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceSettingService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceShadowService;
import cn.iocoder.yudao.module.ome.service.session.OmeFridgeSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.DEVICE_RELEASED;

@Tag(name = "用户 App - 设备")
@RestController
@RequestMapping("/ome")
@Validated
public class AppOmeDeviceController {

    @Resource
    private OmeDeviceService deviceService;
    @Resource
    private OmeDeviceShadowService shadowService;
    @Resource
    private OmeDeviceDiagnosticsService diagnosticsService;
    @Resource
    private OmeFridgeSessionService sessionService;
    @Resource
    private OmeDeviceSettingService deviceSettingService;
    @Resource
    private OmeDeviceMapper deviceMapper;
    @Resource
    private OmeDeviceReleaseService deviceReleaseService;
    @Resource
    private OmeDeviceAuthService deviceAuthService;

    @GetMapping("/device/list")
    @Operation(summary = "获得当前用户的设备列表")
    public CommonResult<List<OmeDeviceRespVO>> getDeviceList() {
        return success(deviceService.getDeviceListByUserId(getLoginUserId()).stream()
                .map(deviceService::toDeviceRespVO).toList());
    }

    @GetMapping("/device/get")
    @Operation(summary = "获得设备详情")
    @Parameter(name = "id", description = "编号", required = true)
    public CommonResult<OmeDeviceRespVO> getDevice(@RequestParam("id") Long id) {
        return success(deviceService.toDeviceRespVO(deviceService.validateDeviceAccess(getLoginUserId(), id)));
    }

    @PostMapping("/device/create")
    @Operation(summary = "添加设备")
    public CommonResult<Long> createDevice(@Valid @RequestBody AppOmeDeviceSaveReqVO reqVO) {
        return success(deviceService.createDevice(getLoginUserId(), reqVO));
    }

    @PutMapping("/device/update")
    @Operation(summary = "更新设备")
    public CommonResult<Boolean> updateDevice(@RequestParam("id") Long id,
                                              @Valid @RequestBody AppOmeDeviceSaveReqVO reqVO) {
        deviceService.updateDevice(getLoginUserId(), id, reqVO);
        return success(true);
    }

    @DeleteMapping("/device/delete")
    @Operation(summary = "解绑设备")
    public CommonResult<Boolean> deleteDevice(@RequestParam("id") Long id) {
        deviceService.unbindDevice(getLoginUserId(), id);
        return success(true);
    }

    @PostMapping("/device/secret/reset")
    @Operation(summary = "签发/重置每设备接入密钥（明文仅本次返回）")
    public CommonResult<OmeDeviceAuthService.DeviceSecretResult> resetDeviceSecret(
            @RequestParam("deviceId") Long deviceId) {
        deviceService.validateDeviceAccess(getLoginUserId(), deviceId);
        return success(deviceAuthService.resetDeviceSecret(deviceId));
    }

    @GetMapping("/device/setting")
    @Operation(summary = "获得设备功能设置")
    public CommonResult<OmeDeviceSettingDO> getSetting(@RequestParam("deviceId") Long deviceId) {
        deviceService.validateDeviceAccess(getLoginUserId(), deviceId);
        return success(deviceSettingService.getEffectiveSetting(deviceId));
    }

    @PutMapping("/device/setting")
    @Operation(summary = "更新设备功能设置")
    public CommonResult<Boolean> updateSetting(@Valid @RequestBody AppOmeDeviceSettingSaveReqVO reqVO) {
        deviceService.validateDeviceAccess(getLoginUserId(), reqVO.getDeviceId());
        deviceSettingService.updateSetting(reqVO.getDeviceId(), reqVO);
        return success(true);
    }

    @GetMapping("/devices/{id}/shadow")
    @Operation(summary = "设备影子与诊断快照：在线/门/供电/安装/网络")
    public CommonResult<Map<String, Object>> getShadow(@PathVariable("id") Long id) {
        OmeDeviceShadowDO shadow = shadowService.getShadow(getLoginUserId(), id);
        OmeDeviceDO device = deviceMapper.selectById(id);
        // 状态列存标准英文枚举，对外返回时派生中文展示字段，兼容旧版小程序
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", shadow.getId());
        row.put("deviceId", shadow.getDeviceId());
        row.put("online", shadowService.isOnline(device, shadow));
        row.put("doorState", shadow.getDoorState());
        row.put("installStatus", shadow.getInstallStatus());
        row.put("installLabel", OmeDeviceDisplayUtils.install(shadow.getInstallStatus()));
        row.put("powerSource", shadow.getPowerSource());
        row.put("battery", shadow.getBattery());
        long heartbeatAgeSeconds = shadowService.heartbeatAgeSeconds(shadow);
        row.put("lastHeartbeatAt", shadow.getLastHeartbeatAt());
        row.put("heartbeatAgeSeconds", heartbeatAgeSeconds >= 0 ? heartbeatAgeSeconds : null);
        row.put("heartbeatTimeoutSeconds", shadowService.heartbeatTimeoutSeconds());
        row.put("wifiSsid", device == null ? null : device.getWifiSsid());
        row.put("provisionStatus", device == null ? null : device.getProvisionStatus());
        row.put("firmware", device == null ? null : device.getFirmware());
        row.put("sn", device == null ? null : device.getSn());
        row.put("lastSessionId", shadow.getLastSessionId());
        row.put("desiredJson", shadow.getDesiredJson());
        row.put("reportedJson", shadow.getReportedJson());
        row.put("version", shadow.getVersion());
        row.put("tofCm", shadow.getTofCm());
        row.put("storagePct", shadow.getStoragePct());
        row.put("wifiRssi", shadow.getWifiRssi());
        row.put("cameraStatusCode", shadow.getCameraStatus());
        row.put("micStatusCode", shadow.getMicStatus());
        row.put("speakerStatusCode", shadow.getSpeakerStatus());
        row.put("cameraStatus", OmeDeviceDisplayUtils.quality(shadow.getCameraStatus()));
        row.put("micStatus", OmeDeviceDisplayUtils.quality(shadow.getMicStatus()));
        row.put("speakerStatus", OmeDeviceDisplayUtils.quality(shadow.getSpeakerStatus()));
        return success(row);
    }

    @PostMapping("/devices/{id}/self-check")
    @Operation(summary = "运行设备智能检测")
    public CommonResult<Map<String, Object>> selfCheck(@PathVariable("id") Long id) {
        return success(diagnosticsService.selfCheck(getLoginUserId(), id));
    }

    @GetMapping("/devices/{id}/self-check")
    @Operation(summary = "最近一次设备智能检测结果")
    public CommonResult<Map<String, Object>> latestSelfCheck(@PathVariable("id") Long id) {
        return success(diagnosticsService.latestSelfCheck(getLoginUserId(), id));
    }

    @PostMapping("/devices/{id}/install-check")
    @Operation(summary = "首次上电安装自检")
    public CommonResult<OmeInstallCheckDO> installCheck(@PathVariable("id") Long id,
                                                       @Valid @RequestBody AppOmeInstallCheckReqVO reqVO) {
        OmeInstallCheckDO req = OmeInstallCheckDO.builder()
                .cameraOk(reqVO.getCameraOk())
                .tofOk(reqVO.getTofOk())
                .micOk(reqVO.getMicOk())
                .speakerOk(reqVO.getSpeakerOk())
                .networkOk(reqVO.getNetworkOk())
                .resultJson(JsonUtils.toJsonString(reqVO))
                .build();
        return success(shadowService.installCheck(getLoginUserId(), id, req));
    }

    @PostMapping("/devices/{id}/commands")
    @Operation(summary = "下发抓拍/播报/参数调整，离线时写入影子 desired")
    public CommonResult<Boolean> command(@PathVariable("id") Long id, @RequestBody Map<String, Object> command) {
        shadowService.enqueueCommand(getLoginUserId(), id, JsonUtils.toJsonString(command));
        return success(true);
    }

    @PostMapping("/device/events")
    @PermitAll
    @Operation(summary = "设备事件接入")
    public CommonResult<?> ingestEvent(@RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
                                       @Valid @RequestBody AppOmeDeviceEventReqVO reqVO) {
        deviceAuthService.checkDeviceSecret(reqVO.getDeviceSn(), reqVO.getDeviceId(), secret);
        try {
            OmeFridgeSessionDO session = sessionService.ingestDeviceEvent(reqVO);
            if (session != null) {
                return success(session);
            }
            // 心跳/断电等非门事件：顺带把最新设备设置回传给设备端，形成设置下发链路
            OmeDeviceDO device = reqVO.getDeviceId() != null
                    ? deviceMapper.selectById(reqVO.getDeviceId())
                    : deviceMapper.selectBoundBySn(reqVO.getDeviceSn() == null ? null : reqVO.getDeviceSn().trim());
            Map<String, Object> data = new LinkedHashMap<>();
            if (device != null) {
                data.put("settings", deviceSettingService.getDeviceFacingSettings(device.getId()));
            }
            return success(data);
        } catch (ServiceException ex) {
            if (!DEVICE_RELEASED.getCode().equals(ex.getCode())) {
                throw ex;
            }
            // 让板端知道这是哪一次释放（releaseId 对应 ome_device_release.id）。
            // 板端持久化已处理的 releaseId，同一记录不会在重新配网时重复把 WiFi 清回 AP；
            // 用户再次解绑时会生成新的 releaseId，即使还没有成功心跳也能触发重置。
            CommonResult<Object> result = CommonResult.error(ex.getCode(), ex.getMessage());
            if (reqVO.getDeviceSn() != null) {
                OmeDeviceReleaseDO latest = deviceReleaseService.getLatestRelease(reqVO.getDeviceSn());
                if (latest != null) {
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("releaseId", latest.getId());
                    result.setData(detail);
                }
            }
            return result;
        }
    }

}
