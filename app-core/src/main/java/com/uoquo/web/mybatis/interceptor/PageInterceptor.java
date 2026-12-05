/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */
package com.uoquo.web.mybatis.interceptor;

import com.uoquo.web.mybatis.page.Dialect;
import com.uoquo.web.mybatis.page.MSUtils;
import com.uoquo.web.mybatis.page.PageHelper;
import com.uoquo.mybatis.page.PageList;
import com.uoquo.web.mybatis.sqlparser.CursorSqlRewriter;
import com.uoquo.web.mybatis.sqlparser.SqlDeParser;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.select.SelectItem;
import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.*;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.sql.SQLException;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 分页拦截器<br/>
 * 采用 PageHelper 的形式，通过 ThreadLocal 传递分页参数
 *
 * @author xuhz
 */
@Intercepts({
        @Signature(type = Executor.class, method = "query", args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}),
        @Signature(type = Executor.class, method = "query", args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class, CacheKey.class, BoundSql.class})
})
public class PageInterceptor implements Interceptor {
    private static final Logger log = LoggerFactory.getLogger(PageInterceptor.class);

    private static final List<ResultMapping> EMPTY_RESULT_MAPPING = Collections.emptyList();

    /**
     * 需要用子查询统计总数的关键字
     */
    private static final Pattern SUBQUERY_COUNT_PATTERN = Pattern.compile("(?i)\\b(group\\s+by|having|distinct)\\b");

    /**
     * additionalParameters 字段缓存（BoundSql 中的私有字段）
     */
    private static final Field ADDITIONAL_PARAMETERS_FIELD;

    static {
        try {
            ADDITIONAL_PARAMETERS_FIELD = BoundSql.class.getDeclaredField("additionalParameters");
            ADDITIONAL_PARAMETERS_FIELD.setAccessible(true);
        } catch (NoSuchFieldException e) {
            throw new RuntimeException("无法获取 BoundSql.additionalParameters 字段", e);
        }
    }

    /**
     * 游标分页要求 SQL 包含 ORDER BY
     */
    private static final Pattern ORDER_BY_PATTERN = Pattern.compile("(?i)\\border\\s+by\\b");

    /**
     * 注入模式下游标值的参数名
     */
    private static final String CURSOR_VALUE_KEY = "__cursorValue";

    /**
     * 声明式模式下注入到参数 Map 的比较符与排序方向
     */
    private static final String CURSOR_OP_KEY = "cursorOp";
    private static final String CURSOR_ORDER_KEY = "cursorOrder";

    private volatile Dialect dialect;

    /**
     * 声明式游标：复制参数 Map 并注入 cursorOp、cursorOrder.<br>
     * 参数必须是 Map，且业务参数中不能使用这两个保留名称。
     */
    @SuppressWarnings("unchecked")
    private Object withCursorKeywords(PageList<?> page, Object parameter) {
        if (!(parameter instanceof Map)) {
            throw new IllegalStateException("声明式游标分页的参数必须是 Map，以便注入 cursorOp、cursorOrder");
        }
        Map<String, Object> source = (Map<String, Object>) parameter;
        if (source.containsKey(CURSOR_OP_KEY) || source.containsKey(CURSOR_ORDER_KEY)) {
            throw new IllegalStateException("参数中不能使用保留名称 cursorOp、cursorOrder，它们由游标分页自动注入");
        }
        Map<String, Object> copy = new HashMap<>(source);
        copy.put(CURSOR_OP_KEY,    page.getCursorOperator());
        copy.put(CURSOR_ORDER_KEY, page.getCursorOrder().name());
        return copy;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        long bgn = System.currentTimeMillis();
        PageList<?> page = PageHelper.getPage();
        Object[] args = invocation.getArgs();
        Executor executor = (Executor) invocation.getTarget();

        // 延迟初始化分页方言
        if (dialect == null) {
            synchronized (this) {
                if (dialect == null) {
                    MappedStatement ms = (MappedStatement) args[0];
                    dialect = new PageHelper().getDialect(ms);
                }
            }
        }

        try {
            if (page == null) {
                RowBounds rowBounds = (RowBounds) args[2];
                // rowBounds 为空或为初始值，说明不分页
                if (rowBounds == null
                        || (rowBounds.getLimit() == RowBounds.NO_ROW_LIMIT && rowBounds.getOffset() == RowBounds.NO_ROW_OFFSET)) {
                    return executeWithoutPage(invocation, args, bgn);
                }
                // limit 为 0 或负数时 MyBatis 原生语义是不返回任何行，这里直接返回空结果，避免后面按 limit 做除法
                if (rowBounds.getLimit() <= 0) {
                    return new ArrayList<>();
                }
                // 将 RowBounds 转换为 page
                int pageSize = rowBounds.getLimit();
                int pageNum = rowBounds.getOffset() / pageSize + 1;
                page = new PageList<>(pageNum, pageSize);
            }
            return processIntercept(page, executor, args);
        } catch (Exception e) {
            log.warn("分页查询异常.", e);
            throw e;
        } finally {
            PageHelper.clearPage();
            if (log.isDebugEnabled()) {
                log.debug("PageInterceptor 执行耗时={}ms", System.currentTimeMillis() - bgn);
            }
        }
    }

    /**
     * 非分页查询执行
     */
    private Object executeWithoutPage(Invocation invocation, Object[] args, long bgn) throws Throwable {
        try {
            Object result = invocation.proceed();
            if (log.isDebugEnabled()) {
                log.debug("非分页查询耗时={}ms", System.currentTimeMillis() - bgn);
            }
            return result;
        } catch (Exception e) {
            MappedStatement ms = (MappedStatement) args[0];
            BoundSql boundSql = (args.length == 4)
                    ? ms.getBoundSql(args[1])
                    : (BoundSql) args[5];
            log.error("查询异常 MappedStatement:{}, SQL:{}", ms.getId(), boundSql.getSql(), e);
            throw e;
        }
    }

    /**
     * 分页查询处理
     */
    private Object processIntercept(PageList<?> page, Executor executor, final Object[] args) throws SQLException {
        // 方言无法识别（如非 MySQL/Oracle 数据源）时给出明确提示，避免出现空指针
        if (dialect == null) {
            throw new IllegalStateException("无法识别分页数据库方言，目前仅支持 MySQL 和 Oracle");
        }
        MappedStatement ms = (MappedStatement) args[0];
        Object parameter = args[1];
        RowBounds rowBounds = (RowBounds) args[2];
        ResultHandler<?> resultHandler = (ResultHandler<?>) args[3];

        // 声明式游标：把 cursorOp、cursorOrder 放入参数 Map。必须在 getBoundSql 之前完成，因为 ${} 在此时解析
        if (args.length == 4 && page.isCursor() && page.getCursorColumn() == null) {
            parameter = withCursorKeywords(page, parameter);
            args[1] = parameter;
        }

        CacheKey cacheKey;
        BoundSql boundSql;
        if (args.length == 4) {
            boundSql = ms.getBoundSql(parameter);
            cacheKey = executor.createCacheKey(ms, parameter, rowBounds, boundSql);
        } else {
            cacheKey = (CacheKey) args[4];
            boundSql = (BoundSql) args[5];
        }

        Configuration configuration = ms.getConfiguration();
        Map<String, Object> additionalParameters = getAdditionalParameters(boundSql);

        // 执行 count 查询
        if (page.isCount()) {
            long count = executeCount(ms, parameter, boundSql, configuration, additionalParameters, executor);
            page.setTotal(count);
        }

        // 游标分页：注入模式由插件改写 SQL；声明式模式要求业务 SQL 自行写 ORDER BY
        String sql = boundSql.getSql().trim();
        List<ParameterMapping> parameterMappings = boundSql.getParameterMappings();
        Map<String, Object> extraParameters = new HashMap<>(additionalParameters);
        if (page.isCursor()) {
            if (page.getCursorColumn() != null) {
                sql = CursorSqlRewriter.rewrite(sql, page.getCursorColumn(), page.hasCursor(),
                        page.getCursorOperator(), page.getCursorOrder().name());
                if (page.hasCursor()) {
                    // 游标条件位于 WHERE 末尾，之后没有其他参数，因此追加为最后一个参数
                    parameterMappings = new ArrayList<>(parameterMappings);
                    // 按游标值的实际类型绑定（String、Long、Integer 等），由 MyBatis 选择对应的 TypeHandler
                    parameterMappings.add(new ParameterMapping.Builder(configuration, CURSOR_VALUE_KEY,
                            page.getCursorValue().getClass()).build());
                    extraParameters.put(CURSOR_VALUE_KEY, page.getCursorValue());
                }
            } else if (!ORDER_BY_PATTERN.matcher(sql).find()) {
                throw new IllegalStateException("游标分页（声明式）的 SQL 必须包含 ORDER BY（排序字段需唯一）: " + ms.getId());
            }
        }

        // 执行分页查询
        String pageSql = dialect.getPageSql(sql, page, cacheKey);
        BoundSql pageBoundSql = new BoundSql(configuration, pageSql, parameterMappings, parameter);
        copyAdditionalParameters(pageBoundSql, extraParameters);
        // 分页 SQL 与游标值已经变化，必须基于分页后的 BoundSql 生成缓存 key，否则不同页可能命中同一份缓存
        CacheKey pageCacheKey = executor.createCacheKey(ms, parameter, RowBounds.DEFAULT, pageBoundSql);

        List<?> list = executor.query(ms, parameter, RowBounds.DEFAULT, resultHandler, pageCacheKey, pageBoundSql);
        setPageResult(page, list);
        return page;
    }

    /**
     * 执行 count 查询
     */
    private long executeCount(MappedStatement ms, Object parameter, BoundSql boundSql,
                              Configuration configuration, Map<String, Object> additionalParameters,
                              Executor executor) throws SQLException {
        String countMsId = ms.getId() + "-COUNT_SIZE";
        String countSql = buildCountSql(boundSql.getSql());

        BoundSql countBoundSql = new BoundSql(configuration, countSql, boundSql.getParameterMappings(), parameter);
        copyAdditionalParameters(countBoundSql, additionalParameters);

        // 构建 count 用的 MappedStatement
        MappedStatement.Builder msBuilder = MSUtils.copyMappedStatement(countMsId, ms, countBoundSql);
        ResultMap resultMap = new ResultMap.Builder(configuration, countMsId, Long.class, EMPTY_RESULT_MAPPING).build();
        msBuilder.resultMaps(Collections.singletonList(resultMap));
        MappedStatement countMs = msBuilder.build();

        CacheKey countCacheKey = executor.createCacheKey(countMs, parameter, RowBounds.DEFAULT, countBoundSql);
        // count 查询必须返回结果集，因此不能把调用方的 ResultHandler 传进来（否则结果会被回调吞掉）
        List<?> countResult = executor.query(countMs, parameter, RowBounds.DEFAULT, null, countCacheKey, countBoundSql);
        return (Long) countResult.getFirst();
    }

    /**
     * 复制 additionalParameters 到新的 BoundSql
     */
    private void copyAdditionalParameters(BoundSql targetBoundSql, Map<String, Object> additionalParameters) {
        for (Map.Entry<String, Object> entry : additionalParameters.entrySet()) {
            targetBoundSql.setAdditionalParameter(entry.getKey(), entry.getValue());
        }
    }

    /**
     * 获取 BoundSql 中的 additionalParameters
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> getAdditionalParameters(BoundSql boundSql) {
        try {
            return (Map<String, Object>) ADDITIONAL_PARAMETERS_FIELD.get(boundSql);
        } catch (Exception e) {
            throw new RuntimeException("获取 BoundSql.additionalParameters 失败", e);
        }
    }

    /**
     * 构建 COUNT SQL<br/>
     * 使用 JSQLParser 解析 SQL，去除排序后替换查询列为 COUNT(1)；含分组、HAVING、DISTINCT 时包装为子查询
     */
    private String buildCountSql(String sql) {
        try {
            Select select = (Select) CCJSqlParserUtil.parse(sql);
            PlainSelect ps = select.getPlainSelect();
            if (ps == null) {
                // 非 PlainSelect（如 UNION），包装为子查询
                return "SELECT COUNT(1) FROM (" + sql + ") mybatis_count_table";
            }

            // 分组、HAVING、DISTINCT 统计的是分组/去重后的行数，不能直接替换成 COUNT(1)，必须保留原查询并包装为子查询
            boolean needWrap = needSubqueryCount(sql);

            // 去除排序、截取等
            ps.setOrderByElements(null);
            ps.setTop(null);
            ps.setLimit(null);

            if (needWrap) {
                return "SELECT COUNT(1) FROM (" + deParserSql(select) + ") mybatis_count_table";
            }
            // 无分组、无去重：替换查询列为 COUNT(1)
            SelectItem<Column> countItem = new SelectItem<>();
            countItem.setExpression(new Column("COUNT(1)"));
            ps.setSelectItems(Collections.singletonList(countItem));

            return deParserSql(select);
        } catch (Exception e) {
            log.warn("SQL解析失败，使用简版count: <{}>", sql, e);
            return fallbackBuildCountSql(sql);
        }
    }

    /**
     * 判断 COUNT 是否必须通过子查询实现（含 GROUP BY、HAVING、DISTINCT）.<br>
     * 这里用文本匹配，偏保守：子查询中出现的关键字也会触发包装，结果仍然正确，只是稍慢.
     */
    private static boolean needSubqueryCount(String sql) {
        return SUBQUERY_COUNT_PATTERN.matcher(sql).find();
    }

    /**
     * 获取解析后的SQL语句
     */
    private String deParserSql(Select select) {
        StringBuilder sb = new StringBuilder();
        SqlDeParser deParser = new SqlDeParser(sb);
        deParser.visit(select);
        return sb.toString();
    }

    /**
     * 设置分页结果（解决泛型通配符类型安全问题）
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void setPageResult(PageList page, List<?> list) {
        page.setResult(list);
    }

    /**
     * 简版 count SQL 构建（解析失败时的兜底）
     */
    private String fallbackBuildCountSql(String sql) {
        sql = sql.replaceAll("[\\s]+", " ").trim();
        // 分组、HAVING、DISTINCT 时直接替换为 COUNT(1) 会得到错误结果，改为包装子查询
        if (needSubqueryCount(sql)) {
            return "SELECT COUNT(1) FROM (" + sql + ") mybatis_count_table";
        }
        int fromIdx = sql.toLowerCase().indexOf(" from ");
        if (fromIdx == -1) {
            return "SELECT COUNT(1) FROM (" + sql + ") mybatis_count_table";
        }
        String fromPart = sql.substring(fromIdx);
        // 去除 order by
        int orderIdx = fromPart.toLowerCase().indexOf(" order by");
        if (orderIdx != -1) {
            fromPart = fromPart.substring(0, orderIdx);
        }
        // 去除 for update
        int forUpdateIdx = fromPart.toLowerCase().indexOf(" for update");
        if (forUpdateIdx != -1) {
            fromPart = fromPart.substring(0, forUpdateIdx);
        }
        return "SELECT COUNT(1)" + fromPart;
    }
}
