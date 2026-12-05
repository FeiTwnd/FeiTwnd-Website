package cc.feitwnd.utils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * 口令哈希工具：PBKDF2-HMAC-SHA256（慢哈希），并兼容校验历史单轮 SHA-256 哈希
 *
 * 存储格式：pbkdf2$迭代次数$Base64(盐)$Base64(派生密钥)
 * 用 Base64 包装盐，避免盐里出现分隔符导致解析歧义。
 */
public class PasswordUtil {

    private static final String PREFIX = "pbkdf2$";
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    /** 迭代次数：OWASP 对 PBKDF2-HMAC-SHA256 的建议量级，兼顾单机登录耗时 */
    private static final int ITERATIONS = 210_000;
    private static final int KEY_BITS = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordUtil() {
    }

    /**
     * 生成随机盐（16 字节十六进制字符串）
     * @return 随机盐
     */
    public static String generateSalt() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return toHex(bytes);
    }

    /**
     * 用 PBKDF2 计算口令哈希
     * @param password 明文口令
     * @param salt 盐值
     * @return 可入库的哈希字符串
     */
    public static String encode(String password, String salt) {
        try {
            byte[] key = derive(password, salt.getBytes(StandardCharsets.UTF_8), ITERATIONS, KEY_BITS);
            return PREFIX + ITERATIONS + "$"
                    + Base64.getEncoder().encodeToString(salt.getBytes(StandardCharsets.UTF_8)) + "$"
                    + Base64.getEncoder().encodeToString(key);
        } catch (Exception e) {
            throw new IllegalStateException("口令哈希失败", e);
        }
    }

    /**
     * 校验口令：优先按 PBKDF2 格式校验，否则回退历史单轮 SHA-256(password+salt) 校验
     * @param password 明文口令
     * @param stored 数据库中的哈希
     * @param fallbackSalt 历史哈希使用的盐（PBKDF2 格式自带盐，此参数可忽略）
     * @return 校验通过返回 true
     */
    public static boolean matches(String password, String stored, String fallbackSalt) {
        if (password == null || stored == null) {
            return false;
        }
        try {
            if (stored.startsWith(PREFIX)) {
                String[] parts = stored.split("\\$");
                if (parts.length != 4) {
                    return false;
                }
                int iterations = Integer.parseInt(parts[1]);
                byte[] salt = Base64.getDecoder().decode(parts[2]);
                byte[] expected = Base64.getDecoder().decode(parts[3]);
                byte[] actual = derive(password, salt, iterations, expected.length * 8);
                return MessageDigest.isEqual(expected, actual);
            }
            // 历史格式：单轮 SHA-256(password + salt) 的十六进制
            byte[] expected = stored.getBytes(StandardCharsets.UTF_8);
            byte[] actual = toHex(sha256((password + (fallbackSalt == null ? "" : fallbackSalt))
                    .getBytes(StandardCharsets.UTF_8))).getBytes(StandardCharsets.UTF_8);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 判断哈希是否仍是历史弱格式，需要升级
     * @param stored 数据库中的哈希
     * @return 需要升级返回 true
     */
    public static boolean needsUpgrade(String stored) {
        return stored == null || !stored.startsWith(PREFIX);
    }

    private static byte[] derive(String password, byte[] salt, int iterations, int keyBits) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, keyBits);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private static byte[] sha256(byte[] input) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(input);
    }

    private static String toHex(byte[] bytes) {
        StringBuilder hexString = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) {
                hexString.append('0');
            }
            hexString.append(hex);
        }
        return hexString.toString();
    }
}
