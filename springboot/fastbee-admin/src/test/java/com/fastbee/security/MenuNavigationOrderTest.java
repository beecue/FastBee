package com.fastbee.security;

import com.fastbee.common.core.domain.entity.SysMenu;
import com.fastbee.system.service.impl.SysMenuServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class MenuNavigationOrderTest {
    @Test
    public void exposesOrderOfDirectoriesPagesAndWrappedTopLevelLinks() {
        SysMenuServiceImpl service = new SysMenuServiceImpl();
        List<SysMenu> menus = List.of(
            menu(1, 0, "M", "iot-platform", 0),
            menu(2, 0, "C", "overview", 2),
            menu(3, 0, "M", "https://example.invalid/", 10),
            menu(4, 1, "M", "iot", 4),
            menu(5, 4, "C", "device", 7)
        );
        JsonNode routes = new ObjectMapper().valueToTree(service.buildMenus(service.getChildPerms(menus, 0)));
        assertEquals(0, routes.at("/0/orderNum").asInt(-1));
        assertEquals(4, routes.at("/0/children/0/orderNum").intValue());
        assertEquals(7, routes.at("/0/children/0/children/0/orderNum").intValue());
        // 顶级页面和内链都有一层布局包装，前端展开包装后仍需原始排序值。
        for (int i = 1; i <= 2; i++) {
            int order = menus.get(i).getOrderNum();
            assertEquals(order, routes.get(i).path("orderNum").intValue());
            assertEquals(order, routes.get(i).at("/children/0/orderNum").intValue());
        }
    }

    private SysMenu menu(long id, long parent, String type, String path, int order) {
        SysMenu menu = new SysMenu();
        menu.setMenuId(id);
        menu.setParentId(parent);
        menu.setMenuName(path);
        menu.setMenuType(type);
        menu.setPath(path);
        menu.setOrderNum(order);
        menu.setIsFrame("1");
        if ("C".equals(type)) {
            menu.setComponent(path + "/index");
        }
        return menu;
    }
}
