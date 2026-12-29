package cn.iocoder.yudao.module.ome.service.commerce;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ome.dal.dataobject.commerce.OmePurchaseConfirmDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.commerce.OmeShoppingItemDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.commerce.OmeShoppingListDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeDO;
import cn.iocoder.yudao.module.ome.dal.mysql.commerce.OmePurchaseConfirmMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.commerce.OmeShoppingItemMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.commerce.OmeShoppingListMapper;
import cn.iocoder.yudao.module.ome.enums.OmeEventTopicConstants;
import cn.iocoder.yudao.module.ome.service.event.OmeDomainEventPublisher;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.PURCHASE_CONFIRM_ALREADY_HANDLED;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.PURCHASE_CONFIRM_EXPIRED;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.PURCHASE_CONFIRM_NOT_EXISTS;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.PURCHASE_ITEMS_EMPTY;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.SHOPPING_ITEM_NOT_EXISTS;

@Service
public class OmeShoppingListServiceImpl implements OmeShoppingListService {

    /** 购买确认有效期（分钟）：超时后需重新发起确认 */
    private static final long CONFIRM_EXPIRE_MINUTES = 30L;

    @Resource
    private OmeShoppingListMapper shoppingListMapper;
    @Resource
    private OmeShoppingItemMapper shoppingItemMapper;
    @Resource
    private OmePurchaseConfirmMapper purchaseConfirmMapper;
    @Resource
    private OmeHomeService homeService;
    @Resource
    private OmeDomainEventPublisher eventPublisher;

    @Override
    public Map<String, Object> getCurrent(Long userId, Long homeId) {
        Long resolved = resolveHomeId(userId, homeId);
        homeService.validateHomeAccess(userId, resolved);
        OmeShoppingListDO list = shoppingListMapper.selectOpenByHomeId(resolved);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("items", list == null ? List.of() : shoppingItemMapper.selectListByListId(list.getId()));
        result.put("pending", getPending(userId, resolved));
        return result;
    }

    @Override
    public Map<String, Object> getPending(Long userId, Long homeId) {
        Long resolved = resolveHomeId(userId, homeId);
        homeService.validateHomeAccess(userId, resolved);
        OmePurchaseConfirmDO confirm = purchaseConfirmMapper.selectLatestPending(userId, resolved);
        if (confirm == null) {
            return null;
        }
        if (isExpired(confirm)) {
            markStatus(confirm, "expired");
            return null;
        }
        return toPendingMap(confirm);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> requestPurchase(Long userId, Long homeId, List<String> items, String source) {
        Long resolved = resolveHomeId(userId, homeId);
        homeService.validateHomeAccess(userId, resolved);
        List<String> cleaned = cleanItems(items);
        if (cleaned.isEmpty()) {
            throw exception(PURCHASE_ITEMS_EMPTY);
        }
        // 新的确认请求会作废同一账号在同一家庭下尚未处理的旧请求
        OmePurchaseConfirmDO stale = purchaseConfirmMapper.selectLatestPending(userId, resolved);
        if (stale != null) {
            markStatus(stale, "cancelled");
        }
        OmePurchaseConfirmDO confirm = OmePurchaseConfirmDO.builder()
                .userId(userId)
                .homeId(resolved)
                .itemsJson(JsonUtils.toJsonString(cleaned))
                .source(StrUtil.blankToDefault(source, "dish"))
                .status("pending")
                .build();
        purchaseConfirmMapper.insert(confirm);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pending", toPendingMap(confirm));
        result.put("message", "请确认是否将「" + String.join("、", cleaned) + "」加入购物车（仅加入购物车，不会下单）");
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> confirmPurchase(Long userId, Long homeId, Long confirmId) {
        Long resolved = resolveHomeId(userId, homeId);
        homeService.validateHomeAccess(userId, resolved);
        OmePurchaseConfirmDO confirm = findConfirm(userId, resolved, confirmId);
        if (!"pending".equals(confirm.getStatus())) {
            throw exception(PURCHASE_CONFIRM_ALREADY_HANDLED);
        }
        if (isExpired(confirm)) {
            markStatus(confirm, "expired");
            throw exception(PURCHASE_CONFIRM_EXPIRED);
        }
        List<String> items = parseItems(confirm.getItemsJson());
        if (items.isEmpty()) {
            markStatus(confirm, "cancelled");
            throw exception(PURCHASE_ITEMS_EMPTY);
        }
        // 仅在用户同意后把食材写入购物车（购物清单），不创建任何订单
        OmeShoppingListDO list = getOrCreateOpenList(userId, resolved);
        addItemsToList(list.getId(), items, StrUtil.blankToDefault(confirm.getSource(), "voice"));
        OmePurchaseConfirmDO update = new OmePurchaseConfirmDO();
        update.setId(confirm.getId());
        update.setStatus("confirmed");
        update.setConfirmedAt(LocalDateTime.now());
        purchaseConfirmMapper.updateById(update);
        eventPublisher.publish(OmeEventTopicConstants.SHOPPING_LIST_UPDATED, null,
                Map.of("listId", list.getId(), "items", items, "source", "purchase_confirm"));
        return getCurrent(userId, resolved);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> cancelPurchase(Long userId, Long homeId, Long confirmId) {
        Long resolved = resolveHomeId(userId, homeId);
        homeService.validateHomeAccess(userId, resolved);
        OmePurchaseConfirmDO confirm = findConfirm(userId, resolved, confirmId);
        if ("pending".equals(confirm.getStatus())) {
            markStatus(confirm, "cancelled");
        }
        return getCurrent(userId, resolved);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> addCartItem(Long userId, Long homeId, String name) {
        addItem(userId, homeId, name);
        return getCurrent(userId, homeId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> updateItemChecked(Long userId, Long homeId, Long itemId, boolean checked) {
        Long resolved = resolveHomeId(userId, homeId);
        homeService.validateHomeAccess(userId, resolved);
        OmeShoppingItemDO item = findItemInHome(resolved, itemId);
        OmeShoppingItemDO update = new OmeShoppingItemDO();
        update.setId(item.getId());
        update.setChecked(checked);
        shoppingItemMapper.updateById(update);
        eventPublisher.publish(OmeEventTopicConstants.SHOPPING_LIST_UPDATED, null,
                Map.of("listId", item.getListId(), "itemId", item.getId(), "checked", checked));
        return getCurrent(userId, resolved);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> removeItem(Long userId, Long homeId, Long itemId) {
        Long resolved = resolveHomeId(userId, homeId);
        homeService.validateHomeAccess(userId, resolved);
        OmeShoppingItemDO item = findItemInHome(resolved, itemId);
        shoppingItemMapper.deleteById(item.getId());
        eventPublisher.publish(OmeEventTopicConstants.SHOPPING_LIST_UPDATED, null,
                Map.of("listId", item.getListId(), "removedItemId", item.getId()));
        return getCurrent(userId, resolved);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> generate(Long userId, Long homeId, List<String> missing) {
        // 旧接口语义收敛为“发起购买确认”，必须由用户确认后才进入购物车
        return requestPurchase(userId, homeId, missing, "dish");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addItem(Long userId, Long homeId, String name) {
        Long resolved = resolveHomeId(userId, homeId);
        homeService.validateHomeAccess(userId, resolved);
        List<String> cleaned = cleanItems(List.of(StrUtil.blankToDefault(name, "")));
        if (cleaned.isEmpty()) {
            throw exception(PURCHASE_ITEMS_EMPTY);
        }
        OmeShoppingListDO list = getOrCreateOpenList(userId, resolved);
        addItemsToList(list.getId(), cleaned, "user");
        eventPublisher.publish(OmeEventTopicConstants.SHOPPING_LIST_UPDATED, null,
                Map.of("listId", list.getId(), "items", cleaned, "source", "user"));
    }

    private OmeShoppingListDO getOrCreateOpenList(Long userId, Long homeId) {
        OmeShoppingListDO list = shoppingListMapper.selectOpenByHomeId(homeId);
        if (list == null) {
            list = OmeShoppingListDO.builder().homeId(homeId).userId(userId).status("open").build();
            shoppingListMapper.insert(list);
        }
        return list;
    }

    /**
     * 写入购物车：同名且未勾选的食材不重复添加。
     */
    private void addItemsToList(Long listId, List<String> items, String source) {
        Set<String> existingNames = new LinkedHashSet<>();
        for (OmeShoppingItemDO existing : shoppingItemMapper.selectListByListId(listId)) {
            if (!Boolean.TRUE.equals(existing.getChecked()) && StrUtil.isNotBlank(existing.getName())) {
                existingNames.add(existing.getName().trim());
            }
        }
        for (String name : items) {
            if (!existingNames.add(name)) {
                continue;
            }
            shoppingItemMapper.insert(OmeShoppingItemDO.builder()
                    .listId(listId)
                    .name(name)
                    .quantity(BigDecimal.ONE)
                    .unit("份")
                    .source(StrUtil.blankToDefault(source, "dish"))
                    .checked(false)
                    .build());
        }
    }

    private OmePurchaseConfirmDO findConfirm(Long userId, Long homeId, Long confirmId) {
        if (confirmId == null) {
            throw exception(PURCHASE_CONFIRM_NOT_EXISTS);
        }
        OmePurchaseConfirmDO confirm = purchaseConfirmMapper.selectById(confirmId);
        if (confirm == null || !userId.equals(confirm.getUserId()) || !homeId.equals(confirm.getHomeId())) {
            throw exception(PURCHASE_CONFIRM_NOT_EXISTS);
        }
        return confirm;
    }

    private OmeShoppingItemDO findItemInHome(Long homeId, Long itemId) {
        if (itemId == null) {
            throw exception(SHOPPING_ITEM_NOT_EXISTS);
        }
        OmeShoppingItemDO item = shoppingItemMapper.selectById(itemId);
        if (item == null) {
            throw exception(SHOPPING_ITEM_NOT_EXISTS);
        }
        OmeShoppingListDO list = shoppingListMapper.selectById(item.getListId());
        if (list == null || !homeId.equals(list.getHomeId())) {
            throw exception(SHOPPING_ITEM_NOT_EXISTS);
        }
        return item;
    }

    private boolean isExpired(OmePurchaseConfirmDO confirm) {
        LocalDateTime createTime = confirm.getCreateTime();
        return createTime != null && createTime.plusMinutes(CONFIRM_EXPIRE_MINUTES).isBefore(LocalDateTime.now());
    }

    private void markStatus(OmePurchaseConfirmDO confirm, String status) {
        OmePurchaseConfirmDO update = new OmePurchaseConfirmDO();
        update.setId(confirm.getId());
        update.setStatus(status);
        purchaseConfirmMapper.updateById(update);
    }

    private Map<String, Object> toPendingMap(OmePurchaseConfirmDO confirm) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", confirm.getId());
        map.put("userId", confirm.getUserId());
        map.put("homeId", confirm.getHomeId());
        map.put("items", parseItems(confirm.getItemsJson()));
        map.put("source", confirm.getSource());
        map.put("status", confirm.getStatus());
        map.put("createTime", confirm.getCreateTime());
        return map;
    }

    private List<String> parseItems(String itemsJson) {
        if (StrUtil.isBlank(itemsJson)) {
            return List.of();
        }
        List<String> raw = JsonUtils.parseArray(itemsJson, String.class);
        return cleanItems(raw);
    }

    private List<String> cleanItems(List<String> items) {
        if (CollUtil.isEmpty(items)) {
            return List.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String item : items) {
            String name = StrUtil.trimToEmpty(item);
            if (StrUtil.isNotBlank(name) && result.add(name)) {
                if (result.size() >= 20) {
                    break;
                }
            }
        }
        return new ArrayList<>(result);
    }

    private Long resolveHomeId(Long userId, Long homeId) {
        if (homeId != null) {
            return homeId;
        }
        List<OmeHomeDO> homes = homeService.getHomeListByUserId(userId);
        return homes.isEmpty() ? null : homes.get(0).getId();
    }
}
