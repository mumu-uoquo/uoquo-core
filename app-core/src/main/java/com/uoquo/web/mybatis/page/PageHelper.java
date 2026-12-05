/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */

package com.uoquo.web.mybatis.page;

import com.uoquo.mybatis.page.CursorDirection;
import com.uoquo.mybatis.page.PageList;
import com.uoquo.mybatis.page.SortOrder;
import com.uoquo.web.mybatis.page.dialect.MySQLDialect;
import com.uoquo.web.mybatis.page.dialect.OracleDialect;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.sql.DataSource;

import org.apache.ibatis.mapping.MappedStatement;

/**
 * 描述：分页处理. <br>
 * 参考：https://gitee.com/free/Mybatis_PageHelper<br>
 * 使用场景与调用方式（三种分页方式对应三种场景）：
 * <ul>
 *   <li><b>精准分页</b>（执行 count 统计总数）<br>
 *   适用：需要总数、总页数、按页码跳转的列表，例如管理后台表格。<br>
 *   调用：PageHelper.startPage(page, pageSize);<br>
 *   或 PageHelper.startPage(page, pageSize, true);<br>
 *   实现：先执行 COUNT 查询得到总数，再按 LIMIT offset, pageSize 查询数据。
 *   total、pages 有效，nextPage 由页码和总页数计算。
 *   </li>
 *   <li><b>模糊分页</b>（不统计总数）<br>
 *   适用：只需要"上一页 / 下一页"，不需要总数和跳页，且数据量大、COUNT 成本高的列表。<br>
 *   调用：PageHelper.startPage(page, pageSize, false);<br>
 *   实现：按 LIMIT offset, pageSize + 1 查询，多出的一条用于判断是否有下一页，返回前裁掉。
 *   total 为 -1，pages 为 0。仍然使用偏移量，页数越深越慢。
 *   </li>
 *   <li><b>游标分页</b>（不统计总数，不使用偏移量）<br>
 *   适用：深分页、数据持续变化（如新增、删除频繁）的列表，以及"加载更多"、按顺序遍历等场景。
 *   用游标代替偏移量可以避免重复或漏数据，性能也不随页码变深而下降。<br>
 *   调用：PageHelper.startCursor(pageSize, sort, direction, cursorValue, cursorColumn)（注入模式）
 *   或 PageHelper.startCursor(pageSize, sort, direction, cursorValue)（声明式模式）。sort 为展示顺序，direction 为相对于展示顺序的上一批或下一批。<br>
 *   实现：插件统一按 LIMIT pageSize + 1 生成语句（由方言翻译为具体数据库语法）。注入模式下由插件追加游标条件和 ORDER BY；
 *   声明式模式下业务 SQL 使用 ${cursorOp}、${cursorOrder} 自行拼接。两种模式都不能再传 limit 参数。
 *   total 为 -1，pages 为 0。业务层用 PageResult.ofCursor(page, cursorOf) 封装 nextPage 和 nextCursor。
 *   </li>
 * </ul>
 * 三种方式的对比：
 * <ul>
 *   <li>精准分页：总数准确，成本最高，支持跳页。</li>
 *   <li>模糊分页：无总数，成本低于精准分页，仍支持上一页 / 下一页，深分页较慢。</li>
 *   <li>游标分页：无总数，不支持跳页，性能稳定，结果不因数据变化而重复或漏数据。</li>
 * </ul>
 * 示例：
 * <pre>
 * <b>Mapper中定义分页查询接口：</b>
 * public interface XXXXDateMapper {
 *     PageList&lt;XXXX&gt; getPageListByMap(Map map);
 * }
 * 
 * <b>Service实现中：</b>
 * public PageList&lt;XXXX&gt; getListByPage(Map map, int page, int pageSize) {
 *     PageHelper.startPage(page, pageSize, false);
 *     return XXXXDateMapper.getPageListByMap(map);
 * }
 * </pre>
 * 日期：2018-04-02 11:24 <br>
 * 变更：
 * <pre>
 * Version      Date           ModifiedBy       Content
 * --------     ----------     ------------     -----------------------
 * 1.0          2018-04-02     xuhz.           创建
 * </pre>
 * @since   JDK 1.8
 * @version 1.0
 * @author  uoquo team
 */
public class PageHelper {

    // 缓存分页Dialect
    private final Map<String,  Dialect> urlDialectMap = new ConcurrentHashMap<String, Dialect>();
    
    // 分页Dialect
    private static final Map<String, Class<?>> dialectAliasMap = new HashMap<String, Class<?>>();
    
    // 注册分页别名
    static {
        dialectAliasMap.put("mysql",  MySQLDialect.class);
        dialectAliasMap.put("oracle", OracleDialect.class);
    }
    
    // 当前分页对象
    protected static final ThreadLocal<PageList<?>> LOCAL_PAGE = new ThreadLocal<PageList<?>>();

    /**
     * 设置 Page 参数 .
     * @param page 分页对象
     */
    protected static <E> void setPage(PageList<E> page) {
        LOCAL_PAGE.set(page);
    }

    /**
     * 获取 Page 参数 .
     */
    public static PageList<?> getPage() {
        return LOCAL_PAGE.get();
    }

    /**
     * 移除本地变量 .
     */
    public static void clearPage() {
        LOCAL_PAGE.remove();
    }

    /**
     * 开始游标分页（声明式模式），不执行 count 操作.<br>
     * 插件只负责生成分页部分：按 {@code LIMIT pageSize + 1} 查询（由方言翻译为具体数据库语法），
     * 返回给业务的结果最多 pageSize 条，多出的一条只用于判断 hasNextPage。<br>
     * 游标条件和排序由业务 SQL 自行提供，插件会把以下参数放入参数 Map（必须是 Map 类型）：
     * <ul>
     *   <li>{@code cursorOp}：比较符，由基准排序与翻页方向决定，只会是 {@code >} 或 {@code <}；</li>
     *   <li>{@code cursorOrder}：实际排序方向，由基准排序与翻页方向决定，只会是 {@code ASC} 或 {@code DESC}。</li>
     * </ul>
     * 业务 SQL 示例：{@code AND u.id ${cursorOp} #{afterId}} 与 {@code ORDER BY u.id ${cursorOrder}}。
     * 首页需要用 {@code <if test="afterId != null">} 包住游标条件。
     * @param pageSize  每页数据量
     * @param sort      基准排序（展示顺序）
     * @param direction 翻页方向：NEXT 为展示顺序中的下一批，PREV 为上一批
     * @param cursorValue 游标值，首页传 null 或空字符串。仅用于判断是否有上一页（NEXT 时带了游标即有上一页），
     *                    业务 SQL 的游标条件仍由业务自行传入
     * @return 游标分页对象
     */
    public static <E> PageList<E> startCursor(int pageSize, SortOrder sort, CursorDirection direction,
                                              String cursorValue) {
        return startCursor(pageSize, sort, direction, cursorValue, null);
    }

    /**
     * 开始游标分页（注入模式），不执行 count 操作.<br>
     * 插件会改写 SQL：在顶层 WHERE 中追加 {@code (原条件) AND 游标列 比较符 ?}，并追加 {@code ORDER BY 游标列 排序方向}，
     * 最后按方言生成 LIMIT。游标值以参数形式绑定，不拼接进 SQL。<br>
     * 注入模式下，SQL 最外层的 ORDER BY 和 LIMIT 会被忽略并记录警告，排序与分页由插件生成；GROUP BY、HAVING、DISTINCT、UNION 会直接报错。
     * 不支持的写法请使用声明式模式 {@link #startCursor(int, SortOrder, CursorDirection, String)}。
     * @param pageSize     每页数据量
     * @param sort         基准排序（展示顺序）
     * @param direction    翻页方向
     * @param cursorValue  游标值，首页传 null 或空字符串（不追加游标条件）；向前翻页必须提供
     * @param cursorColumn 游标列，可带表别名，如 {@code u.id}
     * @return 游标分页对象
     */
    public static <E> PageList<E> startCursor(int pageSize, SortOrder sort, CursorDirection direction,
                                              String cursorValue, String cursorColumn) {
        clearPage();
        PageList<E> page = PageList.newCursor(pageSize, sort, direction, cursorValue, cursorColumn);
        setPage(page);
        return page;
    }
    
    /**
     * 精准分页，会执行 count 操作.
     * @param pageNum  页码
     * @param pageSize 每页显示数量
     */
    public static <E> PageList<E> startPage(int pageNum, int pageSize) {
        return startPage(pageNum, pageSize, true);
    }

    /**
     * 开始分页.
     * @param pageNum  页码
     * @param pageSize 每页显示数量
     * @param count    是否进行count查询（默认true，false的时候则执行模糊分页）
     */
    public static <E> PageList<E> startPage(int pageNum, int pageSize, Boolean count) {
        clearPage();
        count = count == null || count;
        PageList<E> page = new PageList<E>(pageNum, pageSize, count);
        setPage(page);
        return page;
    }

    /**
     * 获取分页Dialect .
     * @param ms 现有ms对象
     * @return 分页Dialect
     */
    public Dialect getDialect(MappedStatement ms) {
        DataSource dataSource = ms.getConfiguration().getEnvironment().getDataSource();
        try {
            // JDBC的URL
            String url = getUrl(dataSource).toLowerCase();
            if (urlDialectMap.containsKey(url)) {
                return urlDialectMap.get(url);
            }
            // 从URL中提取数据库类型
            String dialectStr = fromJdbcUrl(url);
            Class<?> sqlDialectClass = dialectAliasMap.get(dialectStr);
            Dialect dialect = (Dialect) sqlDialectClass.getDeclaredConstructor().newInstance();
            urlDialectMap.put(url, dialect);
            return dialect;
        } catch (Exception e) {
            return null;
        }
    }
    
    /**
     * 获取JDBC的URL.
     * @param dataSource 数据库信息
     * @return 连接URL
     * @throws SQLException 异常信息
     */
    private String getUrl(DataSource dataSource) throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            return conn.getMetaData().getURL();
        }
    }
    
    /**
     * 提取JDBC连接中的数据库类型.
     * @param jdbcUrl 数据库连接的URL
     */
    private String fromJdbcUrl(String jdbcUrl) {
        jdbcUrl = jdbcUrl.toLowerCase();
        for (String dialect : dialectAliasMap.keySet()) {
            dialect = dialect.toLowerCase();
            if (jdbcUrl.contains(":" + dialect + ":")) {
                return dialect;
            }
        }
        return null;
    }
}
