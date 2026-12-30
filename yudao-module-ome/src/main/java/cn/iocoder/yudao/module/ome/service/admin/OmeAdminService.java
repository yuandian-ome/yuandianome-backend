package cn.iocoder.yudao.module.ome.service.admin;

import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminDeviceUpdateReqVO;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminRegisterReqVO;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminSettingSaveReqVO;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminUserUpdateReqVO;
import cn.iocoder.yudao.module.system.controller.admin.auth.vo.AuthLoginRespVO;

import java.util.Map;

public interface OmeAdminService {

    Map<String, Object> getSnapshot();

    Map<String, Object> getFirmwareVersions();

    Map<String, Object> getEventPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getOtaPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getStagesPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getDevicesPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getShadowsPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getUsersPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getFamiliesPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getSubscriptionsPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getQuotasPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getTicketsPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getAlertsPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getOrdersPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getCorrectionsPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getBeliefsPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getVoicesPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getPendingPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getInstallPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getPrivacyPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getLogsPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getPipelinePage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getDeadPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getSessionPage(int pageNo, int pageSize, Map<String, String> query);

    Map<String, Object> getFramePage(int pageNo, int pageSize, String keyword);

    Map<String, Object> getSessionDetail(String sessionNo);

    Map<String, Object> getDashboard();

    Map<String, Object> getSettings();

    void updateSetting(OmeAdminSettingSaveReqVO reqVO);

    AuthLoginRespVO register(OmeAdminRegisterReqVO reqVO);

    void closeAlert(String id);

    void urgeClarification(String id);

    void reviewCorrection(String id);

    void remindSubscription(String id);

    void verifyOrder(String id);

    void pushOta(String version);

    void closeTicket(String id);

    void retrySession(String id);

    void retryJob(String id);

    void requeueDlq(String id);

    void recheckInstall(String deviceSn);

    void updateDevice(Long deviceId, OmeAdminDeviceUpdateReqVO reqVO);

    void deleteDevice(Long deviceId);

    void updateUser(Long userId, OmeAdminUserUpdateReqVO reqVO);

    void deleteUser(Long userId);
}
