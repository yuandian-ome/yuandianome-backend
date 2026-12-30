package cn.iocoder.yudao.module.ome.service.ops;

import cn.iocoder.yudao.module.ome.dal.dataobject.ops.OmeCloudQuotaDO;
import cn.iocoder.yudao.module.ome.dal.mysql.ops.OmeCloudQuotaMapper;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import jakarta.annotation.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;

@Service
public class OmeQuotaServiceImpl implements OmeQuotaService {

    @Resource
    private OmeCloudQuotaMapper quotaMapper;
    @Resource
    private OmeProperties omeProperties;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OmeCloudQuotaDO getOrCreateCurrentQuota(Long homeId) {
        String period = YearMonth.now().toString();
        OmeCloudQuotaDO quota = quotaMapper.selectByHomeIdAndPeriod(homeId, period);
        if (quota != null) {
            return quota;
        }
        OmeProperties.Quota defaults = omeProperties.getQuota();
        OmeCloudQuotaDO created = OmeCloudQuotaDO.builder()
                .homeId(homeId)
                .period(period)
                .recogUsed(0)
                .recogLimit(defaults.getRecogLimit())
                .asrUsed(0)
                .asrLimit(defaults.getAsrLimit())
                .recipeUsed(0)
                .recipeLimit(defaults.getRecipeLimit())
                .cost(BigDecimal.ZERO)
                .degrade(false)
                .build();
        try {
            quotaMapper.insert(created);
            return created;
        } catch (DuplicateKeyException ex) {
            // 并发首次创建时由 uk_home_period_active 兜底，改为读取已有记录
            OmeCloudQuotaDO existing = quotaMapper.selectByHomeIdAndPeriod(homeId, period);
            if (existing != null) {
                return existing;
            }
            throw ex;
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean consume(Long homeId, String resource) {
        int defaultLimit;
        String usedColumn;
        String limitColumn;
        switch (resource) {
            case "recog" -> {
                defaultLimit = omeProperties.getQuota().getRecogLimit();
                usedColumn = "recog_used";
                limitColumn = "recog_limit";
            }
            case "asr" -> {
                defaultLimit = omeProperties.getQuota().getAsrLimit();
                usedColumn = "asr_used";
                limitColumn = "asr_limit";
            }
            case "recipe" -> {
                defaultLimit = omeProperties.getQuota().getRecipeLimit();
                usedColumn = "recipe_used";
                limitColumn = "recipe_limit";
            }
            default -> throw new IllegalArgumentException("未知配额类型：" + resource);
        }
        OmeCloudQuotaDO quota = getOrCreateCurrentQuota(homeId);
        if (Boolean.TRUE.equals(quota.getDegrade())) {
            return false;
        }
        // 单条条件 UPDATE 在数据库行锁内完成“判断 + 自增”，不再依赖 JVM synchronized
        int updated = quotaMapper.incrementUsedIfBelowLimit(quota.getId(), usedColumn, limitColumn, defaultLimit);
        if (updated > 0) {
            return true;
        }
        OmeCloudQuotaDO latest = quotaMapper.selectById(quota.getId());
        if (latest != null && !Boolean.TRUE.equals(latest.getDegrade())) {
            OmeCloudQuotaDO update = new OmeCloudQuotaDO();
            update.setId(quota.getId());
            update.setDegrade(true);
            quotaMapper.updateById(update);
        }
        return false;
    }

    @Override
    public boolean isDegraded(Long homeId) {
        OmeCloudQuotaDO quota = getOrCreateCurrentQuota(homeId);
        return Boolean.TRUE.equals(quota.getDegrade());
    }
}
