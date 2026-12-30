package cn.iocoder.yudao.module.ome.service.device;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.DEVICE_INGEST_UNAUTHORIZED;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.DEVICE_NOT_EXISTS;

@Service
@Validated
public class OmeDeviceAuthServiceImpl implements OmeDeviceAuthService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int SECRET_BYTES = 32;

    @Resource
    private OmeDeviceMapper deviceMapper;
    @Resource
    private OmeProperties omeProperties;

    @Override
    public void checkDeviceSecretBySn(String deviceSn, String secret) {
        OmeDeviceDO device = StrUtil.isBlank(deviceSn) ? null : deviceMapper.selectBySn(deviceSn.trim());
        verifySecret(device, secret);
    }

    @Override
    public void checkDeviceSecretById(Long deviceId, String secret) {
        checkDeviceSecret(null, deviceId, secret);
    }

    @Override
    public void checkDeviceSecret(String deviceSn, Long deviceId, String secret) {
        OmeDeviceDO device;
        if (deviceId != null) {
            device = deviceMapper.selectById(deviceId);
            if (device != null && StrUtil.isNotBlank(deviceSn)
                    && !deviceSn.trim().equalsIgnoreCase(device.getSn())) {
                // 同时声明了设备编号和序列号但指向不同设备，直接拒绝
                throw exception(DEVICE_INGEST_UNAUTHORIZED);
            }
        } else {
            device = StrUtil.isBlank(deviceSn) ? null : deviceMapper.selectBySn(deviceSn.trim());
        }
        verifySecret(device, secret);
    }

    @Override
    public DeviceSecretResult resetDeviceSecret(Long deviceId) {
        OmeDeviceDO device = deviceId == null ? null : deviceMapper.selectById(deviceId);
        if (device == null) {
            throw exception(DEVICE_NOT_EXISTS);
        }
        String secret = generateSecret();
        LocalDateTime now = LocalDateTime.now();
        deviceMapper.update(null, new LambdaUpdateWrapper<OmeDeviceDO>()
                .eq(OmeDeviceDO::getId, deviceId)
                .set(OmeDeviceDO::getDeviceSecretHash, sha256Hex(secret))
                .set(OmeDeviceDO::getDeviceSecretUpdatedAt, now));
        return new DeviceSecretResult(deviceId, device.getSn(), secret, now);
    }

    private void verifySecret(OmeDeviceDO device, String secret) {
        if (StrUtil.isBlank(secret)) {
            throw exception(DEVICE_INGEST_UNAUTHORIZED);
        }
        // 1. 设备已配置独立密钥：只接受该设备的独立密钥，共享密钥不再作为后门
        if (device != null && StrUtil.isNotBlank(device.getDeviceSecretHash())) {
            String suppliedHash = sha256Hex(secret);
            String expectedHash = device.getDeviceSecretHash().trim().toLowerCase();
            if (!constantTimeEquals(suppliedHash, expectedHash)) {
                throw exception(DEVICE_INGEST_UNAUTHORIZED);
            }
            return;
        }
        // 2. 未配置独立密钥（旧样机/模拟设备）或设备未建档：按开关回退共享密钥
        if (!Boolean.TRUE.equals(omeProperties.getDevice().getAllowSharedSecretFallback())) {
            throw exception(DEVICE_INGEST_UNAUTHORIZED);
        }
        String expected = omeProperties.getDevice().getIngestSecret();
        if (expected == null || !constantTimeEquals(secret, expected)) {
            throw exception(DEVICE_INGEST_UNAUTHORIZED);
        }
    }

    private static boolean constantTimeEquals(String left, String right) {
        if (left == null || right == null) {
            return false;
        }
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8),
                right.getBytes(StandardCharsets.UTF_8));
    }

    private static String generateSecret() {
        byte[] raw = new byte[SECRET_BYTES];
        SECURE_RANDOM.nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

}
