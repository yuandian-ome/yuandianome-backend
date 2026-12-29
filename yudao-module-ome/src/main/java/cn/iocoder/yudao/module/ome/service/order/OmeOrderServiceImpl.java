package cn.iocoder.yudao.module.ome.service.order;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.member.api.address.MemberAddressApi;
import cn.iocoder.yudao.module.member.api.address.dto.MemberAddressRespDTO;
import cn.iocoder.yudao.module.ome.controller.admin.order.vo.OmeOrderPageReqVO;
import cn.iocoder.yudao.module.ome.controller.app.order.vo.AppOmeOrderCreateReqVO;
import cn.iocoder.yudao.module.ome.controller.app.order.vo.AppOmeOrderItemReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.commerce.OmeShoppingItemDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.commerce.OmeShoppingListDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeCouponDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeOrderDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeOrderItemDO;
import cn.iocoder.yudao.module.ome.dal.mysql.commerce.OmeShoppingItemMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.commerce.OmeShoppingListMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.order.OmeOrderItemMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.order.OmeOrderMapper;
import cn.iocoder.yudao.module.ome.enums.OmeEventTopicConstants;
import cn.iocoder.yudao.module.ome.service.event.OmeDomainEventPublisher;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.ORDER_ADDRESS_NOT_EXISTS;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.ORDER_ADDRESS_REQUIRED;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.ORDER_ITEMS_EMPTY;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.ORDER_NOT_EXISTS;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.ORDER_PLATFORM_UNSUPPORTED;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.ORDER_STATUS_INVALID;

@Service
@Validated
public class OmeOrderServiceImpl implements OmeOrderService {

    private static final DateTimeFormatter ORDER_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final BigDecimal DEFAULT_PRICE = new BigDecimal("9.90");

    private static final Map<String, BigDecimal> DEFAULT_PRICES = new LinkedHashMap<>();

    static {
        DEFAULT_PRICES.put("牛奶", new BigDecimal("12.80"));
        DEFAULT_PRICES.put("鸡蛋", new BigDecimal("14.60"));
        DEFAULT_PRICES.put("生菜", new BigDecimal("4.50"));
        DEFAULT_PRICES.put("番茄", new BigDecimal("18.60"));
        DEFAULT_PRICES.put("酸奶", new BigDecimal("14.00"));
        DEFAULT_PRICES.put("苹果", new BigDecimal("12.80"));
        DEFAULT_PRICES.put("蒜", new BigDecimal("6.90"));
        DEFAULT_PRICES.put("土豆", new BigDecimal("5.80"));
        DEFAULT_PRICES.put("青椒", new BigDecimal("4.80"));
        DEFAULT_PRICES.put("豆腐", new BigDecimal("3.50"));
        DEFAULT_PRICES.put("青菜", new BigDecimal("4.80"));
        DEFAULT_PRICES.put("猪肉", new BigDecimal("22.80"));
        DEFAULT_PRICES.put("鸡胸肉", new BigDecimal("16.80"));
        DEFAULT_PRICES.put("洋葱", new BigDecimal("4.50"));
        DEFAULT_PRICES.put("胡萝卜", new BigDecimal("4.50"));
        DEFAULT_PRICES.put("黄瓜", new BigDecimal("4.80"));
        DEFAULT_PRICES.put("辣椒", new BigDecimal("6.80"));
        DEFAULT_PRICES.put("葱", new BigDecimal("3.50"));
        DEFAULT_PRICES.put("姜", new BigDecimal("5.80"));
        DEFAULT_PRICES.put("白菜", new BigDecimal("4.50"));
        DEFAULT_PRICES.put("油麦菜", new BigDecimal("4.80"));
        DEFAULT_PRICES.put("菠菜", new BigDecimal("5.80"));
        DEFAULT_PRICES.put("牛肉", new BigDecimal("38.80"));
        DEFAULT_PRICES.put("虾", new BigDecimal("29.80"));
        DEFAULT_PRICES.put("鱼", new BigDecimal("19.80"));
        DEFAULT_PRICES.put("香蕉", new BigDecimal("6.80"));
        DEFAULT_PRICES.put("橙子", new BigDecimal("8.80"));
        DEFAULT_PRICES.put("梨", new BigDecimal("7.80"));
        DEFAULT_PRICES.put("葡萄", new BigDecimal("15.80"));
        DEFAULT_PRICES.put("草莓", new BigDecimal("19.90"));
        DEFAULT_PRICES.put("豆浆", new BigDecimal("5.50"));
        DEFAULT_PRICES.put("面包", new BigDecimal("12.80"));
        DEFAULT_PRICES.put("奶酪", new BigDecimal("18.80"));
        DEFAULT_PRICES.put("米", new BigDecimal("6.80"));
        DEFAULT_PRICES.put("面条", new BigDecimal("5.50"));
        DEFAULT_PRICES.put("酱油", new BigDecimal("9.90"));
        DEFAULT_PRICES.put("醋", new BigDecimal("7.90"));
        DEFAULT_PRICES.put("盐", new BigDecimal("2.50"));
        DEFAULT_PRICES.put("糖", new BigDecimal("5.50"));
    }

    @Resource
    private OmeOrderMapper orderMapper;
    @Resource
    private OmeOrderItemMapper orderItemMapper;
    @Resource
    private OmeCouponService couponService;
    @Resource
    private OmeShoppingListMapper shoppingListMapper;
    @Resource
    private OmeShoppingItemMapper shoppingItemMapper;
    @Resource
    private OmeHomeService homeService;
    @Resource
    private MemberAddressApi memberAddressApi;
    @Resource
    private OmeDomainEventPublisher eventPublisher;

    @Override
    public PageResult<OmeOrderDO> getOrderPage(OmeOrderPageReqVO reqVO) {
        return orderMapper.selectPage(reqVO);
    }

    @Override
    public List<OmeOrderDO> getOrderList(Long userId) {
        return orderMapper.selectListByUserId(userId);
    }

    @Override
    public OmeOrderDO getOrder(Long userId, Long id) {
        OmeOrderDO order = orderMapper.selectById(id);
        if (order == null || !userId.equals(order.getUserId())) {
            throw exception(ORDER_NOT_EXISTS);
        }
        return order;
    }

    @Override
    public void updateStatus(Long userId, Long id, String status) {
        if ("shipping".equals(status)) {
            payOrder(userId, id);
            return;
        }
        if ("cancelled".equals(status)) {
            cancelOrder(userId, id);
            return;
        }
        if ("done".equals(status)) {
            confirmOrder(userId, id);
            return;
        }
        throw exception(ORDER_STATUS_INVALID);
    }

    @Override
    public Map<String, Object> previewOrder(Long userId, AppOmeOrderCreateReqVO reqVO) {
        ResolvedOrder resolved = resolveOrder(userId, reqVO, false);
        String platform = resolvePlatform(reqVO.getPlatform());
        BigDecimal freight = OmeOrderPlatformCatalog.freightOf(platform, resolved.goodsAmount());
        List<OmeCouponDO> usableCoupons = couponService.getUsableCoupons(userId, platform, resolved.goodsAmount());
        OmeCouponDO selectedCoupon = null;
        if (reqVO.getCouponId() != null) {
            for (OmeCouponDO coupon : usableCoupons) {
                if (reqVO.getCouponId().equals(coupon.getId())) {
                    selectedCoupon = coupon;
                    break;
                }
            }
        }
        BigDecimal discount = computeDiscount(selectedCoupon, resolved.goodsAmount());
        BigDecimal amount = computePayable(resolved.goodsAmount(), freight, discount);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("platform", platform);
        result.put("platforms", getPlatforms());
        result.put("homeId", reqVO.getHomeId());
        result.put("items", resolved.items().stream().map(this::itemToMap).toList());
        result.put("goodsAmount", scale(resolved.goodsAmount()));
        result.put("freight", scale(freight));
        result.put("discountAmount", scale(discount));
        result.put("amount", scale(amount));
        result.put("selectedCouponId", selectedCoupon == null ? null : selectedCoupon.getId());
        result.put("coupons", usableCoupons.stream().map(this::couponToMap).toList());
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OmeOrderDO createOrder(Long userId, AppOmeOrderCreateReqVO reqVO) {
        ResolvedOrder resolved = resolveOrder(userId, reqVO, true);
        if (resolved.items().isEmpty()) {
            throw exception(ORDER_ITEMS_EMPTY);
        }
        if (reqVO.getAddressId() == null) {
            throw exception(ORDER_ADDRESS_REQUIRED);
        }
        MemberAddressRespDTO address = memberAddressApi.getAddress(reqVO.getAddressId(), userId);
        if (address == null) {
            throw exception(ORDER_ADDRESS_NOT_EXISTS);
        }
        String platform = resolvePlatform(reqVO.getPlatform());
        BigDecimal freight = OmeOrderPlatformCatalog.freightOf(platform, resolved.goodsAmount());

        OmeCouponDO coupon = null;
        BigDecimal discount = BigDecimal.ZERO;
        if (reqVO.getCouponId() != null) {
            coupon = couponService.validateForOrder(userId, reqVO.getCouponId(), platform, resolved.goodsAmount());
            discount = computeDiscount(coupon, resolved.goodsAmount());
        }
        BigDecimal amount = computePayable(resolved.goodsAmount(), freight, discount);

        Map<String, Object> addressSnapshot = new LinkedHashMap<>();
        addressSnapshot.put("name", address.getName());
        addressSnapshot.put("mobile", address.getMobile());
        addressSnapshot.put("detailAddress", address.getDetailAddress());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("address", addressSnapshot);
        payload.put("goodsAmount", scale(resolved.goodsAmount()));
        payload.put("remark", StrUtil.trimToEmpty(reqVO.getRemark()));
        if (coupon != null) {
            payload.put("couponTitle", coupon.getTitle());
        }

        OmeOrderDO order = OmeOrderDO.builder()
                .userId(userId)
                .orderNo(generateOrderNo())
                .platform(platform)
                .channel(platform)
                .status("unpaid")
                .amount(scale(amount))
                .freight(scale(freight))
                .discountAmount(scale(discount))
                .couponId(coupon == null ? null : coupon.getId())
                .couponTitle(coupon == null ? null : coupon.getTitle())
                .addressId(address.getId())
                .payloadJson(JsonUtils.toJsonString(payload))
                .commission(scale(resolved.goodsAmount()
                        .multiply(OmeOrderPlatformCatalog.commissionRateOf(platform))))
                .jumpStatus("pending")
                .verifyStatus("unverified")
                .build();
        orderMapper.insert(order);

        for (ResolvedItem item : resolved.items()) {
            orderItemMapper.insert(OmeOrderItemDO.builder()
                    .orderId(order.getId())
                    .name(item.name())
                    .spec(item.spec())
                    .qty(item.qty())
                    .price(scale(item.price()))
                    .icon(item.icon())
                    .build());
        }

        if (coupon != null) {
            couponService.markUsed(coupon.getId(), order.getId());
        }
        // 已下单的购物车食材从购物车移除，避免重复下单
        for (Long cartItemId : resolved.cartItemIds()) {
            shoppingItemMapper.deleteById(cartItemId);
        }
        eventPublisher.publish(OmeEventTopicConstants.ORDER_UPDATED, null,
                Map.of("orderId", order.getId(), "orderNo", order.getOrderNo(),
                        "status", order.getStatus(), "userId", userId));
        if (!resolved.cartItemIds().isEmpty()) {
            eventPublisher.publish(OmeEventTopicConstants.SHOPPING_LIST_UPDATED, null,
                    Map.of("homeId", resolved.homeId() == null ? 0L : resolved.homeId(),
                            "removedItemIds", resolved.cartItemIds()));
        }
        return order;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void payOrder(Long userId, Long id) {
        OmeOrderDO order = getOrder(userId, id);
        if (!"unpaid".equals(order.getStatus())) {
            throw exception(ORDER_STATUS_INVALID);
        }
        OmeOrderDO update = new OmeOrderDO();
        update.setId(order.getId());
        update.setStatus("shipping");
        update.setJumpStatus("done");
        update.setVerifyStatus("pending_ship");
        orderMapper.updateById(update);
        eventPublisher.publish(OmeEventTopicConstants.ORDER_UPDATED, null,
                Map.of("orderId", order.getId(), "orderNo", order.getOrderNo(),
                        "status", "shipping", "action", "pay"));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelOrder(Long userId, Long id) {
        OmeOrderDO order = getOrder(userId, id);
        if (!"unpaid".equals(order.getStatus()) && !"shipping".equals(order.getStatus())) {
            throw exception(ORDER_STATUS_INVALID);
        }
        OmeOrderDO update = new OmeOrderDO();
        update.setId(order.getId());
        update.setStatus("cancelled");
        update.setJumpStatus("cancelled");
        update.setVerifyStatus("unverified");
        orderMapper.updateById(update);
        if (order.getCouponId() != null) {
            couponService.restoreCoupon(order.getCouponId(), order.getId());
        }
        eventPublisher.publish(OmeEventTopicConstants.ORDER_UPDATED, null,
                Map.of("orderId", order.getId(), "orderNo", order.getOrderNo(),
                        "status", "cancelled", "action", "cancel"));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void confirmOrder(Long userId, Long id) {
        OmeOrderDO order = getOrder(userId, id);
        if (!"shipping".equals(order.getStatus()) && !"receiving".equals(order.getStatus())) {
            throw exception(ORDER_STATUS_INVALID);
        }
        OmeOrderDO update = new OmeOrderDO();
        update.setId(order.getId());
        update.setStatus("done");
        update.setVerifyStatus("verified");
        update.setVerifiedAt(LocalDateTime.now());
        update.setVerifiedBy(userId);
        orderMapper.updateById(update);
        eventPublisher.publish(OmeEventTopicConstants.ORDER_UPDATED, null,
                Map.of("orderId", order.getId(), "orderNo", order.getOrderNo(),
                        "status", "done", "action", "confirm"));
    }

    @Override
    public List<Map<String, Object>> getPlatforms() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (OmeOrderPlatformCatalog.Platform platform : OmeOrderPlatformCatalog.all().values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", platform.name());
            row.put("freight", scale(platform.freight()));
            row.put("deliveryText", platform.deliveryText());
            row.put("description", platform.description());
            list.add(row);
        }
        return list;
    }

    @Override
    public Map<String, Object> getLogistics(Long userId, Long id) {
        OmeOrderDO order = getOrder(userId, id);
        String status = order.getStatus();
        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(logisticsStep("订单已提交", formatTime(order.getCreateTime()), true, true));
        steps.add(logisticsStep("支付成功",
                "unpaid".equals(status) || "cancelled".equals(status) ? "等待支付" : "已支付",
                !"unpaid".equals(status) && !"cancelled".equals(status),
                "unpaid".equals(status)));
        if ("cancelled".equals(status)) {
            steps.add(logisticsStep("订单已取消", "订单已取消", true, false));
        } else {
            boolean delivering = "receiving".equals(status);
            boolean done = "done".equals(status);
            steps.add(logisticsStep("平台备货 / 骑手配送",
                    delivering ? "骑手正在配送中" : done ? "已送达" : "平台备货中",
                    delivering || done, "shipping".equals(status)));
            steps.add(logisticsStep("已签收", done ? "订单已完成" : "等待签收", done, false));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderId", order.getId());
        result.put("orderNo", order.getOrderNo());
        result.put("platform", order.getPlatform());
        result.put("status", status);
        result.put("steps", steps);
        return result;
    }

    private Map<String, Object> logisticsStep(String title, String desc, boolean finished, boolean current) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("title", title);
        step.put("desc", desc);
        step.put("finished", finished);
        step.put("current", current);
        return step;
    }

    private String formatTime(LocalDateTime time) {
        return time == null ? "" : time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    private String resolvePlatform(String platform) {
        String name = StrUtil.trim(platform);
        if (OmeOrderPlatformCatalog.find(name) == null) {
            throw exception(ORDER_PLATFORM_UNSUPPORTED);
        }
        return name;
    }

    private ResolvedOrder resolveOrder(Long userId, AppOmeOrderCreateReqVO reqVO, boolean forCreate) {
        List<ResolvedItem> items = new ArrayList<>();
        List<Long> cartItemIds = new ArrayList<>();
        Long resolvedHomeId = null;
        if (CollUtil.isNotEmpty(reqVO.getCartItemIds())) {
            Long homeId = resolveHomeId(userId, reqVO.getHomeId());
            homeService.validateHomeAccess(userId, homeId);
            OmeShoppingListDO list = shoppingListMapper.selectOpenByHomeId(homeId);
            if (list == null) {
                throw exception(ORDER_ITEMS_EMPTY);
            }
            Set<Long> wanted = new LinkedHashSet<>(reqVO.getCartItemIds());
            List<OmeShoppingItemDO> cartItems = shoppingItemMapper.selectListByListId(list.getId());
            for (OmeShoppingItemDO cartItem : cartItems) {
                if (!wanted.contains(cartItem.getId())) {
                    continue;
                }
                items.add(fromCartItem(cartItem));
                cartItemIds.add(cartItem.getId());
            }
            resolvedHomeId = homeId;
        } else if (CollUtil.isNotEmpty(reqVO.getItems())) {
            for (AppOmeOrderItemReqVO raw : reqVO.getItems()) {
                if (raw == null || StrUtil.isBlank(raw.getName())) {
                    continue;
                }
                String name = raw.getName().trim();
                int qty = raw.getQty() == null || raw.getQty() < 1 ? 1 : Math.min(raw.getQty(), 999);
                String spec = StrUtil.blankToDefault(raw.getSpec(), "1份");
                items.add(new ResolvedItem(name, spec, qty, priceOf(name), raw.getIcon()));
            }
        }
        if (items.isEmpty()) {
            throw exception(ORDER_ITEMS_EMPTY);
        }
        BigDecimal goodsAmount = items.stream()
                .map(item -> item.price().multiply(BigDecimal.valueOf(item.qty())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new ResolvedOrder(items, cartItemIds, resolvedHomeId, scale(goodsAmount));
    }

    private ResolvedItem fromCartItem(OmeShoppingItemDO cartItem) {
        String name = StrUtil.blankToDefault(StrUtil.trim(cartItem.getName()), "食材");
        BigDecimal quantity = cartItem.getQuantity() == null ? BigDecimal.ONE : cartItem.getQuantity();
        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            quantity = BigDecimal.ONE;
        }
        int qty = Math.max(1, quantity.setScale(0, RoundingMode.CEILING).intValue());
        String unit = StrUtil.blankToDefault(cartItem.getUnit(), "份");
        String spec = quantity.stripTrailingZeros().toPlainString() + unit;
        return new ResolvedItem(name, spec, qty, priceOf(name), null);
    }

    private Long resolveHomeId(Long userId, Long homeId) {
        if (homeId != null) {
            return homeId;
        }
        List<OmeHomeDO> homes = homeService.getHomeListByUserId(userId);
        if (CollUtil.isEmpty(homes)) {
            throw exception(ORDER_ITEMS_EMPTY);
        }
        return homes.get(0).getId();
    }

    private BigDecimal priceOf(String name) {
        BigDecimal price = DEFAULT_PRICES.get(name);
        return price == null ? DEFAULT_PRICE : price;
    }

    private BigDecimal computeDiscount(OmeCouponDO coupon, BigDecimal goodsAmount) {
        if (coupon == null || coupon.getAmount() == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal discount = coupon.getAmount();
        if (discount.compareTo(goodsAmount) > 0) {
            discount = goodsAmount;
        }
        return discount.max(BigDecimal.ZERO);
    }

    private BigDecimal computePayable(BigDecimal goodsAmount, BigDecimal freight, BigDecimal discount) {
        BigDecimal payable = goodsAmount.add(freight == null ? BigDecimal.ZERO : freight)
                .subtract(discount == null ? BigDecimal.ZERO : discount);
        return payable.max(BigDecimal.ZERO);
    }

    private BigDecimal scale(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    private String generateOrderNo() {
        for (int i = 0; i < 5; i++) {
            String orderNo = "YD" + LocalDateTime.now().format(ORDER_NO_TIME)
                    + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
            if (orderMapper.selectByOrderNo(orderNo) == null) {
                return orderNo;
            }
        }
        return "YD" + System.currentTimeMillis();
    }

    private Map<String, Object> itemToMap(ResolvedItem item) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", item.name());
        row.put("spec", item.spec());
        row.put("qty", item.qty());
        row.put("price", scale(item.price()));
        row.put("subtotal", scale(item.price().multiply(BigDecimal.valueOf(item.qty()))));
        row.put("icon", item.icon());
        return row;
    }

    private Map<String, Object> couponToMap(OmeCouponDO coupon) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", coupon.getId());
        row.put("platform", coupon.getPlatform());
        row.put("title", coupon.getTitle());
        row.put("amount", scale(coupon.getAmount()));
        row.put("threshold", scale(coupon.getThreshold()));
        row.put("expireDate", coupon.getExpireDate());
        return row;
    }

    private record ResolvedItem(String name, String spec, int qty, BigDecimal price, String icon) {
    }

    private record ResolvedOrder(List<ResolvedItem> items, List<Long> cartItemIds,
                                 Long homeId, BigDecimal goodsAmount) {
    }

}
