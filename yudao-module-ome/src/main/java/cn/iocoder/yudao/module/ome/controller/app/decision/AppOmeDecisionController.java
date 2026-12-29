package cn.iocoder.yudao.module.ome.controller.app.decision;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ome.service.commerce.OmeShoppingListService;
import cn.iocoder.yudao.module.ome.service.decision.OmeDecisionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

@Tag(name = "用户 App - 决策与清单")
@RestController
@RequestMapping("/ome")
@Validated
public class AppOmeDecisionController {

    @Resource
    private OmeDecisionService decisionService;
    @Resource
    private OmeShoppingListService shoppingListService;

    @GetMapping("/recipes/daily-suggestions")
    @Operation(summary = "今日搭配，临期优先")
    public CommonResult<List<Map<String, Object>>> dailySuggestions(@RequestParam(value = "homeId", required = false) Long homeId) {
        return success(decisionService.dailySuggestions(getLoginUserId(), homeId));
    }

    @PostMapping("/recipes/check-dish")
    @Operation(summary = "点菜：现有/缺少/置信度说明")
    public CommonResult<Map<String, Object>> checkDish(@RequestParam(value = "homeId", required = false) Long homeId,
                                                      @RequestBody Map<String, String> body) {
        return success(decisionService.checkDish(getLoginUserId(), homeId, body.get("dish")));
    }

    @PostMapping("/shopping-list/generate")
    @Operation(summary = "按缺料发起购买确认（不直接写入购物车，需用户同意）")
    public CommonResult<Map<String, Object>> generate(@RequestParam(value = "homeId", required = false) Long homeId,
                                                      @RequestBody(required = false) Map<String, Object> body) {
        Long resolvedHomeId = resolveHomeId(homeId, body);
        List<String> missing = resolveItems(body);
        return success(shoppingListService.generate(getLoginUserId(), resolvedHomeId, missing));
    }

    @GetMapping("/shopping-list")
    @Operation(summary = "当前购物车（含清单、食材项与待确认购买请求）")
    public CommonResult<Map<String, Object>> shoppingList(@RequestParam(value = "homeId", required = false) Long homeId) {
        return success(shoppingListService.getCurrent(getLoginUserId(), homeId));
    }

    @GetMapping("/shopping-list/pending")
    @Operation(summary = "查询待用户确认的购买请求")
    public CommonResult<Map<String, Object>> pendingPurchase(@RequestParam(value = "homeId", required = false) Long homeId) {
        return success(shoppingListService.getPending(getLoginUserId(), homeId));
    }

    @PostMapping("/shopping-list/purchase/request")
    @Operation(summary = "发起购买确认：先询问用户是否同意加入购物车")
    public CommonResult<Map<String, Object>> requestPurchase(@RequestParam(value = "homeId", required = false) Long homeId,
                                                             @RequestBody(required = false) Map<String, Object> body) {
        Long resolvedHomeId = resolveHomeId(homeId, body);
        String source = body == null || body.get("source") == null ? "voice" : String.valueOf(body.get("source"));
        return success(shoppingListService.requestPurchase(getLoginUserId(), resolvedHomeId, resolveItems(body), source));
    }

    @PostMapping("/shopping-list/purchase/confirm")
    @Operation(summary = "用户同意购买：仅把食材加入购物车，不创建订单")
    public CommonResult<Map<String, Object>> confirmPurchase(@RequestParam(value = "homeId", required = false) Long homeId,
                                                             @RequestBody(required = false) Map<String, Object> body) {
        Long resolvedHomeId = resolveHomeId(homeId, body);
        return success(shoppingListService.confirmPurchase(getLoginUserId(), resolvedHomeId, resolveLong(body, "id", "confirmId")));
    }

    @PostMapping("/shopping-list/purchase/cancel")
    @Operation(summary = "用户拒绝购买：取消待确认请求，不写入购物车")
    public CommonResult<Map<String, Object>> cancelPurchase(@RequestParam(value = "homeId", required = false) Long homeId,
                                                            @RequestBody(required = false) Map<String, Object> body) {
        Long resolvedHomeId = resolveHomeId(homeId, body);
        return success(shoppingListService.cancelPurchase(getLoginUserId(), resolvedHomeId, resolveLong(body, "id", "confirmId")));
    }

    @PostMapping("/shopping-list/item")
    @Operation(summary = "手动添加食材到购物车")
    public CommonResult<Map<String, Object>> addCartItem(@RequestParam(value = "homeId", required = false) Long homeId,
                                                         @RequestBody(required = false) Map<String, Object> body) {
        Long resolvedHomeId = resolveHomeId(homeId, body);
        String name = body == null || body.get("name") == null ? "" : String.valueOf(body.get("name"));
        return success(shoppingListService.addCartItem(getLoginUserId(), resolvedHomeId, name));
    }

    @PutMapping("/shopping-list/item/checked")
    @Operation(summary = "勾选 / 取消勾选购物车食材")
    public CommonResult<Map<String, Object>> updateItemChecked(@RequestParam(value = "homeId", required = false) Long homeId,
                                                               @RequestBody(required = false) Map<String, Object> body) {
        Long resolvedHomeId = resolveHomeId(homeId, body);
        Long itemId = resolveLong(body, "itemId", "id");
        boolean checked = body != null && Boolean.parseBoolean(String.valueOf(body.get("checked")));
        return success(shoppingListService.updateItemChecked(getLoginUserId(), resolvedHomeId, itemId, checked));
    }

    @DeleteMapping("/shopping-list/item")
    @Operation(summary = "移除购物车食材")
    public CommonResult<Map<String, Object>> removeItem(@RequestParam(value = "homeId", required = false) Long homeId,
                                                        @RequestParam("itemId") Long itemId) {
        return success(shoppingListService.removeItem(getLoginUserId(), homeId, itemId));
    }

    private Long resolveHomeId(Long homeId, Map<String, Object> body) {
        if (homeId != null) {
            return homeId;
        }
        return resolveLong(body, "homeId");
    }

    private Long resolveLong(Map<String, Object> body, String... keys) {
        if (body == null) {
            return null;
        }
        for (String key : keys) {
            Object value = body.get(key);
            if (value == null || "".equals(value)) {
                continue;
            }
            try {
                return Long.valueOf(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                // 忽略非法数字
            }
        }
        return null;
    }

    private List<String> resolveItems(Map<String, Object> body) {
        if (body == null) {
            return List.of();
        }
        Object value = body.get("items");
        if (value == null) {
            value = body.get("missing");
        }
        if (!(value instanceof List<?> rawList)) {
            return List.of();
        }
        List<String> items = new ArrayList<>();
        for (Object item : rawList) {
            if (item != null) {
                items.add(String.valueOf(item));
            }
        }
        return items;
    }
}
