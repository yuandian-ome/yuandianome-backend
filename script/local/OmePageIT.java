import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.tenant.config.TenantProperties;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantDatabaseInterceptor;
import cn.iocoder.yudao.module.ome.controller.admin.ops.*;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.admin.*;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceShadowServiceImpl;
import cn.iocoder.yudao.module.system.service.permission.RoleServiceImpl;
import com.baomidou.mybatisplus.core.*;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.*;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.access.AccessDeniedException;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.*;
import java.sql.Connection;
import java.lang.reflect.*;
import java.util.*;

@EnableMethodSecurity
public class OmePageIT {
    private static final MybatisConfiguration config = new MybatisConfiguration();
    private static final Map<Class<?>, Object> beans = new HashMap<>();
    private static final OmePageIT permissions = new OmePageIT();
    private String granted;
    private static boolean explain;

    @Intercepts(@Signature(type = StatementHandler.class, method = "prepare",
            args = {Connection.class, Integer.class}))
    public static class Plans implements Interceptor {
        public Object intercept(Invocation invocation) throws Throwable {
            if (explain) {
                StatementHandler handler = (StatementHandler) invocation.getTarget();
                String sql = handler.getBoundSql().getSql();
                if (sql.contains("ORDER BY") || sql.toUpperCase().contains("COUNT(")) {
                    Connection connection = (Connection) invocation.getArgs()[0];
                    try (var plan = connection.prepareStatement("EXPLAIN " + sql)) {
                        handler.getParameterHandler().setParameters(plan);
                        try (var rows = plan.executeQuery()) {
                            if (rows.next()) {
                                if (Set.of("fs", "obs").contains(rows.getString("table"))
                                        && !"idx_admin_page".equals(rows.getString("key"))) {
                                    throw new AssertionError("missing page index: " + rows.getString("table"));
                                }
                                System.out.printf("PLAN %s %s key=%s rows=%d %s%n", rows.getString("table"),
                                        rows.getString("type"), rows.getString("key"), rows.getLong("rows"),
                                        rows.getString("Extra"));
                            }
                        }
                    }
                }
            }
            return invocation.proceed();
        }
    }

    public boolean hasPermission(String permission) {
        return permission.equals(granted);
    }

    private static void bind(Object target, SqlSession session) throws Exception {
        for (Field field : target.getClass().getDeclaredFields()) {
            Class<?> type = field.getType();
            Object dependency = beans.get(type);
            if (type.getSimpleName().endsWith("Mapper") && type.isInterface()) {
                if (!config.hasMapper(type)) config.addMapper(type);
                dependency = session.getMapper(type);
            }
            if (dependency != null) {
                field.setAccessible(true);
                field.set(target, dependency);
            }
        }
    }

    private static List<?> check(Object controller, Method method, int page, int size,
                                 String keyword, int expected) throws Exception {
        String key = method.getName().equals("getDeadPage") ? "user" : "keyword";
        Map<String, String> query = keyword == null ? Map.of() : Map.of(key, keyword);
        Object filter = method.getParameterTypes()[2] == String.class ? keyword : query;
        CommonResult<?> result = (CommonResult<?>) method.invoke(controller, page, size, filter);
        Map<?, ?> data = (Map<?, ?>) result.getData();
        List<?> rows = (List<?>) data.get("list");
        if (method.getName().equals("getDevicesPage") && !List.of().equals(data.get("shadows"))) {
            throw new AssertionError("unexpected shadows");
        }
        int limit = Math.max(1, Math.min(100, size));
        int count = Math.max(0, Math.min(limit, expected - (Math.max(1, page) - 1) * limit));
        if (((Number) data.get("total")).intValue() != expected || rows.size() != count) {
            throw new AssertionError("keyword=" + keyword + " expected=" + expected
                    + " actual=" + data.get("total") + " rows=" + rows.size());
        }
        return rows;
    }

    private static void verify(Object controller, Method method) throws Exception {
        TenantContextHolder.setTenantId(881L);
        permissions.granted = null;
        try {
            check(controller, method, 1, 2, null, 3);
            throw new AssertionError("permission not enforced");
        } catch (InvocationTargetException denied) {
            if (!(denied.getCause() instanceof AccessDeniedException)) throw denied;
        }
        String resource = switch (method.getName()) {
            case "getDeadPage", "getStagesPage", "getPipelinePage" -> "pipeline";
            case "getFramePage", "getSessionPage" -> "session";
            case "getInstallPage" -> "shadow";
            case "getPendingPage" -> "clarification";
            case "getFamiliesPage" -> "home";
            case "getStaffPage", "getPrivacyPage", "getOtaPage", "getEventPage" ->
                    method.getName().substring(3, method.getName().length() - 4).toLowerCase(Locale.ROOT);
            default -> method.getName().substring(3, method.getName().length() - 5).toLowerCase(Locale.ROOT);
        };
        permissions.granted = "ome:admin:" + resource + ":query";
        List<?> first = check(controller, method, 1, 2, null, 3);
        List<?> second = check(controller, method, 2, 2, null, 3);
        if (!Collections.disjoint(first, second)) throw new AssertionError("overlap");
        check(controller, method, 3, 2, null, 3);
        if (!method.getName().equals("getStagesPage")) {
            check(controller, method, 1, 2, "no_match_999999", 0);
            check(controller, method, 1, 2, "81002", 1);
        }
        if (method.getName().equals("getEventPage")) {
            for (String tier : List.of("high", "mid", "low")) {
                CommonResult<?> result = (CommonResult<?>) method.invoke(controller, 1, 10, Map.of("tier", tier));
                Map<?, ?> data = (Map<?, ?>) result.getData();
                List<?> rows = (List<?>) data.get("list");
                int required = switch (tier) {
                    case "high" -> 90;
                    case "mid" -> 60;
                    default -> 59;
                };
                if (((Number) data.get("total")).intValue() != 1 || rows.size() != 1 ||
                        ((Number) ((Map<?, ?>) rows.get(0)).get("conf")).intValue() != required) {
                    throw new AssertionError("tier: " + tier);
                }
            }
        }
        TenantContextHolder.setTenantId(882L);
        check(controller, method, 1, 2, null, 1);
        if (Set.of("getSessionPage", "getEventPage").contains(method.getName())) {
            TenantContextHolder.setTenantId(883L);
            check(controller, method, 0, 500, null, 1000);
            explain = true;
            try {
                check(controller, method, 30, 30, null, 1000);
            } finally {
                explain = false;
            }
        }
    }

    public static void main(String[] args) throws Exception {
        var source = new UnpooledDataSource("com.mysql.cj.jdbc.Driver",
                "jdbc:mysql://127.0.0.1:33879/ome_page_test_final", "root", "");
        com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils.getGlobalConfig(config)
                .setMetaObjectHandler(new cn.iocoder.yudao.framework.mybatis.core.handler.DefaultDBFieldHandler());
        config.setEnvironment(new Environment("mysql", new JdbcTransactionFactory(), source));
        var plugins = new MybatisPlusInterceptor();
        plugins.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantDatabaseInterceptor(new TenantProperties())));
        plugins.addInnerInterceptor(new PaginationInnerInterceptor());
        config.addInterceptor(new Plans());
        config.addInterceptor(plugins);
        var factory = new MybatisSqlSessionFactoryBuilder().build(config);
        try (var session = factory.openSession(); var context = new AnnotationConfigApplicationContext()) {
            beans.put(SecurityFrameworkService.class, Proxy.newProxyInstance(OmePageIT.class.getClassLoader(),
                    new Class<?>[]{SecurityFrameworkService.class}, (proxy, method, params) ->
                            method.getName().equals("hasPermission") && permissions.hasPermission((String) params[0])));
            for (Object bean : List.of(new OmeProperties(), new OmeOpsSettingServiceImpl(),
                    new OmeDeviceShadowServiceImpl(), new RoleServiceImpl(),
                    new OmeAdminServiceImpl(), new OmeAdminRbacServiceImpl())) {
                bind(bean, session);
                beans.put(bean.getClass(), bean);
                for (Class<?> type : bean.getClass().getInterfaces()) beans.put(type, bean);
            }
            context.getBeanFactory().registerSingleton("ss", permissions);
            context.getBeanFactory().registerSingleton("adminService", beans.get(OmeAdminService.class));
            context.getBeanFactory().registerSingleton("rbacService", beans.get(OmeAdminRbacService.class));
            context.register(OmePageIT.class);
            for (Class<?> type : List.of(OmeAdminController.class, OmeAdminStaffController.class)) {
                context.registerBean(type);
            }
            context.refresh();
            int passed = 0;
            for (Class<?> type : List.of(OmeAdminController.class, OmeAdminStaffController.class)) {
                Object controller = context.getBean(type);
                for (Method method : type.getDeclaredMethods()) {
                    if (!method.getName().endsWith("Page")) continue;
                    try {
                        verify(controller, method);
                        passed++;
                    } catch (Throwable failure) {
                        while (failure.getCause() != null) failure = failure.getCause();
                        System.out.println("FAIL " + method.getName() + " " + failure.toString().split("\\n")[0]);
                    }
                }
            }
            System.out.println("PASSED " + passed + "/24");
            if (passed != 24) throw new AssertionError("Pagination checks failed");
        } finally {
            TenantContextHolder.clear();
        }
    }
}
