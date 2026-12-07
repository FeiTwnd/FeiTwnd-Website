package cc.feitwnd.mapper;

import cc.feitwnd.annotation.AutoFill;
import cc.feitwnd.dto.DailyVisitorCountDTO;
import cc.feitwnd.dto.ProvinceCountDTO;
import cc.feitwnd.dto.VisitorPageQueryDTO;
import cc.feitwnd.entity.Visitors;
import cc.feitwnd.enumeration.OperationType;
import com.github.pagehelper.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface VisitorMapper {
    /**
     * 根据访客身份key查询访客信息（Cookie 身份，唯一）
     * @param visitorKey 访客身份key
     * @return 访客记录，不存在返回 null
     */
    @Select("select * from visitors where visitor_key = #{visitorKey}")
    Visitors findByVisitorKey(String visitorKey);

    /**
     * 查找可认领的历史访客：指纹唯一时代的旧数据没有身份key，首次访问时绑定
     * <p>
     * 指纹全部由客户端上报、取值空间小，可被伪造；要求 IP 与该行最后一次访问的 IP 一致，
     * 防止他人伪造常见指纹冒领旧访客身份
     * @param fingerprint 访客指纹
     * @param ip 当前请求的客户端IP
     * @return 最近一次访问的可认领记录，无则返回 null
     */
    @Select("select * from visitors where fingerprint = #{fingerprint} and ip = #{ip} "
            + "and visitor_key is null order by last_visit_time desc limit 1")
    Visitors findClaimableByFingerprint(@Param("fingerprint") String fingerprint, @Param("ip") String ip);

    /**
     * 按指纹查询最近一次访问的访客（无身份Cookie时的兜底封禁判断用）
     * @param fingerprint 访客指纹
     * @return 最近一次访问的记录，无则返回 null
     */
    @Select("select * from visitors where fingerprint = #{fingerprint} order by last_visit_time desc limit 1")
    Visitors findLatestByFingerprint(String fingerprint);

    /**
     * 统计该指纹下处于封禁有效期内的访客数（无身份Cookie时的兜底判断）
     * @param fingerprint 访客指纹
     * @return 处于封禁中的记录数
     */
    @Select("select count(*) from visitors where fingerprint = #{fingerprint} and is_blocked = 1 "
            + "and (expires_at is null or expires_at > now())")
    Integer countBlockedByFingerprint(String fingerprint);

    /**
     * 认领历史访客：仅当该行尚未绑定身份key时绑定成功，避免并发请求重复认领
     * @param id 访客ID
     * @param visitorKey 新签发的访客身份key
     * @return 受影响行数，0 表示已被其他请求认领
     */
    @Update("update visitors set visitor_key = #{visitorKey}, update_time = now() "
            + "where id = #{id} and visitor_key is null")
    int claimVisitor(@Param("id") Long id, @Param("visitorKey") String visitorKey);

    /**
     * 根据id查询访客信息
     * @param id
     * @return
     */
    @Select("select * from visitors where id = #{id}")
    Visitors findById(Long id);

    /**
     * 插入访客信息
     * @param visitor
     */
    @AutoFill(value = OperationType.INSERT)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insertVisitor(Visitors visitor);

    /**
     * 根据id更新访客信息
     * @param visitor
     * @return 受影响行数，为 0 表示访客已不存在（可用于识别缓存失效的脏数据）
     */
    @AutoFill(value = OperationType.UPDATE)
    int updateById(Visitors visitor);

    /**
     * 分页查询
     * @param visitorPageQueryDTO
     * @return
     */
    Page<Visitors> pageQuery(VisitorPageQueryDTO visitorPageQueryDTO);

    /**
     * 批量封禁访客
     * @param ids
     */
    void batchBlock(List<Long> ids);

    /**
     * 批量解封访客
     * @param ids
     */
    void batchUnblock(List<Long> ids);

    /**
     * 统计总访客数
     */
    @Select("select count(*) from visitors")
    Integer countTotal();

    /**
     * 统计今日新增访客数
     */
    @Select("select count(*) from visitors where date(create_time) = curdate()")
    Integer countToday();

    /**
     * 统计指定日期范围内每日新增访客数
     */
    List<DailyVisitorCountDTO> getDailyNewVisitorStats(LocalDate begin, LocalDate end);

    /**
     * 统计访客省份分布
     */
    List<ProvinceCountDTO> getProvinceDistribution();
}
