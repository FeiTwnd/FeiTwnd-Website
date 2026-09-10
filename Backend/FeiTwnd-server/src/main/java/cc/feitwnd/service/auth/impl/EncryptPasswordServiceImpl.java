package cc.feitwnd.service.auth.impl;

import cc.feitwnd.service.auth.EncryptPasswordService;
import cc.feitwnd.utils.PasswordUtil;
import org.springframework.stereotype.Service;

@Service
public class EncryptPasswordServiceImpl implements EncryptPasswordService {

    /**
     * 口令哈希：PBKDF2-HMAC-SHA256
     * @param password 明文口令
     * @param salt 盐值
     * @return 可入库的哈希
     */
    public String hashPassword(String password, String salt) {
        return PasswordUtil.encode(password, salt);
    }

    /**
     * 校验口令，兼容历史单轮 SHA-256 哈希
     * @param password 明文口令
     * @param stored 数据库中的哈希
     * @param salt 历史哈希使用的盐
     * @return 校验通过返回 true
     */
    public boolean verifyPassword(String password, String stored, String salt) {
        return PasswordUtil.matches(password, stored, salt);
    }

    /**
     * 判断历史哈希是否需要升级为 PBKDF2
     * @param stored 数据库中的哈希
     * @return 需要升级返回 true
     */
    public boolean needsUpgrade(String stored) {
        return PasswordUtil.needsUpgrade(stored);
    }

    /**
     * 生成随机盐
     * @return 随机盐
     */
    public String generateSalt() {
        return PasswordUtil.generateSalt();
    }
}
