package cn.iocoder.yudao.module.ome.service.commerce;

import cn.iocoder.yudao.module.ome.dal.dataobject.commerce.OmeShoppingListDO;

import java.util.List;
import java.util.Map;

public interface OmeShoppingListService {

    /**
     * 当前购物车：清单、食材项与待确认购买请求。
     */
    Map<String, Object> getCurrent(Long userId, Long homeId);

    /**
     * 查询待用户确认的购买请求（过期自动失效）。
     */
    Map<String, Object> getPending(Long userId, Long homeId);

    /**
     * 发起购买确认：只生成待确认请求，不写入购物车、更不下单。
     */
    Map<String, Object> requestPurchase(Long userId, Long homeId, List<String> items, String source);

    /**
     * 用户同意购买：仅把食材加入购物车，不创建订单。
     */
    Map<String, Object> confirmPurchase(Long userId, Long homeId, Long confirmId);

    /**
     * 用户拒绝购买：取消待确认请求，不写入购物车。
     */
    Map<String, Object> cancelPurchase(Long userId, Long homeId, Long confirmId);

    /**
     * 手动添加食材到购物车。
     */
    Map<String, Object> addCartItem(Long userId, Long homeId, String name);

    /**
     * 勾选 / 取消勾选购物车食材。
     */
    Map<String, Object> updateItemChecked(Long userId, Long homeId, Long itemId, boolean checked);

    /**
     * 移除购物车食材。
     */
    Map<String, Object> removeItem(Long userId, Long homeId, Long itemId);

    /**
     * 兼容旧接口：按缺料发起购买确认（不会直接写入购物车）。
     */
    Map<String, Object> generate(Long userId, Long homeId, List<String> missing);

    void addItem(Long userId, Long homeId, String name);

}
