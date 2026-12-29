package cn.iocoder.yudao.module.ome.controller.app.order;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.ome.controller.app.order.vo.AppOmeOrderCreateReqVO;
import cn.iocoder.yudao.module.ome.controller.app.order.vo.AppOmeOrderItemRespVO;
import cn.iocoder.yudao.module.ome.controller.app.order.vo.AppOmeOrderPreviewReqVO;
import cn.iocoder.yudao.module.ome.controller.app.order.vo.AppOmeOrderRespVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeOrderDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeOrderItemDO;
import cn.iocoder.yudao.module.ome.dal.mysql.order.OmeOrderItemMapper;
import cn.iocoder.yudao.module.ome.service.order.OmeOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertList;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

@Tag(name = "用户 App - 订单")
@RestController
@RequestMapping("/ome/order")
@Validated
public class AppOmeOrderController {

    @Resource
    private OmeOrderService orderService;
    @Resource
    private OmeOrderItemMapper orderItemMapper;

    @GetMapping("/list")
    @Operation(summary = "获得订单列表")
    public CommonResult<List<AppOmeOrderRespVO>> getOrderList() {
        return success(buildOrders(orderService.getOrderList(getLoginUserId())));
    }

    @GetMapping("/get")
    @Operation(summary = "获得订单详情")
    @Parameter(name = "id", description = "编号", required = true)
    public CommonResult<AppOmeOrderRespVO> getOrder(@RequestParam("id") Long id) {
        return success(buildOrders(List.of(orderService.getOrder(getLoginUserId(), id))).get(0));
    }

    @PostMapping({"/preview", "/calc"})
    @Operation(summary = "结算预览：商品金额、配送费、可用优惠券与实付金额")
    public CommonResult<Map<String, Object>> previewOrder(@RequestBody AppOmeOrderPreviewReqVO reqVO) {
        return success(orderService.previewOrder(getLoginUserId(), reqVO));
    }

    @PostMapping({"", "/create"})
    @Operation(summary = "提交订单")
    public CommonResult<AppOmeOrderRespVO> createOrder(@RequestBody AppOmeOrderCreateReqVO reqVO) {
        OmeOrderDO order = orderService.createOrder(getLoginUserId(), reqVO);
        return success(buildOrders(List.of(order)).get(0));
    }

    @PutMapping("/pay")
    @Operation(summary = "支付订单")
    public CommonResult<Boolean> pay(@RequestParam("id") Long id) {
        orderService.payOrder(getLoginUserId(), id);
        return success(true);
    }

    @PutMapping("/cancel")
    @Operation(summary = "取消订单")
    public CommonResult<Boolean> cancel(@RequestParam("id") Long id) {
        orderService.cancelOrder(getLoginUserId(), id);
        return success(true);
    }

    @PutMapping("/confirm")
    @Operation(summary = "确认收货")
    public CommonResult<Boolean> confirm(@RequestParam("id") Long id) {
        orderService.confirmOrder(getLoginUserId(), id);
        return success(true);
    }

    @GetMapping("/platforms")
    @Operation(summary = "获得支持的买菜平台")
    public CommonResult<List<Map<String, Object>>> getPlatforms() {
        return success(orderService.getPlatforms());
    }

    @GetMapping("/logistics")
    @Operation(summary = "获得订单物流进度")
    public CommonResult<Map<String, Object>> getLogistics(@RequestParam("id") Long id) {
        return success(orderService.getLogistics(getLoginUserId(), id));
    }

    private List<AppOmeOrderRespVO> buildOrders(List<OmeOrderDO> orders) {
        if (CollUtil.isEmpty(orders)) {
            return Collections.emptyList();
        }
        List<OmeOrderItemDO> items = orderItemMapper.selectListByOrderIds(convertList(orders, OmeOrderDO::getId));
        Map<Long, List<OmeOrderItemDO>> itemMap = items.stream().collect(Collectors.groupingBy(OmeOrderItemDO::getOrderId));
        return orders.stream().map(order -> {
            AppOmeOrderRespVO vo = BeanUtils.toBean(order, AppOmeOrderRespVO.class);
            List<OmeOrderItemDO> orderItems = itemMap.getOrDefault(order.getId(), Collections.emptyList());
            vo.setItems(BeanUtils.toBean(orderItems, AppOmeOrderItemRespVO.class));
            // 商品摘要由订单项动态拼接，不落冗余文本列
            vo.setItemsText(orderItems.stream().map(OmeOrderItemDO::getName)
                    .filter(Objects::nonNull).collect(Collectors.joining("、")));
            fillReceiverSnapshot(vo, order.getPayloadJson());
            return vo;
        }).toList();
    }

    @SuppressWarnings("unchecked")
    private void fillReceiverSnapshot(AppOmeOrderRespVO vo, String payloadJson) {
        if (StrUtil.isBlank(payloadJson)) {
            return;
        }
        try {
            Map<String, Object> payload = JsonUtils.parseMap(payloadJson);
            Object addressRaw = payload == null ? null : payload.get("address");
            if (addressRaw instanceof Map<?, ?> address) {
                Object name = address.get("name");
                Object mobile = address.get("mobile");
                Object detail = address.get("detailAddress");
                vo.setReceiverName(name == null ? null : String.valueOf(name));
                vo.setReceiverMobile(mobile == null ? null : String.valueOf(mobile));
                vo.setReceiverAddress(detail == null ? null : String.valueOf(detail));
            }
        } catch (Exception ignored) {
            // 历史订单 payload 可能不是标准 JSON，忽略即可
        }
    }

}
