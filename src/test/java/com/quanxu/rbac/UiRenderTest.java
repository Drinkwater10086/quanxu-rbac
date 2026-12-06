package com.quanxu.rbac;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.quanxu.rbac.dao.AuditLogDao;
import com.quanxu.rbac.dao.PermissionRequestDao;
import com.quanxu.rbac.dao.PersonalGrantDao;
import com.quanxu.rbac.service.AuditQueryService;
import com.quanxu.rbac.service.AuditService;
import com.quanxu.rbac.service.PermissionRequestService;
import com.quanxu.rbac.service.PermissionReviewService;
import com.quanxu.rbac.service.PersonalGrantService;
import com.quanxu.rbac.service.Session;
import com.quanxu.rbac.ui.AssignmentPanel;
import com.quanxu.rbac.ui.AuditLogPanel;
import com.quanxu.rbac.ui.GrantPanel;
import com.quanxu.rbac.ui.RequestPanel;
import com.quanxu.rbac.ui.ReviewPanel;
import com.quanxu.rbac.ui.PermissionCatalogPanel;
import com.quanxu.rbac.ui.RolePanel;
import com.quanxu.rbac.ui.UserPanel;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 无头渲染三个管理面板：不依赖桌面会话，也能证明界面能构造、能布局、能画出内容，
 * 同时把 PNG 存到 target/ui-render 供报告引用。
 */
@DisplayName("界面渲染")
class UiRenderTest {
    private static final Path OUTPUT = Path.of("target", "ui-render");
    private static Fixture fixture;
    private Session admin;

    @BeforeAll
    static void init() throws Exception {
        fixture = new Fixture();
        Files.createDirectories(OUTPUT);
    }

    @BeforeEach
    void reset() throws Exception {
        fixture.reset();
        admin = fixture.admin();
    }

    @Test
    @DisplayName("用户管理面板")
    void rendersUserPanel() throws Exception {
        render("user-panel.png", new UserPanel(admin, fixture.users));
    }

    @Test
    @DisplayName("角色与权限面板")
    void rendersRolePanel() throws Exception {
        render("role-panel.png", new RolePanel(admin, fixture.roles));
    }

    @Test
    @DisplayName("角色分配面板")
    void rendersAssignmentPanel() throws Exception {
        render("assignment-panel.png", new AssignmentPanel(admin, fixture.assignments));
    }

    @Test
    @DisplayName("权限目录面板")
    void rendersPermissionCatalogPanel() throws Exception {
        render("permission-catalog-panel.png",
                new PermissionCatalogPanel(admin, fixture.catalog));
    }

    @Test
    @DisplayName("权限申请面板")
    void rendersRequestPanel() throws Exception {
        var audit = new AuditService();
        var service = new PermissionRequestService(fixture.database, fixture.permissionDao,
                fixture.permissions, new PermissionRequestDao(), audit);
        render("request-panel.png", new RequestPanel(admin, service));
    }

    @Test
    @DisplayName("权限审批面板")
    void rendersReviewPanel() throws Exception {
        var audit = new AuditService();
        var service = new PermissionReviewService(fixture.database, new PermissionRequestDao(),
                new PersonalGrantDao(), fixture.permissions, audit);
        render("review-panel.png", new ReviewPanel(admin, service));
    }

    @Test
    @DisplayName("个人授权面板")
    void rendersGrantPanel() throws Exception {
        var service = new PersonalGrantService(fixture.database, new PersonalGrantDao(),
                fixture.permissions, new AuditService());
        render("grant-panel.png", new GrantPanel(admin, service));
    }

    @Test
    @DisplayName("操作审计面板")
    void rendersAuditLogPanel() throws Exception {
        var service = new AuditQueryService(fixture.database, new AuditLogDao(), fixture.permissions);
        render("audit-panel.png", new AuditLogPanel(admin, service));
    }

    private void render(String fileName, JPanel panel) throws Exception {
        // 面板在构造时用 SwingWorker 异步取数，等一会儿再画，避免只画出空表头。
        Thread.sleep(1500);
        final BufferedImage[] image = new BufferedImage[1];
        SwingUtilities.invokeAndWait(() -> {
            panel.setSize(900, 460);
            layoutTree(panel);
            sizeTableHeaders(panel);
            layoutTree(panel);
            var buffer = new BufferedImage(900, 460, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = buffer.createGraphics();
            panel.printAll(graphics);
            graphics.dispose();
            image[0] = buffer;
        });
        File target = OUTPUT.resolve(fileName).toFile();
        ImageIO.write(image[0], "png", target);
        assertTrue(target.length() > 1_000, "导出的 PNG 应有实际内容：" + fileName);
        assertTrue(distinctColors(image[0]) > 3, "画面不应该是纯色：" + fileName);
    }

    private static void sizeTableHeaders(Container container) {
        if (container instanceof javax.swing.JTable table) {
            var header = table.getTableHeader();
            header.setSize(table.getWidth(), header.getPreferredSize().height);
            header.setLocation(0, 0);
        }
        for (Component child : container.getComponents()) {
            if (child instanceof Container nested) {
                sizeTableHeaders(nested);
            }
        }
    }

    private static void layoutTree(Container container) {
        container.doLayout();
        if (container instanceof javax.swing.JScrollPane scrollPane) {
            var header = scrollPane.getColumnHeader();
            if (header != null) {
                header.setSize(scrollPane.getWidth(),
                        header.getPreferredSize().height);
                if (header.getView() != null) {
                    header.getView().setSize(scrollPane.getWidth(),
                            header.getView().getPreferredSize().height);
                }
                layoutTree(header);
            }
        }
        for (Component child : container.getComponents()) {
            if (child instanceof Container nested) {
                layoutTree(nested);
            }
        }
    }

    private static int distinctColors(BufferedImage image) {
        var seen = new java.util.HashSet<Integer>();
        for (int y = 0; y < image.getHeight(); y += 7) {
            for (int x = 0; x < image.getWidth(); x += 7) {
                seen.add(image.getRGB(x, y));
            }
        }
        return seen.size();
    }
}

