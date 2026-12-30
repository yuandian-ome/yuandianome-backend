package cn.iocoder.yudao.module.ome.controller.app;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.security.PermitAll;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "用户 App - 健康检查")
@RestController
@RequestMapping("/ome/health")
@Validated
public class OmeHealthController {

    private final ObjectProvider<BuildProperties> buildPropertiesProvider;

    public OmeHealthController(ObjectProvider<BuildProperties> buildPropertiesProvider) {
        this.buildPropertiesProvider = buildPropertiesProvider;
    }

    @GetMapping
    @PermitAll
    @Operation(summary = "服务健康检查")
    public CommonResult<Map<String, String>> health() {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("status", "ok");
        result.put("service", "yuandianome-backend");
        BuildProperties buildProperties = buildPropertiesProvider.getIfAvailable();
        if (buildProperties != null) {
            putIfPresent(result, "version", buildProperties.getVersion());
            putIfPresent(result, "commit", buildProperties.get("commit"));
            putIfPresent(result, "branch", buildProperties.get("branch"));
            putIfPresent(result, "buildTime", buildProperties.getTime() != null
                    ? buildProperties.getTime().toString() : null);
        }
        return success(result);
    }

    private static void putIfPresent(Map<String, String> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value);
        }
    }

}
