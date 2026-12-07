package cc.feitwnd.service.system.impl;

import cc.feitwnd.constant.MessageConstant;
import cc.feitwnd.constant.StatusConstant;
import cc.feitwnd.context.BaseContext;
import cc.feitwnd.dto.*;
import cc.feitwnd.entity.Admin;
import cc.feitwnd.exception.*;
import cc.feitwnd.mapper.AdminMapper;
import cc.feitwnd.properties.VisitorProperties;
import cc.feitwnd.service.system.AdminService;
import cc.feitwnd.service.auth.EncryptPasswordService;
import cc.feitwnd.service.auth.LoginAttemptService;
import cc.feitwnd.service.async.SaveLogAsyncService;
import cc.feitwnd.service.auth.TokenService;
import cc.feitwnd.service.auth.VerifyCodeService;
import cc.feitwnd.service.email.AsyncEmailService;
import cc.feitwnd.vo.AdminLoginVO;
import cc.feitwnd.vo.AdminVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class AdminServiceImpl implements AdminService {

    @Autowired
    private AdminMapper adminMapper;
    @Autowired
    private VerifyCodeService verifyCodeService;
    @Autowired
    private TokenService tokenService;
    @Autowired
    private VisitorProperties visitorProperties;
    @Autowired
    private EncryptPasswordService encryptPasswordService;
    @Autowired
    private AsyncEmailService asyncEmailService;
    @Autowired
    private LoginAttemptService loginAttemptService;
    @Autowired
    private SaveLogAsyncService saveLogAsyncService;

    /** 账号不存在时用于等耗时哈希的固定盐，不参与任何真实校验 */
    private static final String DUMMY_SALT = "feitwnd-login-dummy-salt";

    /**
     * 发送验证码
     * <p>
     * 账号不存在、冷却中、超出每小时上限时都静默返回成功，与正常发送的响应一致，
     * 避免通过提示差异枚举管理员账号；邮件改为异步发送，响应耗时也不再随账号是否存在而变化。
     * 游客账号是公开的演示账号，保留"无须验证码"的提示，不构成信息泄露。
     * @param username 账号
     */
    public void sendVerifyCode(String username) {
        Admin admin = adminMapper.getByUsername(username);
        if(admin == null){
            log.info("发送验证码：账号不存在，静默忽略, username={}", username);
            return;
        }
        if(admin.getRole() == StatusConstant.DISABLE){
            // 游客无须邮箱验证码；不回显固定验证码，避免任意请求者直接拿到访客登录码
            throw new VisitorSendCodeException(MessageConstant.VISITOR_VERIFY_CODE_ERROR);
        }
        // 冷却、锁定或超出每小时上限时不发送（按账号维度，避免全局锁定影响其他管理员）
        if(!verifyCodeService.canSendCode(username)){
            log.info("发送验证码：冷却中或超出频率上限，静默忽略, username={}", username);
            return;
        }
        String code = verifyCodeService.generateCode();
        verifyCodeService.saveCode(username, code);
        asyncEmailService.sendVerifyCodeAsync(admin.getEmail(), code);
    }

    /**
     * 管理员登录
     * <p>
     * 密码错误与验证码错误统一返回同一文案，不再透露"密码已猜中、只差验证码"；
     * 失败按"账号+IP"计数，连续 5 次锁定该来源 30 分钟。
     * @param adminLoginDTO 登录参数
     * @param ip 客户端IP
     * @return 登录结果
     */
    public AdminLoginVO login(AdminLoginDTO adminLoginDTO, String ip) throws Exception {
        String username = adminLoginDTO.getUsername();
        String password = adminLoginDTO.getPassword();

        // 来源锁定先于一切校验，锁定期间不做任何口令计算
        if(loginAttemptService.isLocked(username, ip)){
            throw new LoginFailedException(MessageConstant.LOGIN_LOCKED
                    + loginAttemptService.getLockRemainingMinutes(username, ip) + "分钟");
        }
        // 验证码锁定只可能由"密码正确但验证码连续输错"触发，提前判断，使提示与密码是否正确无关
        if(!verifyCodeService.canAttempt(username)){
            Long lockRemainingMinutes = verifyCodeService.getLockRemainingMinutes(username);
            throw new VerifyCodeLockException(MessageConstant.VERIFY_CODE_LOCK + lockRemainingMinutes + "分钟");
        }

        Admin admin = adminMapper.getByUsername(username);
        if(admin == null){
            // 账号不存在时也做一次同等开销的哈希，避免按响应耗时枚举账号
            encryptPasswordService.hashPassword(password == null ? "" : password, DUMMY_SALT);
            throw loginFailed(username, ip, "账号不存在");
        }

        // 校验口令（兼容历史单轮 SHA-256 哈希）
        if(!encryptPasswordService.verifyPassword(password, admin.getPassword(), admin.getSalt())){
            throw loginFailed(username, ip, "密码错误");
        }

        // 校验验证码：管理员校验邮箱验证码，游客校验固定验证码
        boolean codeValid;
        if(admin.getRole() == StatusConstant.ENABLE){
            codeValid = verifyCodeService.verifyCode(username, adminLoginDTO.getCode());
        }else{
            codeValid = adminLoginDTO.getCode() != null
                    && adminLoginDTO.getCode().equals(visitorProperties.getVerifyCode());
        }
        if(!codeValid){
            throw loginFailed(username, ip, "验证码错误");
        }

        // 历史弱哈希在登录完全成功后透明升级为 PBKDF2，用户无感知
        if(encryptPasswordService.needsUpgrade(admin.getPassword())){
            admin.setPassword(encryptPasswordService.hashPassword(password, admin.getSalt()));
            adminMapper.update(admin);
        }

        loginAttemptService.clearFailures(username, ip);
        saveLogAsyncService.saveLoginLogAsync(admin.getId(), username, ip, true, null);

        // 生成并存储token
        String token = tokenService.createAndStoreToken(admin.getId(), admin.getRole());

        return AdminLoginVO.builder()
                .id(admin.getId())
                .token(token)
                .build();
    }

    /**
     * 记录一次登录失败（计数 + 审计）并构造统一的失败异常
     * <p>
     * 真实失败原因只进服务端日志与审计表，对外始终返回同一文案
     * @param username 账号
     * @param ip 客户端IP
     * @param reason 真实失败原因
     * @return 登录失败异常
     */
    private LoginFailedException loginFailed(String username, String ip, String reason) {
        loginAttemptService.recordFailure(username, ip);
        saveLogAsyncService.saveLoginLogAsync(null, username, ip, false, reason);
        log.warn("管理员登录失败: username={}, ip={}, reason={}", username, ip, reason);
        return new LoginFailedException(MessageConstant.LOGIN_FAILED);
    }

    /**
     * 获取管理员信息
     * @return
     */
    public AdminVO getAdminById() {
        Long adminId = BaseContext.getCurrentId();
        Admin admin = adminMapper.getById(adminId);
        if(admin == null){
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }

        // 构造管理员信息
        return AdminVO.builder()
                .id(adminId)
                .username(admin.getUsername())
                .nickname(admin.getNickname())
                .email(admin.getEmail())
                .role(admin.getRole())
                .build();
    }

    /**
     * 管理员退出登录
     * @param adminLogoutDTO
     */
    public void logout(AdminLogoutDTO adminLogoutDTO) {
        // 删除Redis中的token
        tokenService.logout(adminLogoutDTO.getId(), adminLogoutDTO.getToken());
    }

    /**
     * 管理员修改密码
     * @param adminChangePasswordDTO
     */
    public void changePassword(AdminChangePasswordDTO adminChangePasswordDTO) throws Exception {
        Long adminId = BaseContext.getCurrentId();
        Admin admin = adminMapper.getById(adminId);
        if(admin == null){
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }
        // 验证两次输入的新密码是否一致
        if(!adminChangePasswordDTO.getNewPassword().equals(adminChangePasswordDTO.getConfirmNewPassword())){
            throw new PasswordErrorException(MessageConstant.NEW_PASSWORD_NOT_MATCH);
        }
        // 验证旧密码是否正确：统一走 verifyPassword，兼容历史哈希格式且使用常量时间比较
        if(!encryptPasswordService.verifyPassword(adminChangePasswordDTO.getOldPassword(), admin.getPassword(), admin.getSalt())){
            throw new PasswordErrorException(MessageConstant.OLD_PASSWORD_ERROR);
        }
        // 验证新密码是否与旧密码一致
        if(adminChangePasswordDTO.getNewPassword().equals(adminChangePasswordDTO.getOldPassword())){
            throw new PasswordErrorException(MessageConstant.NEW_PASSWORD_NOT_CHANGE);
        }
        // 获取加密后的新密码
        String hashedNewPassword = encryptPasswordService.hashPassword(adminChangePasswordDTO.getNewPassword(), admin.getSalt());
        // 更新管理员信息
        admin.setPassword(hashedNewPassword);
        adminMapper.update(admin);
        // 登出所有设备
        tokenService.logoutAll(adminId);
    }

    /**
     * 管理员更改昵称
     * @param adminChangeNicknameDTO
     */
    public void changeNickname(AdminChangeNicknameDTO adminChangeNicknameDTO) {
        Long adminId = BaseContext.getCurrentId();
        Admin admin = adminMapper.getById(adminId);
        if(admin == null){
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }
        // 更新昵称
        admin.setNickname(adminChangeNicknameDTO.getNickname());
        adminMapper.update(admin);
    }

    /**
     * 管理员换绑邮箱
     * @param adminChangeEmailDTO
     */
    public void changeEmail(AdminChangeEmailDTO adminChangeEmailDTO) {
        Long adminId = BaseContext.getCurrentId();
        Admin admin = adminMapper.getById(adminId);
        if(admin == null){
            throw new AccountNotFoundException(MessageConstant.ACCOUNT_NOT_FOUND);
        }

        // 效验邮箱验证码（按当前账号维度隔离）
        // 检查是否可以校验验证码
        if(!verifyCodeService.canAttempt(admin.getUsername())){
            Long lockRemainingMinutes = verifyCodeService.getLockRemainingMinutes(admin.getUsername());
            throw new VerifyCodeLockException(MessageConstant.VERIFY_CODE_LOCK+lockRemainingMinutes+"分钟");
        }

        // 校验验证码是否正确
        boolean isValid = verifyCodeService.verifyCode(admin.getUsername(), adminChangeEmailDTO.getCode());
        if(!isValid){
            Long remainingAttempts = verifyCodeService.getRemainingAttempts(admin.getUsername());
            throw new VerifyCodeErrorException(MessageConstant.VERIFY_CODE_ERROR
                    +",还可以试"+remainingAttempts+"次");
        }
        // 更新邮箱
        admin.setEmail(adminChangeEmailDTO.getEmail());
        adminMapper.update(admin);
    }
}
