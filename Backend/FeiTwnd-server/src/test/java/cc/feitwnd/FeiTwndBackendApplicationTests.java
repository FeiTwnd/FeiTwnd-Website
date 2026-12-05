package cc.feitwnd;

import cc.feitwnd.utils.PasswordUtil;
import org.junit.jupiter.api.Test;

/**
 * 口令哈希生成工具（仅用于手工生成入库口令，不参与功能测试）
 *
 * 用法：修改下面的 password（可选修改/固定 salt），运行本测试，
 * 把控制台输出的 salt 与 password 两行分别填入 admin 表的 salt、password 字段。
 */
class FeiTwndBackendApplicationTests {

    @Test
    public void testPassword() {
        String password = "123456";              // 替换为你要设置的口令
        String salt = PasswordUtil.generateSalt(); // 需要固定盐值时直接写死字符串

        System.out.println("salt=" + salt);
        System.out.println("password=" + PasswordUtil.encode(password, salt));
    }

}
