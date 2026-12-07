package cc.feitwnd.controller.admin;

import cc.feitwnd.annotation.RateLimit;
import cc.feitwnd.dto.*;
import cc.feitwnd.result.Result;
import cc.feitwnd.service.system.AdminService;
import cc.feitwnd.vo.AdminLoginVO;
import cc.feitwnd.vo.AdminVO;
import cc.feitwnd.utils.IpUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 管理端管理员接口
 */
@RestController
@RequestMapping("/admin/admin")
@Slf4j
public class AdminController {

    @Autowired
    private AdminService adminService;

    /**
     * 发送验证码
     */
    @PostMapping("/sendCode")
    @RateLimit(type = RateLimit.Type.IP, tokens = 5, burstCapacity = 8,
            timeWindow = 60, message = "操作过于频繁，请稍后再试")
    public Result sendCode(@RequestBody SendCodeDTO sendCodeDTO) {
        // 只记录账号，避免把验证码相关字段写入日志
        log.info("发送验证码, username={}", sendCodeDTO.getUsername());
        adminService.sendVerifyCode(sendCodeDTO.getUsername());
        return Result.success();
    }

    /**
     * 管理员登录
     */
    @PostMapping("/login")
    @RateLimit(type = RateLimit.Type.IP, tokens = 5, burstCapacity = 8,
            timeWindow = 60, message = "操作过于频繁，请稍后再试")
    public Result<AdminLoginVO> AdminLogin(@Valid @RequestBody AdminLoginDTO adminLoginDTO,
                                           HttpServletRequest request) throws Exception {
        // 禁止打印 DTO：其中含明文口令
        log.info("管理员登录, username={}", adminLoginDTO.getUsername());
        AdminLoginVO adminLoginVO = adminService.login(adminLoginDTO, IpUtil.getClientIp(request));
        return Result.success(adminLoginVO);
    }

    /**
     * 获取管理员信息
     */
    @GetMapping
    public Result<AdminVO> getAdminInfo() {
        AdminVO adminVO = adminService.getAdminById();
        return Result.success(adminVO);
    }

    /**
     * 管理员退出登录
     */
    @PostMapping("/logout")
    public Result logout(@RequestBody AdminLogoutDTO adminLogoutDTO) {
        // 禁止打印 DTO：其中含完整 token
        log.info("管理员退出登录, id={}", adminLogoutDTO.getId());
        adminService.logout(adminLogoutDTO);
        return Result.success();
    }

    /**
     * 管理员修改密码
     */
    @PutMapping("/changePassword")
    public Result changePassword(@Valid @RequestBody AdminChangePasswordDTO adminChangePasswordDTO) throws Exception {
        // 禁止打印 DTO：其中含旧/新明文口令
        log.info("管理员修改密码");
        adminService.changePassword(adminChangePasswordDTO);
        return Result.success();
    }

    /**
     * 管理员更改昵称
     */
    @PutMapping("/changeNickname")
    public Result changeNickname(@Valid @RequestBody AdminChangeNicknameDTO adminChangeNicknameDTO) {
        log.info("管理员更改昵称：{}", adminChangeNicknameDTO);
        adminService.changeNickname(adminChangeNicknameDTO);
        return Result.success();
    }

    /**
     * 管理员换绑邮箱
     */
    @PutMapping("/changeEmail")
    public Result changeEmail(@Valid @RequestBody AdminChangeEmailDTO adminChangeEmailDTO) {
        // 禁止打印 DTO：其中含邮箱等个人信息
        log.info("管理员换绑邮箱");
        adminService.changeEmail(adminChangeEmailDTO);
        return Result.success();
    }
}
