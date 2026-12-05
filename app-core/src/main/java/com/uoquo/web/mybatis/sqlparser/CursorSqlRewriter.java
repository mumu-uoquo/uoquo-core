/**
 * Copyright (c) 2025, www.uoquo.com All Rights Reserved.
 * 注意：本内容仅限于内部传阅，禁止外泄
 */
package com.uoquo.web.mybatis.sqlparser;

import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;

/**
 * 游标注入模式的 SQL 改写器.<br>
 * 在单层 SELECT 的 WHERE 中追加游标条件，并生成 ORDER BY。LIMIT 由方言在外层追加。<br>
 * 最外层的 ORDER BY 和 LIMIT 会被忽略（记录警告），排序由插件统一生成。<br>
 * GROUP BY、HAVING、DISTINCT、UNION 以及多字段游标都不支持，遇到时直接报错。<br>
 * 游标值不会拼进 SQL，而是以参数形式绑定；游标条件位于 WHERE 末尾，且之后没有其他参数。
 */
public final class CursorSqlRewriter {

    private static final Logger log = LoggerFactory.getLogger(CursorSqlRewriter.class);

    /**
     * 注入模式不支持的关键字（文本匹配，偏保守：子查询中出现也会报错）.
     */
    private static final Pattern FORBIDDEN = Pattern.compile("(?i)\\b(union|group\\s+by|having|distinct)\\b");

    /**
     * 游标列：单字段，可带表别名，如 {@code id} 或 {@code u.id}.
     */
    private static final Pattern COLUMN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)?");

    private CursorSqlRewriter() {
    }

    /**
     * 改写 SQL.
     * @param sql       原始 SQL（最外层的 ORDER BY、LIMIT 会被忽略）
     * @param column    游标列，如 {@code u.id}
     * @param hasCursor 是否有游标值；没有时只生成排序，不追加条件（首页）
     * @param operator  游标比较符，{@code >} 或 {@code <}
     * @param order     实际排序方向，{@code ASC} 或 {@code DESC}
     * @return 改写后的 SQL，结尾为 {@code ORDER BY 游标列 排序方向}
     * @throws IllegalArgumentException SQL 结构不支持、游标列不合法，或被忽略的子句中含有参数
     */
    public static String rewrite(String sql, String column, boolean hasCursor, String operator, String order) {
        if (column == null || !COLUMN.matcher(column).matches()) {
            throw new IllegalArgumentException("游标列名不合法: " + column);
        }
        if (FORBIDDEN.matcher(sql).find()) {
            throw new IllegalArgumentException("游标注入模式不支持 UNION、GROUP BY、HAVING、DISTINCT，请改用声明式模式: " + sql);
        }
        Select select;
        try {
            select = (Select) CCJSqlParserUtil.parse(sql);
        } catch (Exception e) {
            throw new IllegalArgumentException("游标分页 SQL 解析失败: " + sql, e);
        }
        PlainSelect ps = select.getPlainSelect();
        if (ps == null) {
            throw new IllegalArgumentException("游标注入模式仅支持单层 SELECT: " + sql);
        }
        // 最外层的 ORDER BY、LIMIT 由插件生成，这里忽略。被忽略的子句含参数时无法保证参数顺序，直接报错
        if (ps.getOrderByElements() != null) {
            String ignored = ps.getOrderByElements().toString();
            checkNoParameter(ignored, sql);
            log.warn("游标注入模式忽略原 SQL 的 ORDER BY（{}），排序由插件生成: {}", ignored, sql);
            ps.setOrderByElements(null);
        }
        if (ps.getLimit() != null) {
            String ignored = ps.getLimit().toString();
            checkNoParameter(ignored, sql);
            log.warn("游标注入模式忽略原 SQL 的 LIMIT（{}），分页由插件生成: {}", ignored, sql);
            ps.setLimit(null);
        }
        if (hasCursor) {
            var where = ps.getWhere();
            String condition = column + " " + operator + " ?";
            String text = (where == null) ? condition : "(" + where + ") AND " + condition;
            try {
                ps.setWhere(CCJSqlParserUtil.parseCondExpression(text));
            } catch (Exception e) {
                throw new IllegalArgumentException("游标条件拼接失败: " + text, e);
            }
        }
        StringBuilder sb = new StringBuilder();
        new SqlDeParser(sb).visit(select);
        return sb + " ORDER BY " + column + " " + order;
    }

    /**
     * 被忽略的子句中不能含有参数占位符，否则去掉后参数顺序会错乱.
     */
    private static void checkNoParameter(String clause, String sql) {
        if (clause.contains("?")) {
            throw new IllegalArgumentException("游标注入模式下被忽略的 ORDER BY 或 LIMIT 不能包含参数，请改用声明式模式: " + sql);
        }
    }
}
