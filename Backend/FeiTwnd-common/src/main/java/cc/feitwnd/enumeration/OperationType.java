package cc.feitwnd.enumeration;

/**
 * 数据库操作类型
 */
public enum OperationType {

    /**
     * 更新操作
     */
    UPDATE,

    /**
     * 插入操作
     */
    INSERT,

    /**
     * 删除操作
     */
    DELETE,

    /**
     * 管理员登录（成功与失败都记录）
     */
    LOGIN,

}
