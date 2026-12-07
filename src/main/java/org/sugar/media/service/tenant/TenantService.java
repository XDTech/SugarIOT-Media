package org.sugar.media.service.tenant;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.lang.Console;
import cn.hutool.core.util.ObjectUtil;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.sugar.media.beans.ResponseBean;
import org.sugar.media.beans.UserBean;
import org.sugar.media.enums.RoleEnum;
import org.sugar.media.enums.UserStatusEnum;
import org.sugar.media.model.TenantModel;
import org.sugar.media.model.UserModel;
import org.sugar.media.repository.TenantRepo;
import org.sugar.media.service.user.UserService;
import org.sugar.media.utils.SecurityUtils;

import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Date:2024/12/18 18:15:15
 * Author：Tobin
 * Description:
 */

@Service
public class TenantService {

    @Autowired
    private TenantRepo tenantRepo;


    private static final int MAX_RETRY = 100;

    @Resource
    private UserService userService;
    private final SecurityUtils securityUtils = new SecurityUtils();

    public Optional<TenantModel> getTenant(Long id) {
        return this.tenantRepo.findById(id);
    }


    public TenantModel getTenant(Integer tenantCode) {
        return this.tenantRepo.findByCode(tenantCode);
    }

    public void createRoot() {
        TenantModel tenant = this.getTenant(100000);
        if (tenant == null) {

            TenantModel tenantModel = new TenantModel();
            tenantModel.setCode(100000);
            tenantModel.setName("系统租户");
            tenantModel.setCreditCode("10000");

            tenant = this.tenantRepo.save(tenantModel);

        }


        UserModel user = this.userService.getUser("root", tenant.getId());
        if (user != null) {
            return;
        }
        UserModel newUser = new UserModel();

        newUser.setTenantId(tenant.getId());
        newUser.setTenantCode(tenant.getCode());
        newUser.setEmail("944192161@qq.com");
        newUser.setPassword("Smile100");
        newUser.setStatus(UserStatusEnum.normal);
        newUser.setName("root");
        newUser.setUsername("root");
        newUser.setPhone("15653646089");
        // 生成加密盐
        String salt = this.securityUtils.createSecuritySalt();

        newUser.setSalt(salt);
        // 生成密码

        String pwd = this.securityUtils.shaEncode(newUser.getPassword() + salt);

        newUser.setPassword(pwd);
        newUser.setRole(RoleEnum.platform_admin);
        this.userService.createMUser(newUser);

    }

    /**
     * 生成6位租户编码
     */
    public int generateTenantCode() {

        for (int i = 0; i < MAX_RETRY; i++) {
            // 生成100000~999999之间的随机数
            int code = ThreadLocalRandom.current().nextInt(100000, 1000000);

            // 只有数据库中【不存在】该编码时才返回（存在则重试）
            if (ObjectUtil.isEmpty(this.getTenant(code))) {
                return code;
            }
        }

        throw new IllegalStateException("租户编码生成失败，请稍后重试");
    }

    /**
     * 创建租户：调用 {@link #generateTenantCode()} 生成唯一编码后落库，
     * 并同步创建该租户的管理员账号（账号名为租户名称，默认密码 smile100）。
     *
     * @param name       租户名称（同时作为管理员账号名）
     * @param creditCode 统一社会信用代码（可为空）
     * @return 已保存的租户（含生成的 code）
     */
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public TenantModel createTenant(String name, String creditCode) {
        // 校验1：租户名称唯一
        if (ObjectUtil.isNotEmpty(this.tenantRepo.findByName(name))) {
            throw new IllegalArgumentException("租户名称已存在：" + name);
        }

        TenantModel tenantModel = new TenantModel();
        tenantModel.setCode(this.generateTenantCode());
        tenantModel.setName(name);
        tenantModel.setCreditCode(creditCode);
        TenantModel savedTenant = this.tenantRepo.save(tenantModel);

        // 校验2：账号唯一（同一租户下用户名不可重复）
        // 账号名即租户名，新租户下理论上不会有同名账号，这里显式校验以保持健壮
        if (ObjectUtil.isNotEmpty(this.userService.getUser(name, savedTenant.getId()))) {
            throw new IllegalArgumentException("账号已存在：" + name);
        }

        // 同步创建租户管理员账号：账号用租户名称，默认密码 smile100（加盐 SHA 后落库）
        UserModel adminUser = new UserModel();
        adminUser.setUsername(name);
        adminUser.setName(name);
        adminUser.setTenantId(savedTenant.getId());
        adminUser.setTenantCode(savedTenant.getCode());
        adminUser.setStatus(UserStatusEnum.normal);
        adminUser.setRole(RoleEnum.tenant_admin);

        String salt = this.securityUtils.createSecuritySalt();
        adminUser.setSalt(salt);
        adminUser.setPassword(this.securityUtils.shaEncode("smile100" + salt));
        this.userService.createMUser(adminUser);

        return savedTenant;
    }


}
